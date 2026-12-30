use std::fs::File;
use std::io;
use std::mem::{size_of, zeroed};
use std::os::fd::{AsRawFd, FromRawFd};
use std::os::unix::net::UnixStream;
use std::ptr;
use std::sync::{atomic::{fence, Ordering}, Arc, Condvar, Mutex};
use std::thread;
use std::time::{Duration, Instant};

use vhost::vhost_user::{Backend as VhostBackendReq, VhostUserFrontendReqHandler};
use vhost::vhost_user::message::VhostUserSharedMsg;
use vmm_sys_util::sock_ctrl_msg::ScmSocket;
use uuid::Uuid;

const M1_SOCKET_NAME: &[u8] = b"apkarchy-m1-physmem";
const M0_PACKET_MAGIC: u32 = 0x304d_4244;
const M0_ACK_MAGIC: u32 = 0x3041_4d44;
const M0_PACKET_SIZE: usize = 48;
const M1_SIZE: u64 = 8_294_400;
const M1_MAGIC: u32 = 0x314d_3142;
const M1_VERSION: u32 = 1;
const M1_SYNC_READ: u64 = 1;
const M1_SYNC_WRITE: u64 = 2;
const M1_SYNC_START: u64 = 0;
const M1_SYNC_END: u64 = 4;
const DMA_BUF_IOCTL_SYNC: libc::c_ulong = 0x4008_6200;
const FNV0: u64 = 1_469_598_103_934_665_603;

#[repr(C)]
#[derive(Clone, Copy)]
struct M0Packet {
    magic: u32,
    version: u32,
    dev: u64,
    ino: u64,
    size: u64,
    offset: u64,
    length: u64,
}

#[repr(C)]
struct M0Ack {
    magic: u32,
    status: u32,
    error: i32,
    operation: [u8; 64],
}

#[repr(C)]
struct DmaBufSync {
    flags: u64,
}

#[repr(C)]
struct M1Shared {
    magic: u32,
    version: u32,
    phase: u32,
    error: u32,
    gpa: u64,
    size: u64,
    page_size: u64,
    data_offset: u64,
    guest_hash: u64,
    host_hash: u64,
    final_hash: u64,
}

#[derive(Clone, Copy, Debug)]
pub struct M1Identity {
    pub dev: u64,
    pub ino: u64,
    pub size: u64,
    pub offset: u64,
    pub length: u64,
}

pub struct BackendReqSlot {
    backend: Mutex<Option<VhostBackendReq>>,
    ready: Condvar,
}

impl BackendReqSlot {
    pub fn new() -> Self {
        Self { backend: Mutex::new(None), ready: Condvar::new() }
    }

    pub fn set(&self, backend: VhostBackendReq) {
        *self.backend.lock().unwrap() = Some(backend);
        self.ready.notify_all();
    }

    fn wait(&self) -> io::Result<VhostBackendReq> {
        let deadline = Instant::now() + Duration::from_secs(60);
        let mut guard = self.backend.lock().unwrap();
        while guard.is_none() {
            let now = Instant::now();
            if now >= deadline {
                return Err(io::Error::new(io::ErrorKind::TimedOut, "backend request channel not negotiated"));
            }
            let (next, timed) = self.ready.wait_timeout(guard, deadline - now).unwrap();
            guard = next;
            if timed.timed_out() && guard.is_none() {
                return Err(io::Error::new(io::ErrorKind::TimedOut, "backend request channel not negotiated"));
            }
        }
        Ok(guard.as_ref().unwrap().clone())
    }
}

pub struct M1MemTableSlot {
    gpa: Mutex<Option<u64>>,
    ready: Condvar,
}

impl M1MemTableSlot {
    pub fn new() -> Self {
        Self { gpa: Mutex::new(None), ready: Condvar::new() }
    }

    pub fn set(&self, gpa: u64) {
        *self.gpa.lock().unwrap() = Some(gpa);
        self.ready.notify_all();
    }

    fn wait_for(&self, expected_gpa: u64) -> io::Result<()> {
        let deadline = Instant::now() + Duration::from_secs(30);
        let mut guard = self.gpa.lock().unwrap();
        while guard.is_none() {
            let now = Instant::now();
            if now >= deadline {
                return Err(io::Error::new(io::ErrorKind::TimedOut, "M1 SET_MEM_TABLE region identity timeout"));
            }
            let (next, timed) = self.ready.wait_timeout(guard, deadline - now).unwrap();
            guard = next;
            if timed.timed_out() && guard.is_none() {
                return Err(io::Error::new(io::ErrorKind::TimedOut, "M1 SET_MEM_TABLE region identity timeout"));
            }
        }
        if *guard != Some(expected_gpa) {
            return Err(io::Error::new(io::ErrorKind::InvalidData, format!(
                "M1 SET_MEM_TABLE GPA mismatch expected=0x{expected_gpa:x} actual={:?}", *guard
            )));
        }
        Ok(())
    }
}

