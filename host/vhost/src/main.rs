use std::collections::{HashMap, VecDeque};
use std::io;
use std::io::{Read, Write};
use std::mem::size_of;
use std::os::fd::AsRawFd;
use vhost::vhost_user::Backend as VhostBackendReq;

mod m1;
use std::os::unix::net::{UnixListener, UnixStream};
use std::sync::{Arc, Mutex};

use vmm_sys_util::sock_ctrl_msg::ScmSocket;

use vhost::vhost_user::message::VhostUserProtocolFeatures;
use vhost_user_backend::{VhostUserBackendMut, VhostUserDaemon, VringRwLock, VringT};
use virtio_queue::QueueT;
use vm_memory::{Bytes, GuestAddress, GuestAddressSpace, GuestMemory, GuestMemoryAtomic, GuestMemoryMmap, GuestMemoryRegion};
use vmm_sys_util::epoll::EventSet;
use vmm_sys_util::eventfd::EventFd;

const MAGIC: u32 = 0x314c_5742;
const DONE_MAGIC: u32 = 0x314c_5744;
const VERSION_V2: u32 = 2;
const VERSION_V3: u32 = 3;
const MAX_SG: u32 = 16384;
const MAX_MSG: usize = 512 * 1024;
const VIRTIO_F_VERSION_1: u64 = 1 << 32;

const STATUS_OK: u32 = 0;
const STATUS_MAGIC: u32 = 1;
const STATUS_VERSION: u32 = 2;
const STATUS_RANGE: u32 = 3;
const STATUS_SLOT: u32 = 4;
const STATUS_SG: u32 = 5;
const STATUS_CMD: u32 = 6;
const STATUS_EMPTY: u32 = 7;
const STATUS_RELEASE_NOTIFY: u32 = 8;
const STATUS_RELEASE_TERMINAL: u32 = 9;

const CMD_READ: u32 = 0;
const CMD_WRITE: u32 = 1;
const CMD_DESTROY: u32 = 2;
const CMD_RELEASE_WAIT: u32 = 3;
const CMD_RELEASE_ACK: u32 = 4;
const CMD_GET_CAPS: u32 = 5;

const CAP_EVENT_RELEASE: u64 = 1 << 0;
const RELEASE_EVENT_ID: u16 = 3;
const MAX_PENDING_RELEASES: usize = 256;

#[derive(Clone, Copy, Default)]
struct Hdr {
    magic: u32,
    version: u32,
    cmd: u32,
    flags: u32,
    slot: u32,
    sg_count: u32,
    size: u64,
    seed: u64,
    seq: u64,
}

impl Hdr {
    const SIZE: usize = 48;

    fn parse(b: &[u8]) -> Option<Self> {
        if b.len() < Self::SIZE {
            return None;
        }
        Some(Hdr {
            magic: u32::from_ne_bytes(b[0..4].try_into().ok()?),
            version: u32::from_ne_bytes(b[4..8].try_into().ok()?),
            cmd: u32::from_ne_bytes(b[8..12].try_into().ok()?),
            flags: u32::from_ne_bytes(b[12..16].try_into().ok()?),
            slot: u32::from_ne_bytes(b[16..20].try_into().ok()?),
            sg_count: u32::from_ne_bytes(b[20..24].try_into().ok()?),
            size: u64::from_ne_bytes(b[24..32].try_into().ok()?),
            seed: u64::from_ne_bytes(b[32..40].try_into().ok()?),
            seq: u64::from_ne_bytes(b[40..48].try_into().ok()?),
        })
    }
}

#[derive(Clone, Copy, Default)]
struct Done {
    magic: u32,
    status: u32,
    seq: u64,
    hash: u64,
    bytes: u64,
    slot: u32,
    pad: u32,
    frame_seq: u64,
}

impl Done {
    fn new(status: u32, seq: u64) -> Self {
        Done {
            magic: DONE_MAGIC,
            status,
            seq,
            ..Default::default()
        }
    }

    fn to_bytes(self) -> [u8; size_of::<Done>()] {
        let mut b = [0u8; size_of::<Done>()];
        b[0..4].copy_from_slice(&self.magic.to_ne_bytes());
        b[4..8].copy_from_slice(&self.status.to_ne_bytes());
        b[8..16].copy_from_slice(&self.seq.to_ne_bytes());
        b[16..24].copy_from_slice(&self.hash.to_ne_bytes());
        b[24..32].copy_from_slice(&self.bytes.to_ne_bytes());
        b[32..36].copy_from_slice(&self.slot.to_ne_bytes());
        b[36..40].copy_from_slice(&self.pad.to_ne_bytes());
        b[40..48].copy_from_slice(&self.frame_seq.to_ne_bytes());
        b
    }
}

#[derive(Default)]
struct Stats {
    msgs: u64,
    bytes: u64,
    rejects: u64,
}

struct Control {
    stream: UnixStream,
}

