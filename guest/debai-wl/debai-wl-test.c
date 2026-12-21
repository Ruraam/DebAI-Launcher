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
    return 0;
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

static void throughput(int fd, uint32_t slot, uint32_t size, int runs) {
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

int main(int argc, char **argv) {
    uint32_t slot_size = argc > 1 ? (uint32_t)strtoul(argv[1], NULL, 0) : (8u << 20);
    int iterations = argc > 2 ? atoi(argv[2]) : 10000;
    int fd = open("/dev/debai-wl", O_RDWR);
    if (fd < 0) {
        printf("DEBAI_WL open failed: %s\n", strerror(errno));
        return 1;
    }
    struct debai_wl_slot slot;
    memset(&slot, 0, sizeof(slot));
    slot.size = slot_size;
    if (ioctl(fd, DEBAI_WL_IOC_CREATE, &slot) < 0) {
        printf("DEBAI_WL create failed: %s\n", strerror(errno));
        return 1;
    }
    printf("DEBAI_WL created id=%u size=%u\n", slot.id, slot.size);
    uint8_t *map = mmap(NULL, slot.size, PROT_READ | PROT_WRITE, MAP_SHARED, fd, (off_t)slot.id * DEBAI_WL_SLOT_STRIDE);
    if (map == MAP_FAILED) {
        printf("DEBAI_WL mmap failed: %s\n", strerror(errno));
        return 1;
    }
    for (uint32_t i = 0; i < slot.size; i++) map[i] = (uint8_t)(i * 7 + 3);
    uint64_t local = fnv(map, slot.size);
    struct debai_wl_send s;
    int r = send_cmd(fd, DEBAI_WL_CMD_READ, slot.id, slot.size, 0, &s);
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
    throughput(fd, slot.id, 4096, 5);
    throughput(fd, slot.id, 65536, 5);
    throughput(fd, slot.id, 1u << 20, 5);
    throughput(fd, slot.id, 4u << 20, 5);
    struct debai_wl_stats st;
    if (ioctl(fd, DEBAI_WL_IOC_STATS, &st) == 0) {
        printf("DEBAI_WL stats slots=%llu sends=%llu completions=%llu timeouts=%llu bytes=%llu\n",
               (unsigned long long)st.slots, (unsigned long long)st.sends,
               (unsigned long long)st.completions, (unsigned long long)st.timeouts,
               (unsigned long long)st.bytes);
    }
    if (ioctl(fd, DEBAI_WL_IOC_DESTROY, &slot) < 0) printf("DEBAI_WL destroy failed: %s\n", strerror(errno));
    munmap(map, slot.size);
    close(fd);
    printf("DEBAI_WL done\n");
    return 0;
}
