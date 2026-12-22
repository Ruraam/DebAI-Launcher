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
#include <sys/mman.h>
#include <sys/socket.h>
#include <sys/stat.h>
#include <sys/un.h>
#include <time.h>
#include <unistd.h>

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
    enum iface iface;
    int ref;           // pool fd, buffer pool index
    uint32_t off;      // buffer offset
    uint32_t w, h, stride, format;
    int mapped;        // pool mapping
    void *map;
    size_t map_size;
    uint32_t serial;   // callback / configure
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
};

static struct client clients[MAX_CLIENTS];
static int nclients;
static int listen_fd = -1;
static uint32_t serial_counter = 1;
static int running = 1;
static const char *capture_path;

static uint32_t next_serial(void) { return serial_counter++; }

static void seat_announce(struct client *c, struct object *seat);
static void send_enter(struct client *c, int keyboard, uint32_t surface);

static int keyboard_id = -1;
static int focus_surface = -1;
static uint32_t focus_serial;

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

static void pool_map(struct client *c, struct object *o) {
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

static void frame_commit(struct client *c, struct object *surface) {
    struct object *buffer = NULL;
    for (int i = 0; i < c->nobjects; i++)
        if (c->objects[i].iface == I_BUFFER && c->objects[i].id == (uint32_t)surface->ref) buffer = &c->objects[i];
    if (!buffer) return;
    struct object *pool = NULL;
    for (int i = 0; i < c->nobjects; i++)
        if (c->objects[i].iface == I_POOL && c->objects[i].id == (uint32_t)buffer->ref) pool = &c->objects[i];
    if (!pool || !pool->map) return;
    if ((size_t)buffer->off + (size_t)buffer->stride * buffer->h > pool->map_size) return;
    const uint8_t *pixels = (const uint8_t *)pool->map + buffer->off;
    uint64_t hash = fnv(pixels, (size_t)buffer->stride * buffer->h);
    logmsg("frame surface=%u buffer=%u %ux%u stride=%u format=%u hash=%016llx",
           surface->id, buffer->id, buffer->w, buffer->h, buffer->stride, buffer->format,
           (unsigned long long)hash);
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
            (void)version;
            if (!no) break;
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
            break;
        }
        case 2: // damage
            arg_i32(a); arg_i32(a); arg_i32(a); arg_i32(a);
            break;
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
        case 9: // damage_buffer
            arg_i32(a); arg_i32(a); arg_i32(a); arg_i32(a);
            break;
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
                pool_map(c, p);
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
            if (o->map) munmap(o->map, o->map_size);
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
            break;
        }
        case 1: { // get_keyboard
            uint32_t id = arg_u32(a);
            obj_new(c, id, I_KEYBOARD);
            keyboard_id = (int)id;
            if (focus_surface >= 0) send_enter(c, (int)id, (uint32_t)focus_surface);
            // keymap
            int fd = open("/tmp/g2-keymap.xkb", O_RDONLY);
            if (fd >= 0) {
                struct stat st;
                fstat(fd, &st);
                event_begin(&b, id, 0);
                put_u32(&b, 1); // XKB_V1
                put_u32(&b, (uint32_t)st.st_size);
                b.fd = fd;
                event_send(c, &b, 0);
            }
            event_begin(&b, id, 5); // repeat_info
            put_i32(&b, 25);
            put_i32(&b, 600);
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

static void send_modifiers(struct client *c, int shift) {
    struct wbuf b;
    event_begin(&b, keyboard_id, 4);
    put_u32(&b, next_serial());
    put_u32(&b, shift ? 1 : 0);
    put_u32(&b, 0);
    put_u32(&b, 0);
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

static void send_key(struct client *c, uint32_t code, int shift, int press) {
    struct wbuf b;
    event_begin(&b, keyboard_id, 3);
    put_u32(&b, next_serial());
    put_u32(&b, 0);
    put_u32(&b, code);
    put_u32(&b, press ? 1 : 0);
    event_send(c, &b, 3);
}

static void type_text(const char *text) {
    if (nclients < 1 || keyboard_id < 0) return;
    struct client *c = &clients[0];
    int shift = 0;
    send_modifiers(c, 0);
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
            send_modifiers(c, shift);
        }
        send_key(c, code, shift, 1);
        send_key(c, code, shift, 0);
    }
}

// ---------- client loop ----------

static void client_close(struct client *c) {
    for (int i = 0; i < c->nobjects; i++) {
        if (c->objects[i].iface == I_POOL && c->objects[i].map)
            munmap(c->objects[i].map, c->objects[i].map_size);
        if (c->objects[i].ref >= 0 && c->objects[i].iface == I_POOL) close(c->objects[i].ref);
    }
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

int main(int argc, char **argv) {
    const char *path = argc > 1 ? argv[1] : "/tmp/g2-wayland-0";
    capture_path = argc > 2 ? argv[2] : NULL;
    signal(SIGPIPE, SIG_IGN);
    listen_fd = listen_unix(path);
    if (listen_fd < 0) {
        logmsg("listen %s: %s", path, strerror(errno));
        return 1;
    }
    logmsg("agent listening on %s", path);
    while (running) {
        struct pollfd fds[MAX_CLIENTS + 2];
        fds[0].fd = listen_fd;
        fds[0].events = POLLIN;
        fds[1].fd = 0;
        fds[1].events = POLLIN;
        for (int i = 0; i < nclients; i++) {
            fds[i + 2].fd = clients[i].fd;
            fds[i + 2].events = POLLIN;
        }
        int n = poll(fds, (nfds_t)(nclients + 2), 1000);
        if (n < 0 && errno != EINTR) break;
        if (n <= 0) continue;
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
        if (fds[1].revents & POLLIN) {
            char line[256];
            if (fgets(line, sizeof(line), stdin)) {
                size_t n = strlen(line);
                while (n && (line[n - 1] == '\n' || line[n - 1] == '\r')) line[--n] = 0;
                if (strncmp(line, "type ", 5) == 0) type_text(line + 5);
                else type_text(line);
            }
        }
        for (int i = nclients - 1; i >= 0; i--) {
            if (fds[i + 2].revents & (POLLIN | POLLHUP | POLLERR)) {
                if (client_read(&clients[i]) < 0) client_close(&clients[i]);
            }
        }
    }
    return 0;
}
