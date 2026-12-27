// SPDX-License-Identifier: MIT
// Minimal Wayland server for DebAI Direct G2: standard clients connect here, their
// committed shm buffers are handed to the transport (a debai-wl slot on the device,
// a file locally).
#include <errno.h>
#include <fcntl.h>
#include <poll.h>
#include <signal.h>
#include <stdarg.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/ioctl.h>
#include <sys/mman.h>
#include <sys/socket.h>
#include <sys/stat.h>
#include <sys/un.h>
#include <time.h>
#include <unistd.h>

#include "debai_wl.h"

#define MAX_CLIENTS 4
#define MAX_OBJECTS 512
#define MAX_FDS 8
#define RX_SIZE 65536

enum iface {
    I_DISPLAY,
    I_REGISTRY,
    I_COMPOSITOR,
    I_SURFACE,
    I_REGION,
    I_SHM,
    I_POOL,
    I_BUFFER,
    I_WM_BASE,
    I_XDG_SURFACE,
    I_TOPLEVEL,
    I_SEAT,
    I_KEYBOARD,
    I_POINTER,
    I_OUTPUT,
    I_CALLBACK,
    I_SUBCOMPOSITOR,
    I_SUBSURFACE,
    I_DATA_MANAGER,
    I_DATA_SOURCE,
    I_DATA_DEVICE,
};

struct object {
    uint32_t id;
    uint32_t version;
    enum iface iface;
    int ref;           // pool fd, buffer pool index
    uint32_t off;      // buffer offset
    uint32_t w, h, stride, format;
    int mapped;        // pool mapping
    void *map;
    size_t map_size;
    uint32_t serial;   // callback / configure
    int attached;
    int damaged;
    int32_t dx0, dy0, dx1, dy1;
};

struct retired_pool {
    uint32_t id;
    void *map;
    size_t size;
};

struct client {
    int fd;
    uint32_t next_id;
    struct object objects[MAX_OBJECTS];
    int nobjects;
    uint8_t rx[RX_SIZE];
    size_t len;
    int fds[MAX_FDS];
    int nfds;
    struct retired_pool retired[8];
    int nretired;
};

static struct client clients[MAX_CLIENTS];
static int nclients;
static int listen_fd = -1;
static uint32_t serial_counter = 1;
static int running = 1;
static const char *capture_path;
static const char *keymap_path = "/tmp/g2-keymap.xkb";

static uint32_t next_serial(void) { return serial_counter++; }

static void seat_announce(struct client *c, struct object *seat);
static void send_enter(struct client *c, int keyboard, uint32_t surface);

static int keyboard_id = -1;
static int focus_surface = -1;
static uint32_t focus_serial;
static int pointer_id = -1;
static int pointer_surface = -1;
static uint32_t pointer_version;
static int32_t pointer_x, pointer_y;

static void logmsg(const char *fmt, ...) {
    va_list ap;
    va_start(ap, fmt);
    vfprintf(stderr, fmt, ap);
    va_end(ap);
    fputc('\n', stderr);
}

// ---------- wire ----------

struct wbuf {
    uint8_t data[4096];
    size_t len;
    int fd;
};

static void put_u32(struct wbuf *b, uint32_t v) {
    memcpy(b->data + b->len, &v, 4);
    b->len += 4;
}

static void put_i32(struct wbuf *b, int32_t v) { put_u32(b, (uint32_t)v); }

static void put_string(struct wbuf *b, const char *s) {
    uint32_t n = (uint32_t)strlen(s) + 1;
    put_u32(b, n);
    memcpy(b->data + b->len, s, n);
    b->len += n;
    while (b->len % 4) b->data[b->len++] = 0;
}

static void put_array_u32(struct wbuf *b, const uint32_t *v, uint32_t n) {
    put_u32(b, n * 4);
    for (uint32_t i = 0; i < n; i++) put_u32(b, v[i]);
}

static void event_begin(struct wbuf *b, uint32_t id, uint16_t opcode) {
    b->len = 0;
    b->fd = -1;
    put_u32(b, id);
    put_u32(b, 0); // size/opcode patched at send
    (void)opcode;
}

static void event_send(struct client *c, struct wbuf *b, uint16_t opcode) {
    uint32_t word = ((uint32_t)b->len << 16) | opcode;
    memcpy(b->data + 4, &word, 4);
    struct iovec iov = {b->data, b->len};
    struct msghdr msg = {0};
    msg.msg_iov = &iov;
    msg.msg_iovlen = 1;
    char cmsgbuf[CMSG_SPACE(sizeof(int))];
    if (b->fd >= 0) {
        msg.msg_control = cmsgbuf;
        msg.msg_controllen = sizeof(cmsgbuf);
        struct cmsghdr *cm = CMSG_FIRSTHDR(&msg);
        cm->cmsg_level = SOL_SOCKET;
        cm->cmsg_type = SCM_RIGHTS;
        cm->cmsg_len = CMSG_LEN(sizeof(int));
        memcpy(CMSG_DATA(cm), &b->fd, sizeof(int));
    }
    while (sendmsg(c->fd, &msg, MSG_NOSIGNAL) < 0 && errno == EINTR) {}
    if (b->fd >= 0) close(b->fd);
    b->fd = -1;
}

struct args {
    const uint8_t *p;
    const uint8_t *end;
    int fds[MAX_FDS];
    int nfds;
    int fdpos;
};

static uint32_t arg_u32(struct args *a) {
    uint32_t v = 0;
    if (a->p + 4 <= a->end) memcpy(&v, a->p, 4);
    a->p += 4;
    return v;
}

static int32_t arg_i32(struct args *a) { return (int32_t)arg_u32(a); }

static const char *arg_string(struct args *a, char *out, size_t outsz) {
    uint32_t n = arg_u32(a);
    out[0] = 0;
    if (n == 0 || a->p + n > a->end) return out;
    size_t copy = n < outsz ? n : outsz - 1;
    memcpy(out, a->p, copy);
    out[copy] = 0;
    a->p += (n + 3) & ~3u;
    return out;
}

static int arg_fd(struct args *a) {
    if (a->fdpos >= a->nfds) return -1;
    return a->fds[a->fdpos++];
}

// ---------- objects ----------

static struct object *obj_find(struct client *c, uint32_t id) {
    for (int i = 0; i < c->nobjects; i++)
        if (c->objects[i].id == id) return &c->objects[i];
    return NULL;
}

static struct object *obj_new(struct client *c, uint32_t id, enum iface iface) {
    if (c->nobjects >= MAX_OBJECTS) return NULL;
    struct object *o = &c->objects[c->nobjects++];
    memset(o, 0, sizeof(*o));
    o->id = id;
    o->iface = iface;
    o->ref = -1;
    logmsg("new id=%u iface=%d", id, iface);
    return o;
}

static void obj_del(struct client *c, struct object *o) {
    int i = (int)(o - c->objects);
    if (i < 0 || i >= c->nobjects) return;
    logmsg("del id=%u iface=%d", o->id, o->iface);
    c->objects[i] = c->objects[--c->nobjects];
}

// ---------- globals ----------