impl Control {
    fn accept(path: &str) -> io::Result<Self> {
        let listener = UnixListener::bind(path)?;
        let (stream, _) = listener.accept()?;
        Ok(Control { stream })
    }

    fn line(&mut self, line: &str) -> io::Result<()> {
        self.stream.write_all(line.as_bytes())
    }

    fn fd_line(&mut self, line: &str, fd: i32) -> io::Result<()> {
        self.stream
            .send_with_fds(&[line.as_bytes()], &[fd])
            .map(|_| ())
            .map_err(|e| io::Error::other(e.to_string()))
    }
}

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
struct Release { slot: u32, frame_seq: u64 }

fn parse_release_line(line: &[u8]) -> Option<Release> {
    let line = line.strip_suffix(b"\r").unwrap_or(line);
    let text = std::str::from_utf8(line).ok()?;
    let fields: Vec<&str> = text.split_ascii_whitespace().collect();
    if fields.len() != 3 || fields[0] != "release2" { return None; }
    let slot = fields[1].parse::<u32>().ok()?;
    let frame_seq = fields[2].parse::<u64>().ok()?;
    if slot >= 64 || frame_seq == 0 { return None; }
    Some(Release { slot, frame_seq })
}

fn read_release_stream(mut stream: UnixStream, queue: Arc<Mutex<VecDeque<Release>>>, notify: std::sync::Arc<vmm_sys_util::eventfd::EventFd>) {
    let mut chunk = [0u8; 256];
    let mut line = Vec::with_capacity(128);
    let mut discarding = false;
    loop {
        let count = match stream.read(&mut chunk) {
            Ok(0) => break,
            Ok(n) => n,
            Err(e) if e.kind() == io::ErrorKind::Interrupted => continue,
            Err(_) => break,
        };
        for byte in &chunk[..count] {
            if *byte == b'\n' {
                if !discarding {
                    if let Some(release) = parse_release_line(&line) {
                        loop {
                            let mut pending = queue.lock().unwrap();
                            if pending.iter().any(|r| *r == release) {
                                break; // duplicate release2 line: keep one notification
                            }
                            if pending.len() < MAX_PENDING_RELEASES {
                                pending.push_back(release);
                                let _ = notify.write(1);
                                break;
                            }
                            // backpressure: do not drop; wait for drain then retry
                            drop(pending);
                            std::thread::sleep(std::time::Duration::from_millis(5));
                        }
                    }
                }
                line.clear();
                discarding = false;
            } else if !discarding {
                if line.len() >= 128 {
                    line.clear();
                    discarding = true;
                } else {
                    line.push(*byte);
                }
            }
        }
    }
}


struct Backend {
    control: Option<Control>,
    release_queue: Arc<Mutex<VecDeque<Release>>>,
    release_eventfd: Option<std::sync::Arc<EventFd>>,
    exit_eventfd: Option<std::sync::Arc<EventFd>>,
    mem: GuestMemoryAtomic<GuestMemoryMmap>,
    slots: HashMap<u32, u64>,
    delivered_releases: HashMap<u32, u64>,
    stats: Stats,
    acked: u64,
    event_idx: bool,
    m1_enabled: bool,
    m1_backend_req: Arc<m1::BackendReqSlot>,
    m1_identity: Arc<Mutex<Option<m1::M1Identity>>>,
    m1_memtable: Arc<m1::M1MemTableSlot>,
}

fn fnv(data: &[u8], mut h: u64) -> u64 {
    for b in data {
        h ^= *b as u64;
        h = h.wrapping_mul(1099511628211);
    }
    h
}

const FNV0: u64 = 1469598103934665603;

fn pattern(seed: u64, off: u64) -> u8 {
    (seed as u8)
        .wrapping_add((off as u8).wrapping_mul(131))
        .wrapping_add(((off >> 8) as u8).wrapping_mul(17))
}

impl Backend {
    fn new(release_queue: Arc<Mutex<VecDeque<Release>>>) -> Self {
        Backend {
            control: None,
            release_queue,
            release_eventfd: None,
            exit_eventfd: None,
            mem: GuestMemoryAtomic::new(Default::default()),
            slots: HashMap::new(),
            delivered_releases: HashMap::new(),
            stats: Stats::default(),
            acked: 0,
            event_idx: false,
            m1_enabled: std::env::var("APKARCHY_M1_PHYSMEM").map(|v| v == "1").unwrap_or(false),
            m1_backend_req: Arc::new(m1::BackendReqSlot::new()),
            m1_identity: Arc::new(Mutex::new(None)),
            m1_memtable: Arc::new(m1::M1MemTableSlot::new()),
        }
    }

    fn read_range(&self, gpa: u64, len: u64, hash: u64) -> Result<u64, u32> {
        let mem = self.mem.memory();
        let mut h = hash;
        let mut off = 0u64;
        let mut buf = vec![0u8; 65536];
        while off < len {
            let n = std::cmp::min(65536, len - off) as usize;
            let slice = mem
                .get_slice(GuestAddress(gpa + off), n)
                .map_err(|_| STATUS_RANGE)?;
            slice.copy_to(&mut buf[..n]);
            h = fnv(&buf[..n], h);
            off += n as u64;
        }
        Ok(h)
    }

