
#include <errno.h>
#include <stdarg.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/ioctl.h>
#include "debai_wl.h"

/* Mock ioctl */
static int mock_ack_fail_count;
static int mock_ack_fail_errno = EIO;
static int mock_dequeue_count;
static struct debai_wl_release mock_releases[64];
static int mock_destroy_count;
static int mock_release_idx;
static int mock_munmap_count;

static int mock_munmap(void *addr, size_t len) { (void)addr; (void)len; mock_munmap_count++; return 0; }

static int mock_ioctl(int fd, unsigned long req, ...) {
    va_list ap;
    va_start(ap, req);
    void *arg = va_arg(ap, void *);
    va_end(ap);
    (void)fd;
    if (req == DEBAI_WL_IOC_DEQUEUE_RELEASE) {
        if (mock_release_idx >= mock_dequeue_count) { errno = EAGAIN; return -1; }
        *(struct debai_wl_release *)arg = mock_releases[mock_release_idx++];
        return 0;
    }
    if (req == DEBAI_WL_IOC_ACK_RELEASE) {
        if (mock_ack_fail_count > 0) { mock_ack_fail_count--; errno = mock_ack_fail_errno; return -1; }
        return 0;
    }
    if (req == DEBAI_WL_IOC_DESTROY) { mock_destroy_count++; return 0; }
    if (req == DEBAI_WL_IOC_CREATE) { return -1; }
    if (req == DEBAI_WL_IOC_GET_CAPS) { return -1; }
    errno = EINVAL;
    return -1;
}

#define ioctl mock_ioctl
#define munmap mock_munmap
#define DEBAI_WL_AGENT_NO_MAIN
#include "agent.c"

static int failures;

#define ASSERT(msg, cond) do { if (!(cond)) { fprintf(stderr, "FAIL: %s\n", msg); failures++; } else { fprintf(stderr, "OK: %s\n", msg); } } while(0)

static void reset_tx(void) {
    memset(&tx, 0, sizeof(tx));
    tx.fd = 99;
    tx_npending_ack = 0;
    mock_release_idx = 0;
    mock_dequeue_count = 0;
    mock_ack_fail_count = 0;
    mock_ack_fail_errno = EIO;
    mock_destroy_count = 0;
    mock_munmap_count = 0;
}

static void test_b1_ack_retry_beyond_old_capacity(void) {
    reset_tx();
    /* 3 active busy slots */
    for (int i = 0; i < TX_SLOTS; i++) {
        tx.slots[i].live = 1;
        tx.slots[i].busy = 1;
        tx.slots[i].desc.id = (uint32_t)i;
        tx.slots[i].desc.size = 4096;
        tx.slots[i].frame_seq = (uint64_t)(100 + i);
        tx.slots[i].map = (uint8_t*)0x1000;
        tx.slots[i].map_size = 4096;
    }
    /* 3 releases dequeued, ACK fails => must be queued (not dropped) */
    mock_dequeue_count = 3;
    for (int i = 0; i < 3; i++) { mock_releases[i].slot = (uint32_t)i; mock_releases[i].frame_seq = (uint64_t)(100 + i); }
    mock_ack_fail_count = 3;
    mock_ack_fail_errno = EIO;
    tx_drain_releases();
    ASSERT("B1: 3 failed acks queued (no drop)", tx_npending_ack == 3);
    ASSERT("B1: slots still busy after ack failure", tx.slots[0].busy == 1 && tx.slots[1].busy == 1 && tx.slots[2].busy == 1);

    /* Add 7 more pending acks (total 10 > old capacity 7), simulating retired busy slots */
    for (int i = 3; i < 10; i++) {
        struct debai_wl_release r = { .slot = (uint32_t)i, .frame_seq = (uint64_t)(100 + i) };
        tx.retired[tx.nretired].desc.id = (uint32_t)i;
        tx.retired[tx.nretired].desc.size = 4096;
        tx.retired[tx.nretired].map = (uint8_t*)0x1000;
        tx.retired[tx.nretired].map_size = 4096;
        tx.retired[tx.nretired].busy = 1;
        tx.retired[tx.nretired].frame_seq = (uint64_t)(100 + i);
        tx.nretired++;
        tx_queue_pending_ack(&r);
    }
    ASSERT("B1: pending ack queue holds 10 entries (> old cap 7)", tx_npending_ack == 10);

    /* flush succeeds now */
    mock_ack_fail_count = 0;
    tx_flush_pending_acks();
    ASSERT("B1: all pending acks flushed", tx_npending_ack == 0);
    ASSERT("B1: active slots released", tx.slots[0].busy == 0 && tx.slots[1].busy == 0 && tx.slots[2].busy == 0);
    ASSERT("B1: retired slots destroyed after ack", tx.nretired == 0);
    ASSERT("B1: destroy called for retired slots", mock_destroy_count == 7);
}

static void test_b2_retire_beyond_old_limit(void) {
    reset_tx();
    int total = 0;
    for (int round = 0; round < 3; round++) {
        for (int i = 0; i < TX_SLOTS; i++) {
            tx.slots[i].live = 1;
            tx.slots[i].busy = 1;
            tx.slots[i].desc.id = (uint32_t)(round * TX_SLOTS + i);
            tx.slots[i].desc.size = 4096;
            tx.slots[i].frame_seq = (uint64_t)(1000 + round * TX_SLOTS + i);
            tx.slots[i].map = (uint8_t*)0x1000;
            tx.slots[i].map_size = 4096;
        }
        for (int i = 0; i < TX_SLOTS; i++) {
            int rc = tx_retire(&tx.slots[i]);
            ASSERT("B2: retire busy slot succeeds (no destruction)", rc == 0);
            total++;
        }
    }
    ASSERT("B2: retired count is 9 (> old limit 4)", tx.nretired == 9);
    ASSERT("B2: no destroy during retire of busy slots", mock_destroy_count == 0);

    /* ack all retired releases */
    mock_dequeue_count = 9;
    mock_release_idx = 0;
    for (int i = 0; i < 9; i++) {
        mock_releases[i].slot = (uint32_t)i;
        mock_releases[i].frame_seq = (uint64_t)(1000 + i);
    }
    mock_ack_fail_count = 0;
    tx_drain_releases();
    ASSERT("B2: no pending acks left", tx_npending_ack == 0);
    ASSERT("B2: retired queue emptied", tx.nretired == 0);
    ASSERT("B2: destroy called for all retired busy slots", mock_destroy_count == 9);
}

int main(void) {
    test_b1_ack_retry_beyond_old_capacity();
    test_b2_retire_beyond_old_limit();
    if (failures) {
        fprintf(stderr, "%d failure(s)\n", failures);
        return 1;
    }
    printf("ALL OK\n");
    return 0;
}