#[derive(Debug)]
struct M1Failure {
    errno: i32,
    operation: &'static str,
    detail: String,
}

impl M1Failure {
    fn new(operation: &'static str, error: impl std::fmt::Display) -> Self {
        Self { errno: libc::EIO, operation, detail: error.to_string() }
    }

    fn errno(operation: &'static str, error: io::Error) -> Self {
        Self { errno: error.raw_os_error().unwrap_or(libc::EIO), operation, detail: error.to_string() }
    }
}

pub fn spawn_listener(
    backend_req: Arc<BackendReqSlot>,
    identity: Arc<Mutex<Option<M1Identity>>>,
    memtable: Arc<M1MemTableSlot>,
) -> io::Result<()> {
    thread::Builder::new().name("debai-m1-dmabuf".into()).spawn(move || {
        if let Err(e) = listener_thread(backend_req, identity, memtable) {
            eprintln!("M1_RESULT=BLOCKED stage=listener error={e}");
        }
    })?;
    Ok(())
}

fn bind_abstract_listener() -> io::Result<libc::c_int> {
    let fd = unsafe { libc::socket(libc::AF_UNIX, libc::SOCK_SEQPACKET | libc::SOCK_CLOEXEC, 0) };
    if fd < 0 { return Err(io::Error::last_os_error()); }
    let mut addr: libc::sockaddr_un = unsafe { zeroed() };
    addr.sun_family = libc::AF_UNIX as libc::sa_family_t;
    addr.sun_path[0] = 0;
    for (i, byte) in M1_SOCKET_NAME.iter().enumerate() {
        addr.sun_path[i + 1] = *byte as libc::c_char;
    }
    let addr_len = (size_of::<libc::sa_family_t>() + 1 + M1_SOCKET_NAME.len()) as libc::socklen_t;
    let rc = unsafe {
        libc::bind(fd, &addr as *const _ as *const libc::sockaddr, addr_len)
    };
    if rc < 0 {
        let e = io::Error::last_os_error();
        unsafe { libc::close(fd); }
        return Err(e);
    }
    if unsafe { libc::listen(fd, 1) } < 0 {
        let e = io::Error::last_os_error();
        unsafe { libc::close(fd); }
        return Err(e);
    }
    Ok(fd)
}

fn listener_thread(
    backend_req: Arc<BackendReqSlot>,
    identity_slot: Arc<Mutex<Option<M1Identity>>>,
    memtable: Arc<M1MemTableSlot>,
) -> io::Result<()> {
    let listener = bind_abstract_listener()?;
    eprintln!("M1_SOCKET_READY=@apkarchy-m1-physmem transport=AF_UNIX/SOCK_SEQPACKET");
    let conn_fd = unsafe { libc::accept(listener, ptr::null_mut(), ptr::null_mut()) };
    unsafe { libc::close(listener); }
    if conn_fd < 0 { return Err(io::Error::last_os_error()); }
    let conn = unsafe { UnixStream::from_raw_fd(conn_fd) };

    let mut packet_bytes = [0u8; M0_PACKET_SIZE];
    let mut fds = [-1i32; 2];
    let mut packet_iov = [libc::iovec {
        iov_base: packet_bytes.as_mut_ptr().cast::<libc::c_void>(),
        iov_len: packet_bytes.len(),
    }];
    // SAFETY: packet_iov points to a live, writable packet buffer and fds
    // points to two initialized slots; recv_with_fds writes only within these
    // caller-provided buffers and returns ownership of any received descriptors.
    let (received, fd_count) = unsafe { conn.recv_with_fds(&mut packet_iov, &mut fds) }
        .map_err(|e| io::Error::new(io::ErrorKind::Other, e.to_string()))?;
    if received != M0_PACKET_SIZE || fd_count != 1 {
        for fd in fds.iter().take(fd_count) { unsafe { libc::close(*fd); } }
        let failure = M1Failure { errno: libc::EPROTO, operation: "scm_rights_packet", detail: format!("bytes={received} fds={fd_count}") };
        send_ack(&conn, false, failure.errno, failure.operation);
        eprintln!("M1_RESULT=BLOCKED stage={} detail={}", failure.operation, failure.detail);
        return Err(io::Error::new(io::ErrorKind::InvalidData, failure.detail));
    }
    let packet = unsafe { ptr::read_unaligned(packet_bytes.as_ptr() as *const M0Packet) };
    let file = unsafe { File::from_raw_fd(fds[0]) };
    let result = handle_packet(packet, file, backend_req, identity_slot, memtable);
    match result {
        Ok(()) => {
            send_ack(&conn, true, 0, "complete");
            eprintln!("M1_RESULT=PASS identity=dev+ino size={} guest_cross_pattern=3-way memtable_identity=PASS m1_probe_copy_bytes=0 shadow_bytes=0 staging_bytes=0 host_cpu_dma_buf_sync_pairs=6 gpu_fence=not_transferred_m0_wait_required presenter_copy_path=separate", M1_SIZE);
            Ok(())
        }
        Err(failure) => {
            send_ack(&conn, false, failure.errno, failure.operation);
            eprintln!("M1_RESULT=BLOCKED stage={} errno={} detail={}", failure.operation, failure.errno, failure.detail);
            Err(io::Error::new(io::ErrorKind::Other, failure.detail))
        }
    }
}

