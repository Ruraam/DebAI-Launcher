#include <errno.h>
#include <fcntl.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/ioctl.h>
#include <sys/mman.h>
#include <time.h>
#include <unistd.h>

#include "debai_wl.h"

#define DEVICE "/dev/debai-wl"

static int failures;

static void check(const char *what, int ok, long got, long want) {
    printf("DEBAI_WL check %-28s %s got=%ld want=%ld\n", what, ok ? "OK" : "FAIL", got, want);
    if (!ok) failures++;
}

static uint64_t fnv(const uint8_t *p, size_t n) {
    uint64_t h = 1469598103934665603ULL;
    for (size_t i = 0; i < n; i++) {
        h ^= p[i];
        h *= 1099511628211ULL;
    }
    return h;
}

static uint8_t pattern(uint64_t seed, uint64_t off) {
    return (uint8_t)((uint8_t)seed + (uint8_t)off * 131 + (uint8_t)(off >> 8) * 17);
}

static uint64_t now_ns(void) {
    struct timespec ts;
    clock_gettime(CLOCK_MONOTONIC, &ts);
    return (uint64_t)ts.tv_sec * 1000000000ULL + ts.tv_nsec;
}

static int cmp_u64(const void *a, const void *b) {
    uint64_t x = *(const uint64_t *)a, y = *(const uint64_t *)b;
    return x < y ? -1 : x > y;
}

static uint64_t free_kb(void) {
    char line[128];
    uint64_t kb = 0;
    FILE *f = fopen("/proc/meminfo", "r");
    if (!f) return 0;
    while (fgets(line, sizeof(line), f)) {
        if (sscanf(line, "MemFree: %llu kB", (unsigned long long *)&kb) == 1) break;
    }
    fclose(f);
    return kb;
}

static int send_cmd(int fd, uint32_t cmd, uint32_t slot, uint32_t size, uint64_t seed, struct debai_wl_send *out) {
    struct debai_wl_send s;
    memset(&s, 0, sizeof(s));
    s.cmd = cmd;
    s.slot = slot;
    s.size = size;
    s.seed = seed;
    int r = ioctl(fd, DEBAI_WL_IOC_SEND, &s);
    if (r < 0) return -errno;
    if (out) *out = s;
    if (s.status) return -s.status;
    return 0;
}

static int create_slot(int fd, uint32_t size, struct debai_wl_slot *slot) {
    memset(slot, 0, sizeof(*slot));
    slot->size = size;
    if (ioctl(fd, DEBAI_WL_IOC_CREATE, slot) < 0) return -errno;
    return 0;
}

static int destroy_slot(int fd, uint32_t id) {
    struct debai_wl_slot slot;
    memset(&slot, 0, sizeof(slot));
    slot.id = id;
    if (ioctl(fd, DEBAI_WL_IOC_DESTROY, &slot) < 0) return -errno;
    return 0;
}

static uint8_t *map_slot(int fd, uint32_t id, uint32_t size) {
    return mmap(NULL, size, PROT_READ | PROT_WRITE, MAP_SHARED, fd, (off_t)id * DEBAI_WL_SLOT_STRIDE);
}

static void latency(int fd, uint32_t slot, int count) {
    uint64_t *samples = calloc(count, sizeof(uint64_t));
    int n = 0;
    uint64_t wall = 0;
    for (int i = 0; i < count; i++) {
        struct debai_wl_send s;
        uint64_t t0 = now_ns();
        int r = send_cmd(fd, DEBAI_WL_CMD_READ, slot, 4096, 0, &s);
        wall += now_ns() - t0;
        if (r < 0) {
            printf("DEBAI_WL latency error=%d at=%d\n", r, i);
            break;
        }
        samples[n++] = s.latency_ns;
    }
    qsort(samples, n, sizeof(uint64_t), cmp_u64);
    if (n > 0) {
        printf("DEBAI_WL latency samples=%d min=%llu median=%llu p95=%llu p99=%llu max=%llu ns wall_avg_ms=%.3f\n",
               n,
               (unsigned long long)samples[0],
               (unsigned long long)samples[n / 2],
               (unsigned long long)samples[(int)(n * 0.95)],
               (unsigned long long)samples[(int)(n * 0.99)],
               (unsigned long long)samples[n - 1],
               wall / 1e6 / n);
    }
    free(samples);
}