    fn write_range(&self, gpa: u64, len: u64, seed: u64, base: u64, hash: u64) -> Result<u64, u32> {
        let mem = self.mem.memory();
        let mut h = hash;
        let mut off = 0u64;
        let mut buf = vec![0u8; 65536];
        while off < len {
            let n = std::cmp::min(65536, len - off) as usize;
            for i in 0..n {
                buf[i] = pattern(seed, base + off + i as u64);
            }
            h = fnv(&buf[..n], h);
            let slice = mem
                .get_slice(GuestAddress(gpa + off), n)
                .map_err(|_| STATUS_RANGE)?;
            slice.write(&buf[..n], 0).map_err(|_| STATUS_RANGE)?;
            off += n as u64;
        }
        Ok(h)
    }

    fn handle_msg(&mut self, buf: &[u8]) -> Done {
        let hdr = match Hdr::parse(buf) {
            Some(h) => h,
            None => return Done::new(STATUS_MAGIC, 0),
        };
        if hdr.magic != MAGIC {
            self.stats.rejects += 1;
            return Done::new(STATUS_MAGIC, hdr.seq);
        }
        if hdr.version != VERSION_V2 && hdr.version != VERSION_V3 {
            self.stats.rejects += 1;
            return Done::new(STATUS_VERSION, hdr.seq);
        }
        if hdr.sg_count > MAX_SG || buf.len() < Hdr::SIZE + hdr.sg_count as usize * 16 {
            self.stats.rejects += 1;
            return Done::new(STATUS_SG, hdr.seq);
        }
        let mem = self.mem.memory();
        let mut ranges = Vec::with_capacity(hdr.sg_count as usize);
        let mut total = 0u64;
        for i in 0..hdr.sg_count as usize {
            let base = Hdr::SIZE + i * 16;
            let gpa = u64::from_ne_bytes(buf[base..base + 8].try_into().unwrap());
            let len = u64::from_ne_bytes(buf[base + 8..base + 16].try_into().unwrap());
            if len == 0 || gpa.checked_add(len).is_none() || mem.get_slice(GuestAddress(gpa), len as usize).is_err() {
                self.stats.rejects += 1;
                return Done::new(STATUS_RANGE, hdr.seq);
            }
            ranges.push((gpa, len));
            total += len;
        }
        let wanted = if hdr.size == 0 { total } else { hdr.size };
        if wanted > total {
            self.stats.rejects += 1;
            return Done::new(STATUS_RANGE, hdr.seq);
        }
        if hdr.cmd == CMD_GET_CAPS {
            let mut done = Done::new(STATUS_OK, hdr.seq);
            done.hash = CAP_EVENT_RELEASE;
            done.bytes = VERSION_V3 as u64;
            return done;
        }
        if hdr.cmd == CMD_RELEASE_WAIT {
            let mut queue = self.release_queue.lock().unwrap();
            while let Some(release) = queue.pop_front() {
                if self.slots.get(&release.slot).copied() == Some(release.frame_seq) {
                    let mut done = Done::new(STATUS_OK, hdr.seq);
                    self.delivered_releases.insert(release.slot, release.frame_seq);
                    done.slot = release.slot;
                    done.frame_seq = release.frame_seq;
                    return done;
                }
            }
            return Done::new(STATUS_EMPTY, hdr.seq);
        }
        if hdr.cmd == CMD_RELEASE_ACK {
            if hdr.slot >= 64 || hdr.seed == 0 {
                self.stats.rejects += 1;
                return Done::new(STATUS_SLOT, hdr.seq);
            }
            match self.slots.get_mut(&hdr.slot) {
                Some(current) if *current == hdr.seed
                    && self.delivered_releases.get(&hdr.slot) == Some(&hdr.seed) => {
                    *current = 0;
                    self.delivered_releases.remove(&hdr.slot);
                    return Done::new(STATUS_OK, hdr.seq);
                }
                _ => {
                    /* Unknown, obsolete-generation or already-acked release:
                     * explicit terminal result, no state change. */
                    return Done::new(STATUS_RELEASE_TERMINAL, hdr.seq);
                }
            }
        }
        if hdr.cmd == CMD_DESTROY {
            self.slots.remove(&hdr.slot);
            self.delivered_releases.remove(&hdr.slot);
            return Done::new(STATUS_OK, hdr.seq);
        }
        if hdr.cmd != CMD_READ && hdr.cmd != CMD_WRITE {
            self.stats.rejects += 1;
            return Done::new(STATUS_CMD, hdr.seq);
        }
        if self.slots.get(&hdr.slot).copied().unwrap_or(0) != 0 {
            self.stats.rejects += 1;
            return Done::new(STATUS_SLOT, hdr.seq);
        }
        let contiguous = ranges
            .iter()
            .enumerate()
            .all(|(i, (gpa, _len))| *gpa == ranges[0].0 + ranges[..i].iter().map(|r| r.1).sum::<u64>())
            && !ranges.is_empty();
        let gpa0 = ranges.first().map(|r| r.0).unwrap_or(0);
        let mut left = wanted;
        let mut hash = FNV0;
        let mut base = 0u64;
        for (gpa, len) in &ranges {
            let (gpa, len) = (*gpa, *len);
            if left == 0 {
                break;
            }
            let n = std::cmp::min(len, left);
            let result = if hdr.cmd == CMD_READ {
                self.read_range(gpa, n, hash)
            } else {
                self.write_range(gpa, n, hdr.seed, base, hash)
            };
            match result {
                Ok(h) => hash = h,
                Err(status) => {
                    self.stats.rejects += 1;
                    return Done::new(status, hdr.seq);
                }
            }
            base += n;
            left -= n;
        }
        if let Some(control) = self.control.as_mut() {
            let line = format!(
                "slot2 {} {} {} {} {} {} {}\n",
                hdr.slot,
                gpa0,
                wanted,
                contiguous as u8,
                hash,
                hdr.flags,
                hdr.seq
            );
            if let Err(e) = control.line(&line) {
                eprintln!("debai-wl: control line write failed: {e}");
                self.stats.rejects += 1;
                return Done::new(STATUS_RANGE, hdr.seq);
            }
        }
        self.slots.insert(hdr.slot, hdr.seq);
        self.stats.msgs += 1;
        self.stats.bytes += wanted;
        if self.stats.msgs % 1000 == 0 {
            eprintln!(
                "debai-wl: msgs={} bytes={} rejects={} slots={}",
                self.stats.msgs,
                self.stats.bytes,
                self.stats.rejects,
                self.slots.len()
            );
        }
        Done {
            magic: DONE_MAGIC,
            status: STATUS_OK,
            seq: hdr.seq,
            hash,
            bytes: wanted,
            ..Default::default()
        }
    }