fn handle_packet(
    packet: M0Packet,
    file: File,
    backend_req: Arc<BackendReqSlot>,
    identity_slot: Arc<Mutex<Option<M1Identity>>>,
    memtable: Arc<M1MemTableSlot>,
) -> Result<(), M1Failure> {
    let mut st: libc::stat = unsafe { zeroed() };
    if unsafe { libc::fstat(file.as_raw_fd(), &mut st) } < 0 {
        return Err(M1Failure::errno("fstat_received_fd", io::Error::last_os_error()));
    }
    let actual = M1Identity {
        dev: st.st_dev as u64,
        ino: st.st_ino as u64,
        size: st.st_size as u64,
        offset: packet.offset,
        length: packet.length,
    };
    if packet.magic != M0_PACKET_MAGIC || packet.version != 1
        || packet.offset != 0 || packet.length != packet.size
        || packet.size != M1_SIZE
        || actual.dev != packet.dev || actual.ino != packet.ino
        || actual.size != packet.size
    {
        return Err(M1Failure {
            errno: libc::ESTALE,
            operation: "fd_identity_validation",
            detail: format!(
                "packet=magic:{:08x}/v{} dev:{} ino:{} size:{} off:{} len:{} received=dev:{} ino:{} size:{}",
                packet.magic, packet.version, packet.dev, packet.ino, packet.size,
                packet.offset, packet.length, actual.dev, actual.ino, actual.size
            ),
        });
    }
    *identity_slot.lock().unwrap() = Some(actual);
    eprintln!(
        "M1_M0_FD_IDENTITY=PASS dev={} ino={} size={} offset={} length={} fd={}",
        actual.dev, actual.ino, actual.size, actual.offset, actual.length, file.as_raw_fd()
    );

    let req = backend_req.wait().map_err(|e| M1Failure::errno("backend_req_channel", e))?;
    let mut uuid_bytes = [0u8; 16];
    uuid_bytes[..8].copy_from_slice(&actual.dev.to_ne_bytes());
    uuid_bytes[8..].copy_from_slice(&actual.ino.to_ne_bytes());
    let shared = VhostUserSharedMsg { uuid: Uuid::from_bytes(uuid_bytes) };
    let ack = req.shared_object_lookup(&shared, &file)
        .map_err(|e| M1Failure::new("vhost_user_shared_object_lookup", e))?;
    if ack != 0 {
        return Err(M1Failure {
            errno: libc::EIO,
            operation: "vhost_user_shared_object_ack",
            detail: format!("frontend_ack={ack}"),
        });
    }
    eprintln!(
        "M1_SCM_RIGHTS_FORWARD=PASS uuid_dev={} uuid_ino={} frontend_ack=0",
        actual.dev, actual.ino
    );

    let map = unsafe {
        libc::mmap(ptr::null_mut(), actual.size as usize, libc::PROT_READ | libc::PROT_WRITE,
            libc::MAP_SHARED, file.as_raw_fd(), 0)
    };
    if map == libc::MAP_FAILED {
        return Err(M1Failure::errno("backend_mmap_received_fd", io::Error::last_os_error()));
    }
    let test = m1_cross_pattern(file.as_raw_fd(), map as *mut u8, actual.size as usize);
    unsafe { libc::munmap(map, actual.size as usize); }
    let gpa = test?;
    memtable.wait_for(gpa).map_err(|e| M1Failure::errno("backend_memtable_identity", e))?;
    Ok(())
}