static const struct {
    const char *name;
    enum iface iface;
    uint32_t version;
} globals[] = {
    {"wl_compositor", I_COMPOSITOR, 4},
    {"wl_shm", I_SHM, 1},
    {"wl_seat", I_SEAT, 5},
    {"wl_output", I_OUTPUT, 3},
    {"xdg_wm_base", I_WM_BASE, 1},
    {"wl_subcompositor", I_SUBCOMPOSITOR, 1},
    {"wl_data_device_manager", I_DATA_MANAGER, 3},
};

static void send_registry_globals(struct client *c, uint32_t registry_id) {
    struct wbuf b;
    for (unsigned i = 0; i < sizeof(globals) / sizeof(globals[0]); i++) {
        event_begin(&b, registry_id, 0);
        put_u32(&b, i + 1);
        put_string(&b, globals[i].name);
        put_u32(&b, globals[i].version);
        event_send(c, &b, 0);
    }
}

static void send_display_error(struct client *c, uint32_t object, uint32_t code, const char *message) {
    struct wbuf b;
    event_begin(&b, 1, 0);
    put_u32(&b, object);
    put_u32(&b, code);
    put_string(&b, message);
    event_send(c, &b, 0);
    logmsg("protocol error object=%u code=%u %s", object, code, message);
}

// ---------- shm ----------

static void pool_map(struct object *o) {
    if (o->mapped || o->ref < 0) return;
    struct stat st;
    if (fstat(o->ref, &st) < 0) return;
    o->map_size = (size_t)st.st_size;
    o->map = mmap(NULL, o->map_size, PROT_READ, MAP_SHARED, o->ref, 0);
    if (o->map == MAP_FAILED) {
        o->map = NULL;
        o->map_size = 0;
        return;
    }
    o->mapped = 1;
}

static uint64_t fnv(const uint8_t *p, size_t n) {
    uint64_t h = 1469598103934665603ULL;
    for (size_t i = 0; i < n; i++) {
        h ^= p[i];
        h *= 1099511628211ULL;
    }
    return h;
}

// ---------- transport ----------

#define TX_SLOTS 3
#define TX_RETIRED 64
#define TX_PAGE 16384u
#define TX_MAX_SLOT (64u * 1024u * 1024u)

struct tx_slot {
    int live;
    int busy;
    uint64_t frame_seq;
    struct debai_wl_slot desc;
    uint8_t *map;
    size_t map_size;
    int valid;
    int32_t x0, y0, x1, y1;
};

struct tx_retired {
    struct debai_wl_slot desc;
    uint8_t *map;
    size_t map_size;
    int busy;
    uint64_t frame_seq;
};

static struct {
    int fd;
    struct tx_slot slots[TX_SLOTS];
    int next;
    uint32_t w, h, stride;
    struct tx_retired retired[TX_RETIRED];
    int nretired;
} tx = { .fd = -1 };

static uint32_t geometry_flags(uint32_t w, uint32_t h) {
    return (w & 0xffffu) | ((h & 0xffffu) << 16);
}

static void tx_slot_free(struct tx_slot *s) {
    if (s->map) munmap(s->map, s->map_size);
    if (s->live && tx.fd >= 0) {
        struct debai_wl_slot d = s->desc;
        if (ioctl(tx.fd, DEBAI_WL_IOC_DESTROY, &d) < 0)
            logmsg("transport: destroy slot %u: %s", s->desc.id, strerror(errno));
    }
    memset(s, 0, sizeof(*s));
}

static int tx_retire(struct tx_slot *s) {
    if (s->busy) {
        if (tx.nretired < TX_RETIRED) {
            tx.retired[tx.nretired++] = (struct tx_retired){
                .desc = s->desc, .map = s->map, .map_size = s->map_size,
                .busy = 1, .frame_seq = s->frame_seq};
            logmsg("transport: retired busy slot %u seq=%llu (awaiting release)", s->desc.id,
                   (unsigned long long)s->frame_seq);
        } else {
            /* Must never destroy an in-flight slot. */
            logmsg("transport: retired queue full, cannot retire busy slot %u seq=%llu", s->desc.id,
                   (unsigned long long)s->frame_seq);
            return -1;
        }
    } else {
        tx_slot_free(s);
        return 0;
    }
    memset(s, 0, sizeof(*s));
    return 0;
}

static int tx_slot_open(struct tx_slot *s, uint64_t need) {
    struct debai_wl_slot d = {.size = (uint32_t)((need + TX_PAGE - 1) & ~(uint64_t)(TX_PAGE - 1))};
    if (ioctl(tx.fd, DEBAI_WL_IOC_CREATE, &d) < 0) {
        logmsg("transport: create slot size=%u: %s", d.size, strerror(errno));
        return -1;
    }
    void *m = mmap(NULL, d.size, PROT_READ | PROT_WRITE, MAP_SHARED, tx.fd,
                   (off_t)d.id * DEBAI_WL_SLOT_STRIDE);
    if (m == MAP_FAILED) {
        struct debai_wl_slot dd = d;
        logmsg("transport: mmap slot %u: %s", d.id, strerror(errno));
        ioctl(tx.fd, DEBAI_WL_IOC_DESTROY, &dd);
        return -1;
    }
    s->desc = d;
    s->map = m;
    s->map_size = d.size;
    s->live = 1;
    logmsg("transport: slot id=%u size=%u", d.id, d.size);
    return 0;
}

static int tx_configure(uint32_t w, uint32_t h, uint32_t stride) {
    uint64_t need;
    if (w == 0 || h == 0 || w > 0xffff || h > 0xffff || stride == 0 || stride % 4 || stride < w * 4) {
        logmsg("transport: bad geometry %ux%u stride=%u", w, h, stride);
        return -1;
    }
    need = (uint64_t)stride * h;
    if (need > TX_MAX_SLOT) {
        logmsg("transport: frame %ux%u stride=%u is %llu bytes, over the slot limit", w, h, stride,
               (unsigned long long)need);
        return -1;
    }
    if (tx.w == w && tx.h == h && tx.stride == stride && tx.slots[0].live) return 0;
    if (tx.slots[0].live && need <= tx.slots[0].map_size) {
        tx.w = w;
        tx.h = h;
        tx.stride = stride;
        for (int i = 0; i < TX_SLOTS; i++) {
            tx.slots[i].valid = 0;
            tx.slots[i].x0 = tx.slots[i].y0 = tx.slots[i].x1 = tx.slots[i].y1 = 0;
        }
        logmsg("transport: geometry %ux%u stride=%u, slots reused", w, h, stride);
        return 0;
    }
    for (int i = 0; i < TX_SLOTS; i++) {
        if (tx.slots[i].live && tx_retire(&tx.slots[i]) < 0) {
            logmsg("transport: resize blocked, busy slot cannot be retired safely");
            return -1;
        }
    }
    for (int i = 0; i < TX_SLOTS; i++)
        if (tx_slot_open(&tx.slots[i], need) < 0) return -1;
    tx.w = w;
    tx.h = h;
    tx.stride = stride;
    tx.next = 0;
    logmsg("transport: geometry %ux%u stride=%u, %d slots", w, h, stride, TX_SLOTS);
    return 0;
}