    fn drain_releases_to_event(&mut self, event: &VringRwLock) -> io::Result<()> {
        loop {
            let release = {
                let mut q = self.release_queue.lock().unwrap();
                let pos = q.iter().position(|r| self.slots.get(&r.slot).copied() == Some(r.frame_seq));
                match pos {
                    Some(i) => q.remove(i).unwrap(),
                    None => {
                        while let Some(front) = q.front().copied() {
                            let live = self.slots.get(&front.slot).copied() == Some(front.frame_seq);
                            if live { break; }
                            q.pop_front();
                        }
                        return Ok(());
                    }
                }
            };
            let mem = self.mem.memory();
            let mut qv = event.get_mut();
            let chain = qv.get_queue_mut().pop_descriptor_chain(mem.clone());
            let Some(chain) = chain else {
                let mut pending = self.release_queue.lock().unwrap();
                pending.push_front(release);
                return Ok(());
            };
            let head = chain.head_index();
            let mut len = 0u32;
            let mut done = Done::new(STATUS_RELEASE_NOTIFY, 0);
            done.slot = release.slot;
            done.frame_seq = release.frame_seq;
            let raw = done.to_bytes();
            let mut wrote = false;
            for desc in chain.writable() {
                let slice = mem
                    .get_slice(desc.addr(), desc.len() as usize)
                    .map_err(|e| io::Error::other(format!("{e:?}")))?;
                if slice.len() >= raw.len() {
                    slice.write(&raw, 0).map_err(|e| io::Error::other(format!("{e:?}")))?;
                    len = raw.len() as u32;
                    wrote = true;
                    break;
                }
            }
            if !wrote {
                qv.add_used(head, 0).map_err(|e| io::Error::other(format!("{e:?}")))?;
                qv.signal_used_queue()?;
                let mut pending = self.release_queue.lock().unwrap();
                pending.push_front(release);
                return Ok(());
            }
            self.delivered_releases.insert(release.slot, release.frame_seq);
            qv.add_used(head, len).map_err(|e| io::Error::other(format!("{e:?}")))?;
            qv.signal_used_queue()?;
        }
    }

    fn post_done(&self, event: &VringRwLock, done: &Done) -> io::Result<()> {
        let chain = {
            let mem = self.mem.memory();
            let mut q = event.get_mut();
            let chain = q.get_queue_mut().pop_descriptor_chain(mem);
            (chain, self.mem.memory())
        };
        let (Some(chain), mem) = chain else {
            return Ok(());
        };
        let head = chain.head_index();
        let mut len = 0u32;
        let raw = done.to_bytes();
        for desc in chain.writable() {
            let slice = mem
                .get_slice(desc.addr(), desc.len() as usize)
                .map_err(|e| io::Error::other(format!("{e:?}")))?;
            if slice.len() >= raw.len() {
                slice.write(&raw, 0).map_err(|e| io::Error::other(format!("{e:?}")))?;
                len = raw.len() as u32;
                break;
            }
        }
        let mut q = event.get_mut();
        q.add_used(head, len).map_err(|e| io::Error::other(format!("{e:?}")))?;
        q.signal_used_queue()?;
        Ok(())
    }