fn m1_cross_pattern(fd: i32, base: *mut u8, size: usize) -> Result<u64, M1Failure> {
    let hdr = base as *mut M1Shared;
    let deadline = Instant::now() + Duration::from_secs(30);
    loop {
        let magic = unsafe { ptr::read_volatile(&(*hdr).magic) };
        fence(Ordering::Acquire);
        if magic == M1_MAGIC { break; }
        if Instant::now() >= deadline {
            return Err(M1Failure { errno: libc::ETIMEDOUT, operation: "guest_header_wait", detail: "guest did not initialize shared header".into() });
        }
        thread::sleep(Duration::from_millis(2));
    }
    let version = unsafe { ptr::read_volatile(&(*hdr).version) };
    let gpa = unsafe { ptr::read_volatile(&(*hdr).gpa) };
    let header_size = unsafe { ptr::read_volatile(&(*hdr).size) };
    let page_size = unsafe { ptr::read_volatile(&(*hdr).page_size) };
    let data_offset = unsafe { ptr::read_volatile(&(*hdr).data_offset) } as usize;
    if version != M1_VERSION || header_size != size as u64 || page_size == 0
        || !page_size.is_power_of_two() || data_offset < page_size as usize
        || data_offset >= size || data_offset % page_size as usize != 0
    {
        return Err(M1Failure { errno: libc::EPROTO, operation: "guest_header_validation", detail: format!("version={version} size={header_size}/{size} page_size={page_size} data_offset={data_offset}") });
    }
    eprintln!("M1_GUEST_RANGE gpa=0x{gpa:x} size={size} page_size={page_size} data_offset={data_offset}");

    dma_buf_sync(fd, M1_SYNC_START | M1_SYNC_WRITE)
        .map_err(|e| M1Failure::errno("sync_guest_write_start", e))?;
    unsafe { ptr::write_volatile(&mut (*hdr).phase, 1); }
    fence(Ordering::Release);
    dma_buf_sync(fd, M1_SYNC_END | M1_SYNC_WRITE)
        .map_err(|e| M1Failure::errno("sync_guest_write_end", e))?;
    wait_phase(hdr, 2)?;

    dma_buf_sync(fd, M1_SYNC_START | M1_SYNC_READ)
        .map_err(|e| M1Failure::errno("sync_guest_read_start", e))?;
    let guest_hash = verify_pattern(base, data_offset, size, 0x31)
        .map_err(|(offset, got, want)| M1Failure { errno: libc::EIO, operation: "guest_pattern_mismatch", detail: format!("offset={offset} got={got:02x} want={want:02x}") })?;
    let guest_reported = unsafe { ptr::read_volatile(&(*hdr).guest_hash) };
    dma_buf_sync(fd, M1_SYNC_END | M1_SYNC_READ)
        .map_err(|e| M1Failure::errno("sync_guest_read_end", e))?;
    if guest_hash != guest_reported {
        return Err(M1Failure { errno: libc::EIO, operation: "guest_hash_mismatch", detail: format!("computed={guest_hash:016x} guest={guest_reported:016x}") });
    }

    dma_buf_sync(fd, M1_SYNC_START | M1_SYNC_WRITE)
        .map_err(|e| M1Failure::errno("sync_host_write_start", e))?;
    let host_hash = fill_pattern(base, data_offset, size, 0xA7);
    unsafe { ptr::write_volatile(&mut (*hdr).host_hash, host_hash); }
    dma_buf_sync(fd, M1_SYNC_END | M1_SYNC_WRITE)
        .map_err(|e| M1Failure::errno("sync_host_write_end", e))?;
    dma_buf_sync(fd, M1_SYNC_START | M1_SYNC_WRITE)
        .map_err(|e| M1Failure::errno("sync_host_phase_start", e))?;
    unsafe { ptr::write_volatile(&mut (*hdr).phase, 3); }
    fence(Ordering::Release);
    dma_buf_sync(fd, M1_SYNC_END | M1_SYNC_WRITE)
        .map_err(|e| M1Failure::errno("sync_host_phase_end", e))?;
    wait_phase(hdr, 4)?;

    dma_buf_sync(fd, M1_SYNC_START | M1_SYNC_READ)
        .map_err(|e| M1Failure::errno("sync_final_read_start", e))?;
    let final_hash = verify_pattern(base, data_offset, size, 0x5D)
        .map_err(|(offset, got, want)| M1Failure { errno: libc::EIO, operation: "final_pattern_mismatch", detail: format!("offset={offset} got={got:02x} want={want:02x}") })?;
    let final_reported = unsafe { ptr::read_volatile(&(*hdr).final_hash) };
    dma_buf_sync(fd, M1_SYNC_END | M1_SYNC_READ)
        .map_err(|e| M1Failure::errno("sync_final_read_end", e))?;
    if final_hash != final_reported {
        return Err(M1Failure { errno: libc::EIO, operation: "final_hash_mismatch", detail: format!("computed={final_hash:016x} guest={final_reported:016x}") });
    }
    dma_buf_sync(fd, M1_SYNC_START | M1_SYNC_WRITE)
        .map_err(|e| M1Failure::errno("sync_complete_start", e))?;
    unsafe { ptr::write_volatile(&mut (*hdr).phase, 5); }
    fence(Ordering::Release);
    dma_buf_sync(fd, M1_SYNC_END | M1_SYNC_WRITE)
        .map_err(|e| M1Failure::errno("sync_complete_end", e))?;
    eprintln!(
        "M1_CROSS_PATTERN=PASS guest_hash={guest_hash:016x} host_hash={host_hash:016x} final_hash={final_hash:016x} m1_probe_copy_bytes=0 shadow_bytes=0 staging_bytes=0 host_cpu_dma_buf_sync_pairs=6 gpu_fence=not_transferred_m0_wait_required"
    );
    Ok(gpa)
}