static void tx_union(struct tx_slot *s, int32_t x0, int32_t y0, int32_t x1, int32_t y1) {
    if (x1 <= x0 || y1 <= y0) return;
    if (!s->valid) return;
    if (s->x1 <= s->x0 || s->y1 <= s->y0) {
        s->x0 = x0;
        s->y0 = y0;
        s->x1 = x1;
        s->y1 = y1;
        return;
    }
    if (x0 < s->x0) s->x0 = x0;
    if (y0 < s->y0) s->y0 = y0;
    if (x1 > s->x1) s->x1 = x1;
    if (y1 > s->y1) s->y1 = y1;
}

static int tx_release(uint32_t id, uint64_t frame_seq) {
    for (int i = 0; i < TX_SLOTS; i++) {
        struct tx_slot *s = &tx.slots[i];
        if (!s->live || s->desc.id != id) continue;
        if (!s->busy || s->frame_seq != frame_seq) return -1;
        s->busy = 0;
        s->frame_seq = 0;
        logmsg("transport: slot %u frame %llu released", id, (unsigned long long)frame_seq);
        return 0;
    }
    return -1;
}

#define TX_MAX_PENDING_ACK 64

static struct debai_wl_release tx_pending_ack[TX_MAX_PENDING_ACK];
static int tx_npending_ack;

static void tx_queue_pending_ack(const struct debai_wl_release *release) {
    for (int i = 0; i < tx_npending_ack; i++) {
        if (tx_pending_ack[i].slot == release->slot && tx_pending_ack[i].frame_seq == release->frame_seq)
            return;
    }
    if (tx_npending_ack < TX_MAX_PENDING_ACK) {
        tx_pending_ack[tx_npending_ack++] = *release;
    } else {
        /* Should not happen (bounded by DEBAI_WL_MAX_SLOTS); keep and log loudly. */
        logmsg("transport: BUG pending ack queue full (%d), cannot store slot=%u seq=%llu", tx_npending_ack,
               release->slot, (unsigned long long)release->frame_seq);
    }
}

static void tx_apply_acked_release(const struct debai_wl_release *release) {
    if (tx_release(release->slot, release->frame_seq) == 0)
        return;
    for (int i = 0; i < tx.nretired; i++) {
        if (tx.retired[i].desc.id == release->slot && tx.retired[i].frame_seq == release->frame_seq) {
            struct debai_wl_slot d = tx.retired[i].desc;
            munmap(tx.retired[i].map, tx.retired[i].map_size);
            if (tx.fd >= 0)
                ioctl(tx.fd, DEBAI_WL_IOC_DESTROY, &d);
            tx.retired[i] = tx.retired[--tx.nretired];
            logmsg("transport: retired slot %u seq=%llu released+destroyed", release->slot,
                   (unsigned long long)release->frame_seq);
            return;
        }
    }
    logmsg("transport: release raced with slot state slot=%u seq=%llu", release->slot,
           (unsigned long long)release->frame_seq);
}

enum tx_ack_outcome {
    TX_ACK_OK = 0,
    TX_ACK_TERMINAL,
    TX_ACK_DEAD,
    TX_ACK_UNRESOLVED,
};

/* Driver maps backend statuses explicitly:
 *   STATUS_OK                -> 0
 *   STATUS_RELEASE_TERMINAL  -> -EALREADY (unknown/obsolete/already released)
 *   STATUS_SLOT              -> -ESTALE  (structural slot rejection)
 *   any other backend status -> -EPROTO  (protocol error, not ambiguous ESTALE)
 * Only STATUS_RELEASE_TERMINAL / EALREADY is a confirmed terminal result.
 * ESTALE, EPROTO, EINVAL, ENOENT (and other errors) are unresolved: they never
 * free a local slot and never remove a pending ACK as resolved. */
static enum tx_ack_outcome tx_ack_outcome(int err) {
    if (err == 0) return TX_ACK_OK;
    if (err == EALREADY) return TX_ACK_TERMINAL;
    if (err == ENODEV || err == ENXIO || err == EBADF) return TX_ACK_DEAD;
    return TX_ACK_UNRESOLVED;
}

static void tx_flush_pending_acks(void) {
    int kept = 0;
    for (int i = 0; i < tx_npending_ack; i++) {
        struct debai_wl_release *r = &tx_pending_ack[i];
        int rc = ioctl(tx.fd, DEBAI_WL_IOC_ACK_RELEASE, r);
        if (rc == 0) {
            tx_apply_acked_release(r);
            continue;
        }
        int err = errno;
        enum tx_ack_outcome outcome = tx_ack_outcome(err);
        if (outcome == TX_ACK_DEAD) {
            for (int j = i; j < tx_npending_ack; j++)
                tx_pending_ack[kept++] = tx_pending_ack[j];
            tx_npending_ack = kept;
            return;
        }
        if (outcome == TX_ACK_TERMINAL) {
            logmsg("transport: pending release ack confirmed terminal (STATUS_RELEASE_TERMINAL/EALREADY) slot=%u seq=%llu",
                   r->slot, (unsigned long long)r->frame_seq);
            tx_apply_acked_release(r);
            continue;
        }
        logmsg("transport: pending release ack unresolved slot=%u seq=%llu: %s (conserved, not resolved)",
               r->slot, (unsigned long long)r->frame_seq, strerror(err));
        tx_pending_ack[kept++] = *r;
    }
    tx_npending_ack = kept;
}

static int tx_slot_is_known(const struct debai_wl_release *release) {
    for (int i = 0; i < TX_SLOTS; i++) {
        struct tx_slot *s = &tx.slots[i];
        if (s->live && s->desc.id == release->slot && s->busy && s->frame_seq == release->frame_seq)
            return 1;
    }
    for (int i = 0; i < tx.nretired; i++) {
        struct tx_retired *r = &tx.retired[i];
        if (r->desc.id == release->slot && r->busy && r->frame_seq == release->frame_seq)
            return 1;
    }
    return 0;
}