static void throughput(int fd, uint32_t slot, uint32_t slot_size, uint32_t size, int runs) {
    if (size > slot_size) {
        printf("DEBAI_WL throughput skip size=%u slot=%u\n", size, slot_size);
        return;
    }
    for (int cmd = 0; cmd < 2; cmd++) {
        uint64_t best = UINT64_MAX;
        uint64_t total = 0;
        int ok = 0;
        for (int i = 0; i < runs; i++) {
            struct debai_wl_send s;
            int r = send_cmd(fd, cmd ? DEBAI_WL_CMD_WRITE : DEBAI_WL_CMD_READ, slot, size, (uint64_t)i + 1, &s);
            if (r < 0) {
                printf("DEBAI_WL throughput error=%d cmd=%d size=%u\n", r, cmd, size);
                return;
            }
            total += s.latency_ns;
            if (s.latency_ns < best) best = s.latency_ns;
            ok++;
        }
        if (ok) {
            double mib = size / 1048576.0;
            printf("DEBAI_WL %s size=%u runs=%d best_ms=%.3f best_MiB_s=%.2f mean_MiB_s=%.2f\n",
                   cmd ? "write" : "read",
                   size,
                   ok,
                   best / 1e6,
                   mib / (best / 1e9),
                   mib * ok / (total / 1e9));
        }
    }
}

static void check_invalid(int fd, uint32_t slot_id, uint32_t slot_size) {
    struct debai_wl_slot slot;
    struct debai_wl_send s;
    char c;
    int r;

    r = create_slot(fd, 0, &slot);
    check("create size 0", r == -EINVAL, -r, EINVAL);
    r = create_slot(fd, (128u << 20), &slot);
    check("create size 128MiB", r == -EINVAL, -r, EINVAL);
    r = send_cmd(fd, DEBAI_WL_CMD_READ, 999, 4096, 0, &s);
    check("send unknown slot", r == -ENOENT, -r, ENOENT);
    r = send_cmd(fd, DEBAI_WL_CMD_READ, slot_id, slot_size * 2, 0, &s);
    check("send size over slot", r == -EINVAL, -r, EINVAL);
    r = send_cmd(fd, 99, slot_id, 4096, 0, &s);
    check("send bad cmd", r == -EINVAL, -r, EINVAL);
    r = destroy_slot(fd, 999);
    check("destroy unknown slot", r == -ENOENT, -r, ENOENT);
    void *p = mmap(NULL, 4096, PROT_READ, MAP_SHARED, fd, DEBAI_WL_SLOT_STRIDE + 4096);
    check("mmap unaligned offset", p == MAP_FAILED && errno == EINVAL, p == MAP_FAILED ? errno : 0, EINVAL);
    p = mmap(NULL, 4096, PROT_READ, MAP_SHARED, fd, (off_t)999 * DEBAI_WL_SLOT_STRIDE);
    check("mmap unknown slot", p == MAP_FAILED && errno == ENOENT, p == MAP_FAILED ? errno : 0, ENOENT);
    p = map_slot(fd, slot_id, slot_size + (uint32_t)sysconf(_SC_PAGESIZE));
    check("mmap wrong size", p == MAP_FAILED && errno == EINVAL, p == MAP_FAILED ? errno : 0, EINVAL);
    r = read(fd, &c, 1);
    check("read on device", r == -1 && errno == EINVAL, r == -1 ? errno : 0, EINVAL);
}

