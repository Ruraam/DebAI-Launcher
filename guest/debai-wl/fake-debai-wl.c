// SPDX-License-Identifier: MIT
#define _GNU_SOURCE
#include <dlfcn.h>
#include <errno.h>
#include <fcntl.h>
#include <stdarg.h>
#include <stdint.h>
#include <stdio.h>
#include <string.h>
#include <sys/ioctl.h>
#include <sys/mman.h>
#include <unistd.h>

#include "debai_wl.h"

#define MAXS 64
struct slot {
    int live;
    uint32_t size;
    void *map;
};
static struct slot slots[MAXS];
static int fake_fd = -1;
static int next_id;

static int (*real_open)(const char *, int, ...);
static int (*real_close)(int);
static int (*real_ioctl)(int, unsigned long, ...);
static void *(*real_mmap)(void *, size_t, int, int, int, off_t);
static int (*real_munmap)(void *, size_t);

static void init(void) {
    if (real_open) return;
    real_open = dlsym(RTLD_NEXT, "open");
    real_close = dlsym(RTLD_NEXT, "close");
    real_ioctl = dlsym(RTLD_NEXT, "ioctl");
    real_mmap = dlsym(RTLD_NEXT, "mmap");
    real_munmap = dlsym(RTLD_NEXT, "munmap");
    fake_fd = memfd_create("fake-debai-wl", 0);
}

static uint64_t fnv(const uint8_t *p, size_t n) {
    uint64_t h = 1469598103934665603ULL;
    for (size_t i = 0; i < n; i++) {
        h ^= p[i];
        h *= 1099511628211ULL;
    }
    return h;
}

int open(const char *path, int flags, ...) {
    init();
    if (strcmp(path, "/dev/debai-wl") == 0) return fake_fd;
    va_list ap;
    va_start(ap, flags);
    int mode = va_arg(ap, int);
    va_end(ap);
    return real_open(path, flags, mode);
}

int close(int fd) {
    init();
    if (fd == fake_fd) return 0;
    return real_close(fd);
}

void *mmap(void *addr, size_t len, int prot, int flags, int fd, off_t off) {
    init();
    if (fd == fake_fd) {
        uint32_t id = (uint32_t)(off / DEBAI_WL_SLOT_STRIDE);
        if (off % DEBAI_WL_SLOT_STRIDE || id >= MAXS || !slots[id].live || len != slots[id].size) {
            errno = EINVAL;
            return MAP_FAILED;
        }
        void *m = real_mmap(NULL, len, prot, MAP_SHARED | MAP_ANONYMOUS, -1, 0);
        if (m != MAP_FAILED) slots[id].map = m;
        return m;
    }
    return real_mmap(addr, len, prot, flags, fd, off);
}

int munmap(void *addr, size_t len) {
    init();
    for (int i = 0; i < MAXS; i++) {
        if (slots[i].live && slots[i].map == addr) {
            slots[i].map = NULL;
            return real_munmap(addr, len);
        }
    }
    return real_munmap(addr, len);
}

int ioctl(int fd, unsigned long req, ...) {
    init();
    va_list ap;
    va_start(ap, req);
    void *arg = va_arg(ap, void *);
    va_end(ap);
    if (fd != fake_fd) return real_ioctl(fd, req, arg);
    if (req == DEBAI_WL_IOC_CREATE) {
        struct debai_wl_slot *s = arg;
        if (next_id >= MAXS) return -1;
        int id = next_id++;
        slots[id].live = 1;
        slots[id].size = (s->size + 16383) & ~16383u;
        s->id = id;
        s->size = slots[id].size;
        fprintf(stderr, "fake: create id=%u size=%u\n", s->id, s->size);
        return 0;
    }
    if (req == DEBAI_WL_IOC_DESTROY) {
        struct debai_wl_slot *s = arg;
        if (s->id >= MAXS || !slots[s->id].live) return -1;
        slots[s->id].live = 0;
        fprintf(stderr, "fake: destroy id=%u\n", s->id);
        return 0;
    }
    if (req == DEBAI_WL_IOC_SEND) {
        struct debai_wl_send *s = arg;
        if (s->slot >= MAXS || !slots[s->slot].live || !slots[s->slot].map) return -1;
        if (s->size > slots[s->slot].size) return -1;
        uint32_t w = s->flags & 0xffff;
        uint32_t h = s->flags >> 16;
        uint64_t hash = fnv(slots[s->slot].map, s->size);
        s->seq++;
        s->hash = hash;
        s->bytes = s->size;
        s->status = 0;
        s->latency_ns = 1;
        fprintf(stderr, "fake: send slot=%u size=%u flags=%08x %ux%u hash=%016llx\n", s->slot, s->size,
                s->flags, w, h, (unsigned long long)hash);
        return 0;
    }
    return real_ioctl(fd, req, arg);
}