static void tx_drain_releases(void) {
    if (tx.fd < 0) return;
    tx_flush_pending_acks();
    for (;;) {
        struct debai_wl_release release = {0};
        if (tx_npending_ack >= TX_MAX_PENDING_ACK) {
            logmsg("transport: pending ack queue full, deferring dequeue until ack progress");
            return;
        }
        if (ioctl(tx.fd, DEBAI_WL_IOC_DEQUEUE_RELEASE, &release) < 0) {
            if (errno != EAGAIN && errno != EINTR && errno != ENODEV)
                logmsg("transport: dequeue release: %s", strerror(errno));
            return;
        }
        if (!tx_slot_is_known(&release)) {
            /* B5: unknown/stale release gets an explicit terminal outcome. */
            int rc = ioctl(tx.fd, DEBAI_WL_IOC_ACK_RELEASE, &release);
            if (rc == 0) {
                logmsg("transport: unknown release acked by backend slot=%u seq=%llu", release.slot,
                       (unsigned long long)release.frame_seq);
                continue;
            }
            int err = errno;
            enum tx_ack_outcome outcome = tx_ack_outcome(err);
            if (outcome == TX_ACK_TERMINAL) {
                logmsg("transport: unknown release confirmed terminal (STATUS_RELEASE_TERMINAL/EALREADY) slot=%u seq=%llu",
                       release.slot, (unsigned long long)release.frame_seq);
            } else if (outcome == TX_ACK_DEAD) {
                logmsg("transport: unknown release ack aborted, transport dead slot=%u seq=%llu err=%s", release.slot,
                       (unsigned long long)release.frame_seq, strerror(err));
                return;
            } else {
                tx_queue_pending_ack(&release);
                logmsg("transport: unknown release ack unresolved slot=%u seq=%llu err=%s (conserved, queued for retry)",
                       release.slot, (unsigned long long)release.frame_seq, strerror(err));
            }
            continue;
        }
        if (ioctl(tx.fd, DEBAI_WL_IOC_ACK_RELEASE, &release) < 0) {
            int err = errno;
            enum tx_ack_outcome outcome = tx_ack_outcome(err);
            if (outcome == TX_ACK_DEAD) {
                logmsg("transport: acknowledge release slot=%u seq=%llu: %s (transport dead)", release.slot,
                       (unsigned long long)release.frame_seq, strerror(err));
                return;
            }
            if (outcome == TX_ACK_TERMINAL) {
                logmsg("transport: release ack confirmed terminal (STATUS_RELEASE_TERMINAL/EALREADY) slot=%u seq=%llu",
                       release.slot, (unsigned long long)release.frame_seq);
                tx_apply_acked_release(&release);
                continue;
            }
            tx_queue_pending_ack(&release);
            logmsg("transport: release ack unresolved slot=%u seq=%llu: %s (slot kept, ACK conserved for retry)",
                   release.slot, (unsigned long long)release.frame_seq, strerror(err));
            continue;
        }
        tx_apply_acked_release(&release);
    }
}

static int tx_frame(const uint8_t *pixels, uint32_t w, uint32_t h, uint32_t stride,
                    int32_t dx0, int32_t dy0, int32_t dx1, int32_t dy1, uint64_t expect) {
    if (tx.fd < 0) return -1;
    if (tx_configure(w, h, stride) < 0) return -1;
    struct tx_slot *s = NULL;
    for (int i = 0; i < TX_SLOTS; i++) {
        struct tx_slot *cand = &tx.slots[(tx.next + i) % TX_SLOTS];
        if (cand->live && !cand->busy) {
            s = cand;
            tx.next = (tx.next + i + 1) % TX_SLOTS;
            break;
        }
    }
    if (!s) {
        logmsg("transport: every slot is still held, frame dropped");
        for (int i = 0; i < TX_SLOTS; i++) tx_union(&tx.slots[i], dx0, dy0, dx1, dy1);
        return 0;
    }
    int32_t cx0, cy0, cx1, cy1;
    if (!s->valid) {
        cx0 = 0;
        cy0 = 0;
        cx1 = (int32_t)w;
        cy1 = (int32_t)h;
    } else {
        cx0 = s->x0;
        cy0 = s->y0;
        cx1 = s->x1;
        cy1 = s->y1;
        if (dx1 > dx0 && dy1 > dy0) {
            if (cx1 <= cx0 || cy1 <= cy0) {
                cx0 = dx0;
                cy0 = dy0;
                cx1 = dx1;
                cy1 = dy1;
            } else {
                if (dx0 < cx0) cx0 = dx0;
                if (dy0 < cy0) cy0 = dy0;
                if (dx1 > cx1) cx1 = dx1;
                if (dy1 > cy1) cy1 = dy1;
            }
        }
        if (cx1 <= cx0 || cy1 <= cy0) return 0;
    }
    if (cx0 < 0) cx0 = 0;
    if (cy0 < 0) cy0 = 0;
    if (cx1 > (int32_t)w) cx1 = (int32_t)w;
    if (cy1 > (int32_t)h) cy1 = (int32_t)h;
    for (int32_t y = cy0; y < cy1; y++)
        memcpy(s->map + (size_t)y * stride + (size_t)cx0 * 4,
               pixels + (size_t)y * stride + (size_t)cx0 * 4,
               (size_t)(cx1 - cx0) * 4);

    struct debai_wl_send msg = {
        .cmd = DEBAI_WL_CMD_READ,
        .flags = geometry_flags(w, h),
        .slot = s->desc.id,
        .size = stride * h,
    };
    struct timespec ts;
    clock_gettime(CLOCK_MONOTONIC, &ts);
    uint64_t start = (uint64_t)ts.tv_sec * 1000000000ull + (uint64_t)ts.tv_nsec;
    if (ioctl(tx.fd, DEBAI_WL_IOC_SEND, &msg) < 0) {
        logmsg("transport: send slot %u size=%u flags=%08x: %s", msg.slot, msg.size, msg.flags,
               strerror(errno));
        return -1;
    }
    clock_gettime(CLOCK_MONOTONIC, &ts);
    uint64_t elapsed = (uint64_t)ts.tv_sec * 1000000000ull + (uint64_t)ts.tv_nsec - start;
    logmsg("transport: frame slot=%u %ux%u stride=%u copy=%d,%d %dx%d seq=%llu hash=%016llx "
           "%s latency=%llu ns wall=%llu ns",
           msg.slot, w, h, stride, cx0, cy0, cx1 - cx0, cy1 - cy0,
           (unsigned long long)msg.seq, (unsigned long long)msg.hash,
           msg.hash == expect ? "MATCH" : "MISMATCH",
           (unsigned long long)msg.latency_ns, (unsigned long long)elapsed);
    s->valid = 1;
    s->busy = 1;
    s->frame_seq = msg.seq;
    s->x0 = s->y0 = s->x1 = s->y1 = 0;
    for (int i = 0; i < TX_SLOTS; i++)
        if (&tx.slots[i] != s) tx_union(&tx.slots[i], dx0, dy0, dx1, dy1);
    return 0;
}

static int tx_open(const char *device) {
    tx.fd = open(device, O_RDWR | O_CLOEXEC);
    if (tx.fd < 0) {
        logmsg("transport: %s: %s", device, strerror(errno));
        return -1;
    }
    struct debai_wl_caps caps = {0};
    if (ioctl(tx.fd, DEBAI_WL_IOC_GET_CAPS, &caps) < 0) {
        logmsg("transport: %s: event-release caps required (GET_CAPS): %s", device, strerror(errno));
        close(tx.fd);
        tx.fd = -1;
        return -1;
    }
    if (caps.version < DEBAI_WL_VERSION_EVENT || !(caps.caps & DEBAI_WL_CAP_EVENT_RELEASE)) {
        logmsg("transport: %s: event-release capability missing (version=%u caps=0x%llx)",
               device, caps.version, (unsigned long long)caps.caps);
        close(tx.fd);
        tx.fd = -1;
        return -1;
    }
    logmsg("transport: %s open (event-release v%u)", device, caps.version);
    return 0;
}

static int tx_transport_dead(void) {
    if (tx.fd < 0) return 1;
    struct debai_wl_stats st;
    if (ioctl(tx.fd, DEBAI_WL_IOC_STATS, &st) == 0) return 0;
    return (errno == ENODEV || errno == ENXIO || errno == EBADF);
}