static void check_concurrent(int fd) {
    struct debai_wl_slot a, b;
    struct debai_wl_send s;
    int r;

    check("create slot a", create_slot(fd, 4096, &a) == 0, 0, 0);
    check("create slot b", create_slot(fd, 4096, &b) == 0, 0, 0);
    uint8_t *pa = map_slot(fd, a.id, a.size);
    uint8_t *pb = map_slot(fd, b.id, b.size);
    if (pa == MAP_FAILED || pb == MAP_FAILED || a.id == b.id) {
        check("map both slots", 0, 0, 1);
        return;
    }
    memset(pa, 0xAA, a.size);
    memset(pb, 0xBB, b.size);
    uint64_t ha = fnv(pa, a.size), hb = fnv(pb, b.size);
    r = send_cmd(fd, DEBAI_WL_CMD_READ, a.id, a.size, 0, &s);
    check("read slot a hash", r == 0 && s.hash == ha, (long)s.hash, (long)ha);
    r = send_cmd(fd, DEBAI_WL_CMD_READ, b.id, b.size, 0, &s);
    check("read slot b hash", r == 0 && s.hash == hb, (long)s.hash, (long)hb);
    r = send_cmd(fd, DEBAI_WL_CMD_WRITE, a.id, a.size, 7, &s);
    int b_kept = 1;
    for (uint32_t i = 0; i < b.size && b_kept; i++) b_kept = pb[i] == 0xBB;
    check("write a leaves b", r == 0 && b_kept, b_kept, 1);
    int a_written = 1;
    for (uint32_t i = 0; i < a.size && a_written; i++) a_written = pa[i] == pattern(7, i);
    check("write a content", a_written, a_written, 1);
    munmap(pa, a.size);
    munmap(pb, b.size);
    check("destroy slot a", destroy_slot(fd, a.id) == 0, 0, 0);
    check("destroy slot b", destroy_slot(fd, b.id) == 0, 0, 0);
    r = send_cmd(fd, DEBAI_WL_CMD_READ, a.id, 4096, 0, &s);
    check("send destroyed slot", r == -ENOENT, -r, ENOENT);
}

static void check_lifecycle(int fd, int cycles) {
    struct debai_wl_slot slot;
    struct debai_wl_send s;
    uint64_t before = free_kb();
    int bad = 0;
    for (int i = 0; i < cycles; i++) {
        if (create_slot(fd, 4096, &slot) < 0) { bad = i + 1; break; }
        uint8_t *p = map_slot(fd, slot.id, slot.size);
        if (p == MAP_FAILED) { bad = i + 1; break; }
        memset(p, 0x5A, slot.size);
        uint64_t h = fnv(p, slot.size);
        int r = send_cmd(fd, DEBAI_WL_CMD_READ, slot.id, slot.size, 0, &s);
        munmap(p, slot.size);
        if (r < 0 || s.hash != h) { bad = i + 1; destroy_slot(fd, slot.id); break; }
        if (destroy_slot(fd, slot.id) < 0) { bad = i + 1; break; }
    }
    uint64_t after = free_kb();
    check("lifecycle create/send/destroy", bad == 0, bad, 0);
    long delta = (long)after - (long)before;
    check("lifecycle free memory", delta > -2048 && delta < 2048, delta, 0);
    printf("DEBAI_WL lifecycle cycles=%d memfree_before=%llu after=%llu kB\n",
           cycles, (unsigned long long)before, (unsigned long long)after);
}

static void check_quota(int fd) {
    struct debai_wl_slot slots[70];
    struct debai_wl_stats st;
    memset(&st, 0, sizeof(st));
    ioctl(fd, DEBAI_WL_IOC_STATS, &st);
    int n = 0;
    int r;
    for (int i = 0; i < 70; i++) {
        r = create_slot(fd, 4096, &slots[n]);
        if (r < 0) break;
        n++;
    }
    check("quota max slots", n == DEBAI_WL_MAX_SLOTS - (int)st.slots, n, DEBAI_WL_MAX_SLOTS - (int)st.slots);
    check("quota next fails", r == -ENOSPC, -r, ENOSPC);
    int freed = 0;
    for (int i = 0; i < n; i++) if (destroy_slot(fd, slots[i].id) == 0) freed++;
    check("quota destroy all", freed == n, freed, n);
}

static uint32_t rnd_state = 0x12345678;
static uint32_t rnd(void) {
    rnd_state ^= rnd_state << 13;
    rnd_state ^= rnd_state >> 17;
    rnd_state ^= rnd_state << 5;
    return rnd_state;
}