    fn process_ctrl(&mut self, ctrl: &VringRwLock, event: &VringRwLock) -> io::Result<()> {
        loop {
            let mem = self.mem.memory();
            let chain = {
                let mut q = ctrl.get_mut();
                q.get_queue_mut().pop_descriptor_chain(mem.clone())
            };
            let Some(chain) = chain else {
                break;
            };
            let head = chain.head_index();
            let mut msg = Vec::new();
            for desc in chain.readable() {
                let len = desc.len() as usize;
                if msg.len() + len > MAX_MSG {
                    msg.clear();
                    break;
                }
                let slice = match mem.get_slice(desc.addr(), len) {
                    Ok(s) => s,
                    Err(_) => {
                        msg.clear();
                        break;
                    }
                };
                let mut tmp = vec![0u8; len];
                let _ = slice.copy_to(&mut tmp);
                msg.extend_from_slice(&tmp);
            }
            let done = if msg.is_empty() {
                Done::new(STATUS_MAGIC, 0)
            } else {
                self.handle_msg(&msg)
            };
            self.post_done(event, &done)?;
            let mut q = ctrl.get_mut();
            q.add_used(head, 0).map_err(|e| io::Error::other(format!("{e:?}")))?;
            q.signal_used_queue()?;
        }
        Ok(())
    }
}

impl Backend {
    fn with_control(control: Option<Control>, release_queue: Arc<Mutex<VecDeque<Release>>>) -> Self {
        Backend { control, ..Backend::new(release_queue) }
    }
}

impl VhostUserBackendMut for Backend {
    type Bitmap = ();
    type Vring = VringRwLock;

    fn num_queues(&self) -> usize {
        2
    }

    fn max_queue_size(&self) -> usize {
        256
    }

    fn features(&self) -> u64 {
        VIRTIO_F_VERSION_1
    }

    fn acked_features(&mut self, features: u64) {
        self.acked = features;
    }

    fn protocol_features(&self) -> VhostUserProtocolFeatures {
        let base = VhostUserProtocolFeatures::MQ
            | VhostUserProtocolFeatures::CONFIG
            | VhostUserProtocolFeatures::REPLY_ACK;
        if self.m1_enabled {
            base
                | VhostUserProtocolFeatures::BACKEND_REQ
                | VhostUserProtocolFeatures::BACKEND_SEND_FD
                | VhostUserProtocolFeatures::SHARED_OBJECT
        } else {
            base
        }
    }

    fn set_backend_req_fd(&mut self, backend: VhostBackendReq) {
        backend.set_shared_object_flag(self.m1_enabled);
        self.m1_backend_req.set(backend);
    }

    fn set_event_idx(&mut self, enabled: bool) {
        self.event_idx = enabled;
    }

    fn update_memory(&mut self, mem: GuestMemoryAtomic<GuestMemoryMmap>) -> io::Result<()> {
        let memory = mem.memory();
        for region in memory.iter() {
            if let Some(offset) = region.file_offset() {
                let fd = offset.file().as_raw_fd();
                let (dev, ino, fd_size) = if self.m1_enabled {
                    let mut st: libc::stat = unsafe { std::mem::zeroed() };
                    if unsafe { libc::fstat(fd, &mut st) } < 0 {
                        return Err(io::Error::last_os_error());
                    }
                    let dev = st.st_dev as u64;
                    let ino = st.st_ino as u64;
                    let fd_size = st.st_size as u64;
                    if let Some(expected) = *self.m1_identity.lock().unwrap() {
                        if region.len() == expected.size {
                            if offset.start() == expected.offset
                                && dev == expected.dev
                                && ino == expected.ino
                                && fd_size == expected.size
                            {
                                let gpa = region.start_addr().0;
                                self.m1_memtable.set(gpa);
                                eprintln!(
                                    "M1_BACKEND_MEMTABLE_IDENTITY=PASS gpa=0x{:x} size={} offset={} dev={} ino={} fd={}",
                                    gpa, region.len(), offset.start(), dev, ino, fd
                                );
                            } else {
                                eprintln!(
                                    "M1_BACKEND_MEMTABLE_IDENTITY=BLOCKED gpa=0x{:x} size={} offset={} dev={} ino={} fd_size={} expected_offset={} expected_dev={} expected_ino={} expected_size={}",
                                    region.start_addr().0, region.len(), offset.start(), dev, ino,
                                    fd_size, expected.offset, expected.dev, expected.ino, expected.size
                                );
                            }
                        }
                    }
                    (dev, ino, fd_size)
                } else {
                    (0, 0, 0)
                };
                eprintln!(
                    "debai-wl: memory region gpa=0x{:x} size={} host=0x{:x} file_offset={:?}",
                    region.start_addr().0,
                    region.len(),
                    region.as_ptr() as usize,
                    Some((offset.start(), fd))
                );
                if let Some(control) = self.control.as_mut() {
                    let line = if self.m1_enabled {
                        format!(
                            "mem {} {} {} {} {} {}\n",
                            region.start_addr().0, region.len(), offset.start(),
                            dev, ino, fd_size
                        )
                    } else {
                        format!(
                            "mem {} {} {}\n",
                            region.start_addr().0, region.len(), offset.start()
                        )
                    };
                    if let Err(e) = control.fd_line(&line, fd) {
                        eprintln!("debai-wl: control fd_line write failed: {e}");
                        return Err(e);
                    }
                }
            } else {
                eprintln!(
                    "debai-wl: memory region without file backing gpa=0x{:x} size={}",
                    region.start_addr().0, region.len()
                );
            }
        }
        self.mem = mem;
        Ok(())
    }