static void tx_shutdown_drain_acks(void) {
    /* B1: real shutdown loop. Do not exit while ACKs pending and transport alive.
     * Bounded retries per iteration; exits only on complete resolution or proven-dead transport. */
    int passes = 0;
    while (tx_npending_ack > 0) {
        tx_flush_pending_acks();
        if (tx_npending_ack == 0) break;
        if (tx_transport_dead()) {
            logmsg("transport: shutdown abandoned pending ACKs because transport is dead (ENODEV/ENXIO/EBADF)");
            for (int i = 0; i < tx_npending_ack; i++)
                logmsg("transport: dead-transport pending ack slot=%u seq=%llu", tx_pending_ack[i].slot,
                       (unsigned long long)tx_pending_ack[i].frame_seq);
            tx_npending_ack = 0;
            return;
        }
        usleep(10000);
        passes++;
        if (passes % 500 == 0)
            logmsg("transport: shutdown waiting for %d pending ACK(s), transport alive (pass %d)", tx_npending_ack, passes);
    }
}

static void tx_close(void) {
    tx_shutdown_drain_acks();
    for (int i = 0; i < TX_SLOTS; i++)
        if (tx.slots[i].live) tx_slot_free(&tx.slots[i]);
    for (int i = 0; i < tx.nretired; i++) {
        munmap(tx.retired[i].map, tx.retired[i].map_size);
        if (tx.fd >= 0) {
            struct debai_wl_slot d = tx.retired[i].desc;
            ioctl(tx.fd, DEBAI_WL_IOC_DESTROY, &d);
        }
    }
    tx.nretired = 0;
    if (tx.fd >= 0) close(tx.fd);
    tx.fd = -1;
}

static int pool_mapping(struct client *c, uint32_t id, void **map, size_t *size) {
    for (int i = 0; i < c->nobjects; i++)
        if (c->objects[i].iface == I_POOL && c->objects[i].id == id) {
            *map = c->objects[i].map;
            *size = c->objects[i].map_size;
            return *map != NULL;
        }
    for (int i = 0; i < c->nretired; i++)
        if (c->retired[i].id == id) {
            *map = c->retired[i].map;
            *size = c->retired[i].size;
            return 1;
        }
    return 0;
}

static void frame_commit(struct client *c, struct object *surface) {
    struct object *buffer = NULL;
    for (int i = 0; i < c->nobjects; i++)
        if (c->objects[i].iface == I_BUFFER && c->objects[i].id == (uint32_t)surface->ref) buffer = &c->objects[i];
    if (!buffer) return;
    void *pool_map = NULL;
    size_t pool_size = 0;
    if (!pool_mapping(c, (uint32_t)buffer->ref, &pool_map, &pool_size)) return;
    if ((size_t)buffer->off + (size_t)buffer->stride * buffer->h > pool_size) return;
    const uint8_t *pixels = (const uint8_t *)pool_map + buffer->off;
    uint64_t hash = fnv(pixels, (size_t)buffer->stride * buffer->h);
    logmsg("frame surface=%u buffer=%u %ux%u stride=%u format=%u hash=%016llx",
           surface->id, buffer->id, buffer->w, buffer->h, buffer->stride, buffer->format,
           (unsigned long long)hash);
    int32_t dx0 = 0, dy0 = 0, dx1 = (int32_t)buffer->w, dy1 = (int32_t)buffer->h;
    if (surface->damaged) {
        dx0 = surface->dx0;
        dy0 = surface->dy0;
        dx1 = surface->dx1;
        dy1 = surface->dy1;
    } else if (!surface->attached && tx.slots[tx.next].valid) {
        dx0 = dx1 = dy0 = dy1 = 0;
    }
    surface->damaged = 0;
    surface->attached = 0;
    if (buffer->format == 1 && (dx1 > dx0 || !tx.slots[tx.next].valid)) {
        if (tx_frame(pixels, buffer->w, buffer->h, buffer->stride, dx0, dy0, dx1, dy1, hash) < 0 && tx.fd < 0) {
            static int warned;
            if (!warned) {
                warned = 1;
                logmsg("transport: no debai-wl device, frames are only logged%s", capture_path ? " and captured" : "");
            }
        }
    } else if (buffer->format != 1) {
        logmsg("transport: format %u is not XRGB8888, not sent", buffer->format);
    }
    if (capture_path) {
        char path[256];
        snprintf(path, sizeof(path), "%s-%08u.ppm", capture_path, surface->serial++);
        FILE *f = fopen(path, "wb");
        if (f) {
            fprintf(f, "P6\n%u %u\n255\n", buffer->w, buffer->h);
            for (uint32_t y = 0; y < buffer->h; y++)
                for (uint32_t x = 0; x < buffer->w; x++) {
                    const uint8_t *s = pixels + (size_t)y * buffer->stride + (size_t)x * 4;
                    fputc(s[2], f);
                    fputc(s[1], f);
                    fputc(s[0], f);
                }
            fclose(f);
            logmsg("frame saved %s", path);
        }
    }
    struct wbuf b;
    event_begin(&b, buffer->id, 0);
    event_send(c, &b, 0); // wl_buffer.release
}

// ---------- requests ----------

static void handle_request(struct client *c, struct object *o, uint16_t opcode, struct args *a);

static void surface_damage(struct object *o, int32_t x, int32_t y, int32_t w, int32_t h) {
    if (w <= 0 || h <= 0) return;
    int32_t x1 = x + w, y1 = y + h;
    if (!o->damaged) {
        o->dx0 = x;
        o->dy0 = y;
        o->dx1 = x1;
        o->dy1 = y1;
        o->damaged = 1;
        return;
    }
    if (x < o->dx0) o->dx0 = x;
    if (y < o->dy0) o->dy0 = y;
    if (x1 > o->dx1) o->dx1 = x1;
    if (y1 > o->dy1) o->dy1 = y1;
}

static void dispatch(struct client *c, uint32_t id, uint16_t opcode, struct args *a) {
    struct object *o = obj_find(c, id);
    if (!o) {
        logmsg("unknown id=%u opcode=%u (objects:", id, opcode);
        for (int i = 0; i < c->nobjects; i++) logmsg("  %u=%d", c->objects[i].id, c->objects[i].iface);
        send_display_error(c, id, 0, "unknown object");
        return;
    }
    handle_request(c, o, opcode, a);
}