static void check_fuzz(int fd, uint32_t slot_id) {
    int bad = 0;
    for (int i = 0; i < 2000 && !bad; i++) {
        switch (rnd() % 4) {
        case 0: {
            struct debai_wl_send s;
            memset(&s, 0, sizeof(s));
            s.cmd = (rnd() % 5 == 0) ? rnd() : rnd() % 2;
            s.slot = (rnd() % 4 == 0) ? rnd() : slot_id;
            s.size = (rnd() % 4 == 0) ? rnd() : rnd() % 8192;
            s.seed = rnd();
            ioctl(fd, DEBAI_WL_IOC_SEND, &s);
            break;
        }
        case 1: {
            struct debai_wl_slot slot;
            memset(&slot, 0, sizeof(slot));
            slot.id = (rnd() % 128) + 200;
            ioctl(fd, DEBAI_WL_IOC_DESTROY, &slot);
            break;
        }
        case 2:
            mmap(NULL, (rnd() % 3 + 1) * 4096, (rnd() % 2) ? PROT_READ : PROT_READ | PROT_WRITE, MAP_SHARED, fd,
                 (off_t)(rnd() % 4) * DEBAI_WL_SLOT_STRIDE + (rnd() % 2 ? 0 : 1));
            break;
        default: {
            struct debai_wl_stats st;
            ioctl(fd, DEBAI_WL_IOC_STATS, &st);
            break;
        }
        }
    }
    struct debai_wl_send s;
    int r = send_cmd(fd, DEBAI_WL_CMD_READ, slot_id, 4096, 0, &s);
    check("fuzz survivors send", r >= 0, r, 0);
    struct debai_wl_stats st;
    if (ioctl(fd, DEBAI_WL_IOC_STATS, &st) == 0)
        printf("DEBAI_WL fuzz stats slots=%llu sends=%llu completions=%llu timeouts=%llu bytes=%llu\n",
               (unsigned long long)st.slots, (unsigned long long)st.sends,
               (unsigned long long)st.completions, (unsigned long long)st.timeouts,
               (unsigned long long)st.bytes);
}

static int open_retry(void) {
    for (int i = 0; i < 50; i++) {
        int fd = open(DEVICE, O_RDWR);
        if (fd >= 0) return fd;
        if (errno != EBUSY) return fd;
        usleep(10000);
    }
    errno = EBUSY;
    return -1;
}

static void check_revocation(void) {
    struct debai_wl_slot slot, again;
    struct debai_wl_stats st;
    struct debai_wl_send s;
    int fd = open_retry();
    check("revocation open", fd >= 0, fd, 0);
    if (fd < 0) return;
    int r = create_slot(fd, 4096, &slot);
    check("revocation create", r == 0, r, 0);
    close(fd);
    fd = open_retry();
    check("revocation reopen", fd >= 0, fd, 0);
    if (fd < 0) return;
    memset(&st, 0, sizeof(st));
    ioctl(fd, DEBAI_WL_IOC_STATS, &st);
    check("revocation slots freed", st.slots == 0, (long)st.slots, 0);
    r = send_cmd(fd, DEBAI_WL_CMD_READ, slot.id, 4096, 0, &s);
    check("revocation old slot gone", r == -ENOENT, -r, ENOENT);
    r = create_slot(fd, 4096, &again);
    check("revocation id reused", r == 0 && again.id == slot.id, again.id, slot.id);
    destroy_slot(fd, again.id);
    close(fd);

    fd = open_retry();
    if (fd < 0) {
        check("revocation mapped open", fd, fd, 0);
        return;
    }
    create_slot(fd, 4096, &slot);
    uint8_t *p = map_slot(fd, slot.id, slot.size);
    if (p != MAP_FAILED) memset(p, 0xC3, slot.size);
    close(fd);
    int busy = open(DEVICE, O_RDWR);
    check("revocation mapped close busy", busy == -1 && errno == EBUSY, busy == -1 ? errno : busy, EBUSY);
    int intact = p != MAP_FAILED && p[0] == 0xC3;
    check("revocation mapped pages valid", intact, intact, 1);
    if (p != MAP_FAILED) munmap(p, slot.size);
    fd = open_retry();
    check("revocation after munmap", fd >= 0, fd, 0);
    memset(&st, 0, sizeof(st));
    if (fd >= 0) ioctl(fd, DEBAI_WL_IOC_STATS, &st);
    check("revocation slots freed late", st.slots == 0, (long)st.slots, 0);
    if (fd >= 0) close(fd);
}