    fn exit_event(&self, _thread_index: usize) -> Option<EventFd> {
        let eventfd = self.exit_eventfd.as_ref()?;
        Some(eventfd.try_clone().unwrap_or_else(|e| {
            eprintln!("debai-wl: exit eventfd clone failed: {e}");
            panic!("debai-wl: cannot clone exit eventfd: {e}");
        }))
    }

    fn handle_event(
        &mut self,
        device_event: u16,
        _evset: EventSet,
        vrings: &[VringRwLock],
        _thread_id: usize,
    ) -> io::Result<()> {
        if vrings.len() < 2 {
            return Ok(());
        }
        if device_event == 0 {
            self.process_ctrl(&vrings[0], &vrings[1])?;
            // Descriptors may have been returned; try to flush pending async releases.
            self.drain_releases_to_event(&vrings[1])?;
        } else if device_event == 1 {
            // Event vring descriptors returned by guest; retry pending releases.
            self.drain_releases_to_event(&vrings[1])?;
        } else if device_event == RELEASE_EVENT_ID {
            // release2 reader woke us
            if let Some(fd) = &self.release_eventfd {
                let _ = fd.read();
            }
            self.drain_releases_to_event(&vrings[1])?;
        }
        Ok(())
    }
}

fn main() -> io::Result<()> {
    let path = std::env::args().nth(1).unwrap_or_else(|| "/data/local/tmp/debai-wl.sock".to_string());
    let control_path = std::env::args().nth(2);
    let control = match control_path.as_deref() {
        Some(p) => Some(Control::accept(p)?),
        None => None,
    };
    let release_queue = Arc::new(Mutex::new(VecDeque::new()));
    let release_eventfd = std::sync::Arc::new(EventFd::new(0).map_err(|e| io::Error::other(e.to_string()))?);
    let exit_eventfd = Arc::new(EventFd::new(0).map_err(|e| {
        eprintln!("debai-wl: exit eventfd creation failed: {e}");
        io::Error::other(e.to_string())
    })?);
    if let Some(control) = control.as_ref() {
        let reader = control.stream.try_clone()?;
        let queue = Arc::clone(&release_queue);
        let notify = Arc::clone(&release_eventfd);
        std::thread::Builder::new().name("debai-release-reader".into()).spawn(move || {
            read_release_stream(reader, queue, notify);
        })?;
    }
    let mem = GuestMemoryAtomic::new(Default::default());
    let mut backend = Backend::with_control(control, release_queue);
    backend.release_eventfd = Some(Arc::clone(&release_eventfd));
    backend.exit_eventfd = Some(Arc::clone(&exit_eventfd));
    if control_path.is_some() && backend.m1_enabled {
        m1::spawn_listener(
            Arc::clone(&backend.m1_backend_req),
            Arc::clone(&backend.m1_identity),
            Arc::clone(&backend.m1_memtable),
        )?;
    }
    let backend = Arc::new(Mutex::new(backend));
    let mut daemon = match VhostUserDaemon::new("debai-wl".to_string(), backend, mem) {
        Ok(daemon) => daemon,
        Err(e) => {
            eprintln!("debai-wl: daemon creation failed: {e}");
            return Err(io::Error::other(e.to_string()));
        }
    };
    let handlers = daemon.get_epoll_handlers();
    for handler in handlers {
        if let Err(e) = handler.register_listener(
            release_eventfd.as_raw_fd(),
            EventSet::IN,
            RELEASE_EVENT_ID as u64,
        ) {
            eprintln!("debai-wl: release listener registration failed: {e}");
            return Err(io::Error::other(e.to_string()));
        }
    }
    eprintln!("debai-wl: listening on {path}");
    daemon.serve(&path).map_err(|e| io::Error::other(e.to_string()))
}

#[cfg(test)]
mod release_tests {
    use super::*;

    fn request(cmd: u32, slot: u32, seed: u64, seq: u64) -> Vec<u8> {
        let mut b = vec![0u8; Hdr::SIZE];
        b[0..4].copy_from_slice(&MAGIC.to_ne_bytes());
        b[4..8].copy_from_slice(&VERSION_V2.to_ne_bytes());
        b[8..12].copy_from_slice(&cmd.to_ne_bytes());
        b[16..20].copy_from_slice(&slot.to_ne_bytes());
        b[32..40].copy_from_slice(&seed.to_ne_bytes());
        b[40..48].copy_from_slice(&seq.to_ne_bytes());
        b
    }