static void handle_request(struct client *c, struct object *o, uint16_t opcode, struct args *a) {
    struct wbuf b;
    switch (o->iface) {
    case I_DISPLAY:
        if (opcode == 1) { // get_registry
            uint32_t id = arg_u32(a);
            obj_new(c, id, I_REGISTRY);
            send_registry_globals(c, id);
        } else if (opcode == 0) { // sync
            uint32_t id = arg_u32(a);
            struct object *cb = obj_new(c, id, I_CALLBACK);
            (void)cb;
            event_begin(&b, id, 0);
            put_u32(&b, next_serial());
            event_send(c, &b, 0);
            event_begin(&b, o->id, 1); // delete_id
            put_u32(&b, id);
            event_send(c, &b, 1);
            obj_del(c, obj_find(c, id));
        }
        break;
    case I_REGISTRY:
        if (opcode == 0) { // bind
            uint32_t name = arg_u32(a);
            char iface[64];
            arg_string(a, iface, sizeof(iface));
            uint32_t version = arg_u32(a);
            uint32_t id = arg_u32(a);
            if (name < 1 || name > sizeof(globals) / sizeof(globals[0])) break;
            enum iface want = globals[name - 1].iface;
            struct object *no = obj_new(c, id, want);
            if (!no) break;
            no->version = version;
            if (want == I_SEAT) seat_announce(c, no);
        }
        break;
    case I_COMPOSITOR:
        if (opcode == 0) { // create_surface
            uint32_t id = arg_u32(a);
            struct object *s = obj_new(c, id, I_SURFACE);
            if (s) {
                for (int i = 0; i < c->nobjects; i++) {
                    if (c->objects[i].iface != I_OUTPUT) continue;
                    event_begin(&b, id, 0); // wl_surface.enter
                    put_u32(&b, c->objects[i].id);
                    event_send(c, &b, 0);
                }
            }
        } else if (opcode == 1) { // create_region
            obj_new(c, arg_u32(a), I_REGION);
        }
        break;
    case I_SURFACE:
        switch (opcode) {
        case 0: // destroy
            obj_del(c, o);
            break;
        case 1: { // attach
            int32_t buffer = arg_i32(a);
            arg_i32(a);
            arg_i32(a);
            o->ref = buffer;
            if (buffer >= 0) o->attached = 1;
            break;
        }
        case 2: { // damage
            int32_t x = arg_i32(a), y = arg_i32(a), w = arg_i32(a), h = arg_i32(a);
            surface_damage(o, x, y, w, h);
            break;
        }
        case 3: { // frame
            uint32_t id = arg_u32(a);
            obj_new(c, id, I_CALLBACK);
            event_begin(&b, id, 0);
            put_u32(&b, next_serial());
            event_send(c, &b, 0);
            break;
        }
        case 4: case 5: // set_opaque_region / set_input_region
            arg_u32(a);
            break;
        case 6: // commit
            frame_commit(c, o);
            if (keyboard_id >= 0 && focus_surface != (int)o->id) {
                focus_surface = (int)o->id;
                send_enter(c, keyboard_id, o->id);
            }
            break;
        case 7: // set_buffer_transform
            arg_i32(a);
            break;
        case 8: // set_buffer_scale
            arg_i32(a);
            break;
        case 9: { // damage_buffer
            int32_t x = arg_i32(a), y = arg_i32(a), w = arg_i32(a), h = arg_i32(a);
            surface_damage(o, x, y, w, h);
            break;
        }
        case 10: // offset
            arg_i32(a); arg_i32(a);
            break;
        }
        break;
    case I_SHM:
        if (opcode == 0) { // create_pool
            uint32_t id = arg_u32(a);
            int fd = arg_fd(a);
            arg_i32(a);
            struct object *p = obj_new(c, id, I_POOL);
            if (p) {
                p->ref = fd;
                pool_map(p);
            }
        }
        break;
    case I_POOL:
        if (opcode == 0) { // create_buffer
            uint32_t id = arg_u32(a);
            struct object *buf = obj_new(c, id, I_BUFFER);
            if (!buf) break;
            buf->ref = o->id;
            buf->off = arg_u32(a);
            buf->w = arg_u32(a);
            buf->h = arg_u32(a);
            buf->stride = arg_u32(a);
            buf->format = arg_u32(a);
        } else if (opcode == 1) { // destroy
            int used = 0;
            for (int i = 0; i < c->nobjects; i++)
                if (c->objects[i].iface == I_BUFFER && c->objects[i].ref == (int)o->id) used = 1;
            if (used && c->nretired < 8 && o->map) {
                c->retired[c->nretired++] = (struct retired_pool){o->id, o->map, o->map_size};
                o->map = NULL;
            } else if (o->map) {
                munmap(o->map, o->map_size);
            }
            if (o->ref >= 0) close(o->ref);
            obj_del(c, o);
        } else if (opcode == 2) { // resize
            arg_i32(a);
        }
        break;
    case I_BUFFER:
        if (opcode == 0) obj_del(c, o);
        break;
    case I_WM_BASE:
        if (opcode == 2) { // get_xdg_surface
            uint32_t id = arg_u32(a);
            arg_u32(a);
            obj_new(c, id, I_XDG_SURFACE);
        } else if (opcode == 3) { // pong
            arg_u32(a);
        } else if (opcode == 0) {
            obj_del(c, o);
        }
        break;
    case I_XDG_SURFACE:
        if (opcode == 1) { // get_toplevel
            uint32_t id = arg_u32(a);
            struct object *tl = obj_new(c, id, I_TOPLEVEL);
            (void)tl;
            uint32_t serial = next_serial();
            o->serial = serial;
            event_begin(&b, id, 0); // xdg_toplevel.configure
            put_i32(&b, 0);
            put_i32(&b, 0);
            put_array_u32(&b, NULL, 0);
            event_send(c, &b, 0);
            event_begin(&b, o->id, 0); // xdg_surface.configure
            put_u32(&b, serial);
            event_send(c, &b, 0);
        } else if (opcode == 3) { // set_window_geometry
            arg_i32(a); arg_i32(a); arg_i32(a); arg_i32(a);
        } else if (opcode == 4) { // ack_configure
            arg_u32(a);
        }
        break;
    case I_TOPLEVEL:
        switch (opcode) {
        case 0: obj_del(c, o); break;
        case 1: case 4: case 5: case 6: case 7: case 8: case 9: case 10: case 11: case 12: case 13:
            break;
        default:
            break;
        }
        break;
    case I_SEAT:
        switch (opcode) {
        case 0: { // get_pointer
            uint32_t id = arg_u32(a);
            obj_new(c, id, I_POINTER);
            pointer_id = (int)id;
            pointer_version = o->version;
            break;
        }
        case 1: { // get_keyboard
            uint32_t id = arg_u32(a);
            obj_new(c, id, I_KEYBOARD);
            keyboard_id = (int)id;
            if (focus_surface >= 0) send_enter(c, (int)id, (uint32_t)focus_surface);
            // keymap
            int fd = open(keymap_path, O_RDONLY);
            if (fd < 0) fd = open("/mnt/host/g2-keymap.xkb", O_RDONLY);
            if (fd < 0) logmsg("keymap %s: %s", keymap_path, strerror(errno));
            if (fd >= 0) {
                struct stat st;
                fstat(fd, &st);
                event_begin(&b, id, 0);
                put_u32(&b, 1); // XKB_V1
                put_u32(&b, (uint32_t)st.st_size);
                b.fd = fd;
                event_send(c, &b, 0);
            }
            event_begin(&b, id, 5); // repeat_info: Android repeats the keys, the client must not
            put_i32(&b, 0);
            put_i32(&b, 0);
            event_send(c, &b, 5);
            event_begin(&b, id, 4); // modifiers
            put_u32(&b, next_serial());
            put_u32(&b, 0); put_u32(&b, 0); put_u32(&b, 0); put_u32(&b, 0);
            event_send(c, &b, 4);
            break;
        }
        case 2: { // get_touch
            uint32_t id = arg_u32(a);
            obj_new(c, id, I_POINTER);
            break;
        }
        case 3: // release
            obj_del(c, o);
            break;
        }
        break;
    case I_KEYBOARD:
        if (opcode == 0) obj_del(c, o);
        break;
    case I_POINTER:
        if (opcode == 0) { arg_u32(a); }
        else if (opcode == 1) obj_del(c, o);
        break;
    case I_OUTPUT:
        if (opcode == 0) obj_del(c, o);
        break;
    case I_SUBCOMPOSITOR:
        if (opcode == 0) { // destroy
            obj_del(c, o);
        } else if (opcode == 1) { // create_subsurface
            uint32_t id = arg_u32(a);
            arg_u32(a);
            arg_u32(a);
            obj_new(c, id, I_SUBSURFACE);
        }
        break;
    case I_SUBSURFACE:
        if (opcode == 0) obj_del(c, o);
        else if (opcode == 1) { arg_i32(a); arg_i32(a); }
        else if (opcode == 4 || opcode == 5) o->serial = (uint32_t)opcode;
        break;
    case I_DATA_MANAGER:
        if (opcode == 0) obj_new(c, arg_u32(a), I_DATA_SOURCE);
        else if (opcode == 1) { obj_new(c, arg_u32(a), I_DATA_DEVICE); arg_u32(a); }
        break;
    case I_DATA_SOURCE:
        if (opcode == 0) arg_string(a, (char[64]){0}, 64);
        else if (opcode == 1) obj_del(c, o);
        else if (opcode == 2) arg_u32(a);
        break;
    case I_DATA_DEVICE:
        if (opcode == 0) { arg_u32(a); arg_u32(a); arg_u32(a); arg_u32(a); arg_u32(a); }
        else if (opcode == 1) arg_u32(a);
        else if (opcode == 2) obj_del(c, o);
        break;
    case I_REGION:
        if (opcode == 2) obj_del(c, o);
        else { arg_i32(a); arg_i32(a); arg_i32(a); arg_i32(a); }
        break;
    default:
        break;
    }
}