int main(int argc, char **argv) {
    uint32_t slot_size = argc > 1 ? (uint32_t)strtoul(argv[1], NULL, 0) : (8u << 20);
    int iterations = argc > 2 ? atoi(argv[2]) : 10000;
    int fd = open(DEVICE, O_RDWR);
    if (fd < 0) {
        printf("DEBAI_WL open failed: %s\n", strerror(errno));
        return 1;
    }
    struct debai_wl_slot slot;
    int r = create_slot(fd, slot_size, &slot);
    if (r < 0) {
        printf("DEBAI_WL create failed: %d\n", r);
        return 1;
    }
    printf("DEBAI_WL created id=%u size=%u page=%ld\n", slot.id, slot.size, sysconf(_SC_PAGESIZE));
    uint8_t *map = map_slot(fd, slot.id, slot.size);
    if (map == MAP_FAILED) {
        printf("DEBAI_WL mmap failed: %s\n", strerror(errno));
        return 1;
    }
    for (uint32_t i = 0; i < slot.size; i++) map[i] = (uint8_t)(i * 7 + 3);
    uint64_t local = fnv(map, slot.size);
    struct debai_wl_send s;
    r = send_cmd(fd, DEBAI_WL_CMD_READ, slot.id, slot.size, 0, &s);
    printf("DEBAI_WL read_guest_to_host r=%d local=%016llx remote=%016llx bytes=%llu %s\n",
           r, (unsigned long long)local, (unsigned long long)s.hash, (unsigned long long)s.bytes,
           r == 0 && s.hash == local ? "MATCH" : "MISMATCH");
    uint64_t seed = 0x12345678ULL;
    r = send_cmd(fd, DEBAI_WL_CMD_WRITE, slot.id, slot.size, seed, &s);
    int bad = -1;
    for (uint32_t i = 0; i < slot.size; i++) {
        if (map[i] != pattern(seed, i)) {
            bad = (int)i;
            break;
        }
    }
    uint64_t got = fnv(map, slot.size);
    printf("DEBAI_WL write_host_to_guest r=%d remote=%016llx local=%016llx bytes=%llu content=%s hash=%s\n",
           r, (unsigned long long)s.hash, (unsigned long long)got, (unsigned long long)s.bytes,
           bad < 0 ? "OK" : "MISMATCH", got == s.hash ? "MATCH" : "MISMATCH");
    if (bad >= 0) printf("DEBAI_WL first_bad=%d\n", bad);
    latency(fd, slot.id, iterations);
    throughput(fd, slot.id, slot.size, 4096, 5);
    throughput(fd, slot.id, slot.size, 65536, 5);
    throughput(fd, slot.id, slot.size, 1u << 20, 5);
    throughput(fd, slot.id, slot.size, 4u << 20, 5);
    struct debai_wl_stats st;
    if (ioctl(fd, DEBAI_WL_IOC_STATS, &st) == 0) {
        printf("DEBAI_WL stats slots=%llu sends=%llu completions=%llu timeouts=%llu bytes=%llu\n",
               (unsigned long long)st.slots, (unsigned long long)st.sends,
               (unsigned long long)st.completions, (unsigned long long)st.timeouts,
               (unsigned long long)st.bytes);
    }
    check_invalid(fd, slot.id, slot.size);
    check_concurrent(fd);
    check_lifecycle(fd, 1000);
    check_quota(fd);
    check_fuzz(fd, slot.id);
    if (destroy_slot(fd, slot.id) < 0) printf("DEBAI_WL destroy failed: %s\n", strerror(errno));
    munmap(map, slot.size);
    close(fd);
    check_revocation();
    printf("DEBAI_WL failures=%d\n", failures);
    printf("DEBAI_WL done\n");
    return failures ? 1 : 0;
}