    #[test]
    fn release_event_id_is_above_queues_and_dispatches_release_event() {
        let queue = Arc::new(Mutex::new(VecDeque::new()));
        let mut backend = Backend::new(queue);
        let release_eventfd = Arc::new(EventFd::new(0).unwrap());
        backend.release_eventfd = Some(Arc::clone(&release_eventfd));

        assert!(RELEASE_EVENT_ID as usize > backend.num_queues());
        release_eventfd.write(1).unwrap();

        let mem = GuestMemoryAtomic::new(
            GuestMemoryMmap::from_ranges(&[(GuestAddress(0), 0x4000)]).unwrap(),
        );
        let vrings = vec![
            VringRwLock::new(mem.clone(), 0x1000).unwrap(),
            VringRwLock::new(mem, 0x2000).unwrap(),
        ];
        backend
            .handle_event(RELEASE_EVENT_ID, EventSet::IN, &vrings, 0)
            .unwrap();
    }

    #[test]
    fn exit_event_returns_a_clone_of_the_backend_eventfd() {
        let queue = Arc::new(Mutex::new(VecDeque::new()));
        let mut backend = Backend::new(queue);
        let retained = Arc::new(EventFd::new(0).unwrap());
        backend.exit_eventfd = Some(Arc::clone(&retained));

        let worker_event = VhostUserBackendMut::exit_event(&backend, 0).unwrap();
        worker_event.write(1).unwrap();
        assert_eq!(retained.read().unwrap(), 1);
    }

    #[test]
    fn parses_only_bounded_versioned_release_identity() {
        assert_eq!(parse_release_line(b"release2 7 42"), Some(Release { slot: 7, frame_seq: 42 }));
        assert_eq!(parse_release_line(b"release2 64 42"), None);
        assert_eq!(parse_release_line(b"release2 7 0"), None);
        assert_eq!(parse_release_line(b"release 7 42"), None);
        assert_eq!(parse_release_line(b"release2 7 nope"), None);
    }

    #[test]
    fn matching_release_requires_wait_then_ack() {
        let queue = Arc::new(Mutex::new(VecDeque::from([Release { slot: 7, frame_seq: 42 }])));
        let mut backend = Backend::new(queue);
        backend.slots.insert(7, 42);

        let event = backend.handle_msg(&request(CMD_RELEASE_WAIT, 0, 0, 100));
        assert_eq!(event.status, STATUS_OK);
        assert_eq!(event.slot, 7);
        assert_eq!(event.frame_seq, 42);
        assert_eq!(backend.delivered_releases.get(&7), Some(&42));

        let ack = backend.handle_msg(&request(CMD_RELEASE_ACK, 7, 42, 101));
        assert_eq!(ack.status, STATUS_OK);
        assert_eq!(backend.slots.get(&7), Some(&0));
        assert!(!backend.delivered_releases.contains_key(&7));

        let duplicate = backend.handle_msg(&request(CMD_RELEASE_ACK, 7, 42, 102));
        assert_eq!(duplicate.status, STATUS_RELEASE_TERMINAL);
    }

    #[test]
    fn invalid_ack_returns_status_slot() {
        let queue = Arc::new(Mutex::new(VecDeque::new()));
        let mut backend = Backend::new(queue);
        // out-of-range slot is a structural STATUS_SLOT rejection
        let bad_slot = backend.handle_msg(&request(CMD_RELEASE_ACK, 64, 42, 110));
        assert_eq!(bad_slot.status, STATUS_SLOT);
        // zero frame sequence is a structural STATUS_SLOT rejection
        let zero_seq = backend.handle_msg(&request(CMD_RELEASE_ACK, 7, 0, 111));
        assert_eq!(zero_seq.status, STATUS_SLOT);
    }

    #[test]
    fn unknown_and_obsolete_release_ack_are_terminal_without_state_change() {
        let queue = Arc::new(Mutex::new(VecDeque::new()));
        let mut backend = Backend::new(queue);
        backend.slots.insert(7, 43);
        backend.delivered_releases.insert(7, 43);

        // Obsolete generation for a slot now carrying a newer frame.
        let obsolete = backend.handle_msg(&request(CMD_RELEASE_ACK, 7, 42, 120));
        assert_eq!(obsolete.status, STATUS_RELEASE_TERMINAL);
        assert_eq!(backend.slots.get(&7), Some(&43));
        assert_eq!(backend.delivered_releases.get(&7), Some(&43));

        // Unknown slot that is not active at all.
        let unknown = backend.handle_msg(&request(CMD_RELEASE_ACK, 8, 55, 121));
        assert_eq!(unknown.status, STATUS_RELEASE_TERMINAL);
        assert!(!backend.slots.contains_key(&8));
        assert!(!backend.delivered_releases.contains_key(&8));

        // The current generation remains ackable after terminal rejections.
        let current = backend.handle_msg(&request(CMD_RELEASE_ACK, 7, 43, 122));
        assert_eq!(current.status, STATUS_OK);
        assert_eq!(backend.slots.get(&7), Some(&0));
    }