// ---------- seat announcements ----------

static void seat_announce(struct client *c, struct object *seat) {
    struct wbuf b;
    event_begin(&b, seat->id, 0); // capabilities
    put_u32(&b, 1 | 2);           // pointer | keyboard
    event_send(c, &b, 0);
    event_begin(&b, seat->id, 1); // name
    put_string(&b, "seat0");
    event_send(c, &b, 1);
}

// ---------- input ----------

static const struct {
    char ch;
    uint32_t code;
    int shift;
} keymap_us[] = {
    {'a', 30, 0}, {'b', 48, 0}, {'c', 46, 0}, {'d', 32, 0}, {'e', 18, 0}, {'f', 33, 0},
    {'g', 34, 0}, {'h', 35, 0}, {'i', 23, 0}, {'j', 36, 0}, {'k', 37, 0}, {'l', 38, 0},
    {'m', 50, 0}, {'n', 49, 0}, {'o', 24, 0}, {'p', 25, 0}, {'q', 16, 0}, {'r', 19, 0},
    {'s', 31, 0}, {'t', 20, 0}, {'u', 22, 0}, {'v', 47, 0}, {'w', 17, 0}, {'x', 45, 0},
    {'y', 21, 0}, {'z', 44, 0}, {' ', 57, 0}, {'1', 2, 0}, {'2', 3, 0}, {'3', 4, 0},
    {'4', 5, 0}, {'5', 6, 0}, {'6', 7, 0}, {'7', 8, 0}, {'8', 9, 0}, {'9', 10, 0},
    {'0', 11, 0}, {'-', 12, 0}, {'.', 52, 0}, {'/', 53, 0}, {'\n', 28, 0},
};

static void send_modifiers(struct client *c, uint32_t depressed, uint32_t locked) {
    struct wbuf b;
    event_begin(&b, keyboard_id, 4);
    put_u32(&b, next_serial());
    put_u32(&b, depressed);
    put_u32(&b, 0);
    put_u32(&b, locked);
    put_u32(&b, 0);
    event_send(c, &b, 4);
}

static void send_enter(struct client *c, int keyboard, uint32_t surface) {
    struct wbuf b;
    focus_serial = next_serial();
    event_begin(&b, keyboard, 1);
    put_u32(&b, focus_serial);
    put_u32(&b, surface);
    put_array_u32(&b, NULL, 0);
    event_send(c, &b, 1);
}

static void pointer_frame(void) {
    if (pointer_id < 0 || nclients < 1 || pointer_version < 5) return;
    struct wbuf b;
    event_begin(&b, pointer_id, 5);
    event_send(&clients[0], &b, 5);
}

static int pointer_ready(void) {
    return pointer_id >= 0 && nclients > 0 && pointer_surface == focus_surface;
}

static void pointer_motion(int32_t x, int32_t y) {
    pointer_x = x;
    pointer_y = y;
    if (!pointer_ready()) return;
    struct wbuf b;
    event_begin(&b, pointer_id, 2);
    put_u32(&b, 0);
    put_i32(&b, x);
    put_i32(&b, y);
    event_send(&clients[0], &b, 2);
    pointer_frame();
}

static void pointer_button(uint32_t button, int press) {
    if (!pointer_ready()) return;
    struct wbuf b;
    event_begin(&b, pointer_id, 3);
    put_u32(&b, next_serial());
    put_u32(&b, 0);
    put_u32(&b, button);
    put_u32(&b, press ? 1 : 0);
    event_send(&clients[0], &b, 3);
    pointer_frame();
}

static void pointer_axis(uint32_t axis, int32_t value) {
    if (!pointer_ready()) return;
    struct wbuf b;
    event_begin(&b, pointer_id, 4);
    put_u32(&b, 0);
    put_u32(&b, axis);
    put_i32(&b, value);
    event_send(&clients[0], &b, 4);
    pointer_frame();
}

static void send_key(struct client *c, uint32_t code, int press) {
    struct wbuf b;
    event_begin(&b, keyboard_id, 3);
    put_u32(&b, next_serial());
    put_u32(&b, 0);
    put_u32(&b, code);
    put_u32(&b, press ? 1 : 0);
    event_send(c, &b, 3);
}

#define KEY_BITS 768
static uint64_t keys_down[KEY_BITS / 64];
static uint32_t locked_mods;

static int key_is_down(uint32_t code) {
    return code < KEY_BITS && ((keys_down[code / 64] >> (code % 64)) & 1);
}

static void key_set(uint32_t code, int down) {
    if (code >= KEY_BITS) return;
    if (down) keys_down[code / 64] |= 1ull << (code % 64);
    else keys_down[code / 64] &= ~(1ull << (code % 64));
}

static uint32_t depressed_mods(void) {
    uint32_t m = 0;
    if (key_is_down(42) || key_is_down(54)) m |= 1;   // shift
    if (key_is_down(29) || key_is_down(97)) m |= 4;   // control
    if (key_is_down(56) || key_is_down(100)) m |= 8;  // alt
    if (key_is_down(125) || key_is_down(126)) m |= 64; // super
    return m;
}