fn wait_phase(hdr: *mut M1Shared, target: u32) -> Result<(), M1Failure> {
    let deadline = Instant::now() + Duration::from_secs(30);
    loop {
        let error = unsafe { ptr::read_volatile(&(*hdr).error) };
        let phase = unsafe { ptr::read_volatile(&(*hdr).phase) };
        fence(Ordering::Acquire);
        if error != 0 {
            return Err(M1Failure { errno: libc::EIO, operation: "guest_reported_error", detail: format!("error={error} phase={phase}") });
        }
        if phase == target { return Ok(()); }
        if Instant::now() >= deadline {
            return Err(M1Failure { errno: libc::ETIMEDOUT, operation: "guest_phase_timeout", detail: format!("wanted={target} actual={phase}") });
        }
        thread::sleep(Duration::from_millis(2));
    }
}

fn pattern_hash_step(hash: u64, byte: u8) -> u64 {
    (hash ^ byte as u64).wrapping_mul(1_099_511_628_211)
}

fn pattern(seed: u64, off: u64) -> u8 {
    (seed as u8)
        .wrapping_add((off as u8).wrapping_mul(131))
        .wrapping_add(((off >> 8) as u8).wrapping_mul(17))
}

fn fill_pattern(base: *mut u8, start: usize, end: usize, seed: u64) -> u64 {
    let mut hash = FNV0;
    for off in start..end {
        let byte = pattern(seed, off as u64);
        unsafe { ptr::write_volatile(base.add(off), byte); }
        hash = pattern_hash_step(hash, byte);
    }
    hash
}

fn verify_pattern(base: *mut u8, start: usize, end: usize, seed: u64) -> Result<u64, (usize, u8, u8)> {
    let mut hash = FNV0;
    for off in start..end {
        let want = pattern(seed, off as u64);
        let got = unsafe { ptr::read_volatile(base.add(off)) };
        if got != want { return Err((off, got, want)); }
        hash = pattern_hash_step(hash, got);
    }
    Ok(hash)
}

fn dma_buf_sync(fd: i32, flags: u64) -> io::Result<()> {
    let sync = DmaBufSync { flags };
    if unsafe { libc::ioctl(fd, DMA_BUF_IOCTL_SYNC as libc::c_int, &sync) } < 0 {
        return Err(io::Error::last_os_error());
    }
    Ok(())
}

fn send_ack(conn: &UnixStream, success: bool, error: i32, operation: &str) {
    let mut ack = M0Ack { magic: M0_ACK_MAGIC, status: if success { 1 } else { 0 }, error, operation: [0; 64] };
    let bytes = operation.as_bytes();
    let n = std::cmp::min(bytes.len(), ack.operation.len() - 1);
    ack.operation[..n].copy_from_slice(&bytes[..n]);
    unsafe {
        libc::send(
            conn.as_raw_fd(),
            &ack as *const M0Ack as *const libc::c_void,
            size_of::<M0Ack>(),
            libc::MSG_NOSIGNAL,
        );
    }
}