    #[test]
    fn stale_release_is_discarded_without_releasing_current_frame() {
        let queue = Arc::new(Mutex::new(VecDeque::from([Release { slot: 7, frame_seq: 41 }])));
        let mut backend = Backend::new(queue);
        backend.slots.insert(7, 42);
        let event = backend.handle_msg(&request(CMD_RELEASE_WAIT, 0, 0, 100));
        assert_eq!(event.status, STATUS_EMPTY);
        assert_eq!(backend.slots.get(&7), Some(&42));
    }

    #[test]
    fn get_caps_reports_event_release_v3() {
        let queue = Arc::new(Mutex::new(VecDeque::new()));
        let mut backend = Backend::new(queue);
        let done = backend.handle_msg(&request(CMD_GET_CAPS, 0, 0, 99));
        assert_eq!(done.status, STATUS_OK);
        assert_eq!(done.hash, CAP_EVENT_RELEASE);
        assert_eq!(done.bytes, VERSION_V3 as u64);
    }

    #[test]
    fn b3_saturation_backpressures_without_loss() {
        use std::os::unix::net::UnixStream;
        use std::io::Write;
        use std::time::Duration;
        let (mut writer, reader) = UnixStream::pair().unwrap();
        let queue = Arc::new(Mutex::new(VecDeque::new()));
        let notify = std::sync::Arc::new(EventFd::new(0).unwrap());
        let q2 = Arc::clone(&queue);
        let n2 = Arc::clone(&notify);
        let reader_thread = std::thread::spawn(move || {
            read_release_stream(reader, q2, n2);
        });
        // Send more than MAX_PENDING_RELEASES unique releases
        let total: u32 = (MAX_PENDING_RELEASES as u32) + 20;
        for i in 1..=total {
            let slot = (i % 64) as u32;
            let line = format!("release2 {} {}\n", slot, i as u64);
            writer.write_all(line.as_bytes()).unwrap();
        }
        // Drain concurrently until we have seen all
        let mut seen = std::collections::HashSet::new();
        let deadline = std::time::Instant::now() + Duration::from_secs(2);
        while seen.len() < total as usize && std::time::Instant::now() < deadline {
            let mut q = queue.lock().unwrap();
            while let Some(r) = q.pop_front() {
                seen.insert((r.slot, r.frame_seq));
            }
            drop(q);
            std::thread::sleep(Duration::from_millis(5));
        }
        drop(writer);
        let _ = reader_thread.join();
        // drain remaining
        let mut q = queue.lock().unwrap();
        while let Some(r) = q.pop_front() { seen.insert((r.slot, r.frame_seq)); }
        assert_eq!(seen.len(), total as usize, "no release lost under saturation");
    }

    #[test]
    fn b3_control_line_failure_does_not_publish_slot() {
        use std::os::unix::net::UnixStream;
        let (writer, reader) = UnixStream::pair().unwrap();
        drop(reader); // break peer so write fails
        let control = Control { stream: writer };

        let queue = Arc::new(Mutex::new(VecDeque::new()));
        let mut backend = Backend::with_control(Some(control), queue);
        // provide guest memory so handle_msg can read the range
        let mem = GuestMemoryMmap::from_ranges(&[(GuestAddress(0), 0x1000)]).unwrap();
        backend.mem = GuestMemoryAtomic::new(mem);

        // Build a READ request: slot=1, gpa=0, len=16, seq=55
        let mut b = vec![0u8; Hdr::SIZE + 16];
        b[0..4].copy_from_slice(&MAGIC.to_ne_bytes());
        b[4..8].copy_from_slice(&VERSION_V2.to_ne_bytes());
        b[8..12].copy_from_slice(&CMD_READ.to_ne_bytes());
        b[12..16].copy_from_slice(&1u32.to_ne_bytes()); // sg_count
        b[16..20].copy_from_slice(&1u32.to_ne_bytes()); // slot
        b[24..32].copy_from_slice(&16u64.to_ne_bytes()); // size
        b[40..48].copy_from_slice(&55u64.to_ne_bytes()); // seq
        // sg entry: gpa=0, len=16
        b[Hdr::SIZE..Hdr::SIZE + 8].copy_from_slice(&0u64.to_ne_bytes());
        b[Hdr::SIZE + 8..Hdr::SIZE + 16].copy_from_slice(&16u64.to_ne_bytes());

        let done = backend.handle_msg(&b);
        assert_ne!(done.status, STATUS_OK, "command must fail when control notify fails");
        assert!(!backend.slots.contains_key(&1), "slot must not be recorded as published on notify failure");
        assert_eq!(backend.stats.msgs, 0, "published message count must not increase");
    }
}