static void key_event(uint32_t code, int press) {
    if (code >= KEY_BITS) return;
    if (press == key_is_down(code)) return;
    key_set(code, press);
    if (code == 58 && press) locked_mods ^= 2; // caps lock
    logmsg("input: key code=%u %s", code, press ? "press" : "release");
    if (nclients < 1 || keyboard_id < 0) return;
    struct client *c = &clients[0];
    send_key(c, code, press);
    send_modifiers(c, depressed_mods(), locked_mods);
}

static void type_text(const char *text) {
    if (nclients < 1 || keyboard_id < 0) return;
    struct client *c = &clients[0];
    int shift = 0;
    send_modifiers(c, 0, locked_mods);
    for (const char *p = text; *p; p++) {
        uint32_t code = 0;
        int need = 0;
        for (unsigned i = 0; i < sizeof(keymap_us) / sizeof(keymap_us[0]); i++) {
            if (keymap_us[i].ch == *p) {
                code = keymap_us[i].code;
                need = keymap_us[i].shift;
                break;
            }
        }
        if (!code) continue;
        if (need != shift) {
            shift = need;
            send_modifiers(c, shift ? 1 : 0, locked_mods);
        }
        send_key(c, code, 1);
        send_key(c, code, 0);
    }
}

// ---------- client loop ----------

static void client_close(struct client *c) {
    for (int i = 0; i < c->nobjects; i++) {
        if (c->objects[i].iface == I_POOL && c->objects[i].map)
            munmap(c->objects[i].map, c->objects[i].map_size);
        if (c->objects[i].ref >= 0 && c->objects[i].iface == I_POOL) close(c->objects[i].ref);
    }
    for (int i = 0; i < c->nretired; i++)
        if (c->retired[i].map) munmap(c->retired[i].map, c->retired[i].size);
    close(c->fd);
    *c = clients[--nclients];
}

static int client_read(struct client *c) {
    struct msghdr msg = {0};
    struct iovec iov = {c->rx + c->len, RX_SIZE - c->len};
    char cmsgbuf[CMSG_SPACE(sizeof(int) * MAX_FDS)];
    msg.msg_iov = &iov;
    msg.msg_iovlen = 1;
    msg.msg_control = cmsgbuf;
    msg.msg_controllen = sizeof(cmsgbuf);
    ssize_t n = recvmsg(c->fd, &msg, MSG_DONTWAIT | MSG_CMSG_CLOEXEC);
    if (n < 0 && (errno == EAGAIN || errno == EWOULDBLOCK)) return 0;
    if (n <= 0) return -1;
    c->nfds = 0;
    for (struct cmsghdr *cm = CMSG_FIRSTHDR(&msg); cm; cm = CMSG_NXTHDR(&msg, cm)) {
        if (cm->cmsg_level == SOL_SOCKET && cm->cmsg_type == SCM_RIGHTS) {
            int count = (int)((cm->cmsg_len - CMSG_LEN(0)) / sizeof(int));
            memcpy(c->fds, CMSG_DATA(cm), count * sizeof(int));
            c->nfds = count;
        }
    }
    c->len += (size_t)n;
    size_t pos = 0;
    while (c->len - pos >= 8) {
        uint32_t id, word;
        memcpy(&id, c->rx + pos, 4);
        memcpy(&word, c->rx + pos + 4, 4);
        uint32_t size = word >> 16;
        uint16_t opcode = word & 0xffff;
        if (size < 8 || c->len - pos < size) break;
        struct args a = {c->rx + pos + 8, c->rx + pos + size, {0}, c->nfds, 0};
        memcpy(a.fds, c->fds, sizeof(int) * (size_t)c->nfds);
        dispatch(c, id, opcode, &a);
        pos += size;
        c->nfds = 0;
    }
    if (pos) {
        memmove(c->rx, c->rx + pos, c->len - pos);
        c->len -= pos;
    }
    return 0;
}

static int listen_unix(const char *path) {
    unlink(path);
    int fd = socket(AF_UNIX, SOCK_STREAM | SOCK_CLOEXEC, 0);
    if (fd < 0) return -1;
    struct sockaddr_un addr = {.sun_family = AF_UNIX};
    snprintf(addr.sun_path, sizeof(addr.sun_path), "%s", path);
    if (bind(fd, (struct sockaddr *)&addr, sizeof(addr)) < 0 || listen(fd, 8) < 0) {
        close(fd);
        return -1;
    }
    return fd;
}

static void on_signal(int sig) {
    (void)sig;
    running = 0;
}

#ifndef DEBAI_WL_AGENT_NO_MAIN
int main(int argc, char **argv) {
    const char *path = argc > 1 ? argv[1] : "/tmp/g2-wayland-0";
    capture_path = argc > 2 && strcmp(argv[2], "-") ? argv[2] : NULL;
    if (argc > 3 && strcmp(argv[3], "-")) keymap_path = argv[3];
    const char *device = getenv("DEBAI_WL_DEVICE") ?: "/dev/debai-wl";
    signal(SIGPIPE, SIG_IGN);
    signal(SIGINT, on_signal);
    signal(SIGTERM, on_signal);
    if (tx_open(device) < 0 && !capture_path) {
        logmsg("no %s and no capture prefix: nothing would show the frames", device);
        return 1;
    }
    listen_fd = listen_unix(path);
    if (listen_fd < 0) {
        logmsg("listen %s: %s", path, strerror(errno));
        tx_close();
        return 1;
    }
    logmsg("agent listening on %s keymap=%s capture=%s", path, keymap_path, capture_path ? capture_path : "off");
    while (running) {
        int polled_clients = nclients;
        struct pollfd fds[MAX_CLIENTS + 2];
        nfds_t nfds = 0;
        int tx_index = -1;
        fds[nfds].fd = listen_fd;
        fds[nfds].events = POLLIN;
        nfds++;
        if (tx.fd >= 0) {
            tx_index = (int)nfds;
            fds[nfds].fd = tx.fd;
            fds[nfds].events = POLLIN;
            nfds++;
        }
        int client_base = (int)nfds;
        for (int i = 0; i < polled_clients; i++) {
            fds[nfds].fd = clients[i].fd;
            fds[nfds].events = POLLIN;
            nfds++;
        }
        int n = poll(fds, nfds, 1000);
        if (n < 0 && errno != EINTR) break;
        if (n < 0) continue;
        if (tx_index >= 0 && (fds[tx_index].revents & (POLLIN | POLLHUP | POLLERR)))
            tx_drain_releases();
        else if (tx.fd >= 0)
            tx_flush_pending_acks();
        for (int i = polled_clients - 1; i >= 0; i--) {
            if (fds[client_base + i].revents & (POLLIN | POLLHUP | POLLERR)) {
                if (client_read(&clients[i]) < 0) client_close(&clients[i]);
            }
        }
        if (fds[0].revents & POLLIN) {
            int fd = accept(listen_fd, NULL, NULL);
            if (fd >= 0 && nclients < MAX_CLIENTS) {
                struct client *c = &clients[nclients++];
                memset(c, 0, sizeof(*c));
                c->fd = fd;
                c->next_id = 2;
                obj_new(c, 1, I_DISPLAY);
            } else if (fd >= 0) {
                close(fd);
            }
        }
    }
    tx_close();
    return 0;
}
#endif
