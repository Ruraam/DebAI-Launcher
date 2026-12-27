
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
static int mock_transport_dead;
static int mock_transport_dead_after_polls;
static int mock_stats_polls;
static int mock_close_count;
static int mock_mmap_count;
static int mock_ack_count;
static struct debai_wl_release mock_acked[128];
static int mock_acked_count;
static int mock_ack_results[16];
static int mock_ack_result_count;
static int mock_ack_result_idx;

static int mock_munmap(void *addr, size_t len) { (void)addr; (void)len; mock_munmap_count++; return 0; }
static void *mock_mmap(void *addr, size_t length, int prot, int flags, int fd, off_t offset) {
    (void)addr; (void)prot; (void)flags; (void)fd; (void)offset;
    mock_mmap_count++;
    return malloc(length); /* usable mapping for test */
}
static int mock_close(int fd) { (void)fd; mock_close_count++; return 0; }
static int mock_usleep(unsigned int usec) { (void)usec; return 0; }

static int mock_ioctl(int fd, unsigned long req, ...) {
    va_list ap;
    va_start(ap, req);
    void *arg = va_arg(ap, void *);
    va_end(ap);
    (void)fd;
    if (req == DEBAI_WL_IOC_DEQUEUE_RELEASE) {
        if (mock_transport_dead) { errno = ENODEV; return -1; }
        if (mock_release_idx >= mock_dequeue_count) { errno = EAGAIN; return -1; }
        *(struct debai_wl_release *)arg = mock_releases[mock_release_idx++];
        return 0;
    }
    if (req == DEBAI_WL_IOC_ACK_RELEASE) {
        if (mock_transport_dead) { errno = ENODEV; return -1; }
        if (mock_ack_result_idx < mock_ack_result_count) {
            int res = mock_ack_results[mock_ack_result_idx++];
            if (res != 0) { errno = res; return -1; }
        } else if (mock_ack_fail_count > 0) {
            mock_ack_fail_count--; errno = mock_ack_fail_errno; return -1;
        }
        if (arg && mock_acked_count < 128) mock_acked[mock_acked_count++] = *(struct debai_wl_release *)arg;
        mock_ack_count++;
        return 0;
    }
    if (req == DEBAI_WL_IOC_DESTROY) { mock_destroy_count++; return 0; }
    if (req == DEBAI_WL_IOC_CREATE) {
        struct debai_wl_slot *sl = (struct debai_wl_slot *)arg;
        static uint32_t next_id = 500;
        sl->id = next_id++;
        sl->size = sl->size ? sl->size : 4096;
        return 0;
    }
    if (req == DEBAI_WL_IOC_GET_CAPS) { return -1; }
    if (req == DEBAI_WL_IOC_STATS) {
        mock_stats_polls++;
        if (mock_transport_dead || (mock_transport_dead_after_polls > 0 && mock_stats_polls >= mock_transport_dead_after_polls)) {
            mock_transport_dead = 1;
            errno = ENODEV; return -1;
        }
        memset(arg, 0, sizeof(struct debai_wl_stats));
        return 0;
    }
    errno = EINVAL;
    return -1;
}

#define ioctl mock_ioctl
#define munmap mock_munmap
#define mmap mock_mmap
#define close mock_close
#define usleep mock_usleep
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
    mock_transport_dead = 0;
    mock_transport_dead_after_polls = 0;
    mock_stats_polls = 0;
    mock_close_count = 0;
    mock_mmap_count = 0;
    mock_ack_count = 0;
    mock_acked_count = 0;
    memset(mock_acked, 0, sizeof(mock_acked));
    mock_ack_result_count = 0;
    mock_ack_result_idx = 0;
    memset(mock_ack_results, 0, sizeof(mock_ack_results));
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


static void test_b2_resize_interrupted_then_resumes(void) {
    reset_tx();
    /* Fill retired queue to capacity with busy slots */
    for (int i = 0; i < TX_RETIRED; i++) {
        tx.retired[i].desc.id = (uint32_t)(100 + i);
        tx.retired[i].desc.size = 4096;
        tx.retired[i].map = (uint8_t*)0x1000;
        tx.retired[i].map_size = 4096;
        tx.retired[i].busy = 1;
        tx.retired[i].frame_seq = (uint64_t)(2000 + i);
    }
    tx.nretired = TX_RETIRED;

    /* Configure active slots: 2 busy, 1 free */
    for (int i = 0; i < TX_SLOTS; i++) {
        tx.slots[i].live = 1;
        tx.slots[i].busy = (i < 2) ? 1 : 0;
        tx.slots[i].desc.id = (uint32_t)i;
        tx.slots[i].desc.size = 4096;
        tx.slots[i].frame_seq = (i < 2) ? (uint64_t)(3000 + i) : 0;
        tx.slots[i].map = (uint8_t*)0x1000;
        tx.slots[i].map_size = 4096;
    }
    tx.w = 10; tx.h = 10; tx.stride = 40;

    /* Resize to larger geometry forces retire; retired queue is saturated => must fail, no destroy */
    int rc = tx_configure(100, 100, 400);
    ASSERT("B2: resize blocked when retired queue saturated", rc == -1);
    ASSERT("B2: no destroy during blocked resize", mock_destroy_count == 0);
    ASSERT("B2: first busy slot still live/busy", tx.slots[0].live == 1 && tx.slots[0].busy == 1);
    ASSERT("B2: second busy slot still live/busy", tx.slots[1].live == 1 && tx.slots[1].busy == 1);
    ASSERT("B2: retired queue still full (no partial destructive mutation)", tx.nretired == TX_RETIRED);

    /* Free some retired slots by acking their releases */
    mock_dequeue_count = 2;
    mock_release_idx = 0;
    mock_releases[0].slot = 100;
    mock_releases[0].frame_seq = 2000;
    mock_releases[1].slot = 101;
    mock_releases[1].frame_seq = 2001;
    mock_ack_fail_count = 0;
    tx_drain_releases();
    ASSERT("B2: two retired slots freed after ack", tx.nretired == TX_RETIRED - 2);
    int destroys_after_drain = mock_destroy_count;
    ASSERT("B2: only drained retired slots destroyed", destroys_after_drain == 2);

    /* Real tx_configure() call resumes after liberation (no manual tx_retire) */
    rc = tx_configure(100, 100, 400);
    ASSERT("B2: real tx_configure() succeeds after liberation", rc == 0);
    ASSERT("B2: geometry updated after resumed configure", tx.w == 100 && tx.h == 100 && tx.stride == 400);
    ASSERT("B2: new active slots opened", tx.slots[0].live == 1 && tx.slots[1].live == 1 && tx.slots[2].live == 1);
    ASSERT("B2: busy slots were not destroyed in-flight (retired count grew by 2 busy)", tx.nretired == TX_RETIRED);
    /* destroys: 2 from drain + 1 for non-busy active slot freed during successful configure */
    ASSERT("B2: only non-busy active slot destroyed during resumed configure", mock_destroy_count == destroys_after_drain + 1);
}

static void test_b1_shutdown_retries_until_ack_resolved(void) {
    reset_tx();
    tx.fd = 99;
    /* pending ack, transport alive, ACK fails transiently then succeeds */
    tx.slots[0].live = 1; tx.slots[0].busy = 1; tx.slots[0].desc.id = 7;
    tx.slots[0].desc.size = 4096; tx.slots[0].frame_seq = 42;
    tx.slots[0].map = (uint8_t*)0x1000; tx.slots[0].map_size = 4096;
    tx_npending_ack = 1;
    tx_pending_ack[0].slot = 7;
    tx_pending_ack[0].frame_seq = 42;
    mock_ack_fail_count = 5; /* fails 5 times then succeeds */
    mock_ack_fail_errno = EIO;
    mock_transport_dead = 0;
    tx_close(); /* full shutdown path (main calls this) */
    ASSERT("B1 shutdown: pending ack resolved before exit", tx_npending_ack == 0);
    ASSERT("B1 shutdown: slot released after ack resolved", tx.slots[0].busy == 0);
    ASSERT("B1 shutdown: fd closed after full resolution", tx.fd == -1);
    ASSERT("B1 shutdown: close() called", mock_close_count == 1);
}

static void test_b1_shutdown_abandons_only_when_dead(void) {
    reset_tx();
    tx_npending_ack = 1;
    tx_pending_ack[0].slot = 7;
    tx_pending_ack[0].frame_seq = 42;
    mock_transport_dead = 1;
    mock_ack_fail_count = 1000;
    mock_ack_fail_errno = ENODEV;
    tx_close(); /* full shutdown path */
    ASSERT("B1 shutdown: pending ack cleared only on dead transport", tx_npending_ack == 0);
    ASSERT("B1 shutdown: fd closed after dead-transport abandon", tx.fd == -1);
    ASSERT("B1 shutdown: close() called once", mock_close_count == 1);
}

static void test_b1_shutdown_blocks_while_alive_then_dead(void) {
    reset_tx();
    /* alive but failing for a few passes, then transport becomes dead */
    tx_npending_ack = 1;
    tx_pending_ack[0].slot = 9;
    tx_pending_ack[0].frame_seq = 77;
    mock_ack_fail_count = 1000;
    mock_ack_fail_errno = EIO;
    mock_transport_dead = 0;
    mock_transport_dead_after_polls = 3; /* becomes dead on 3rd STATS poll */
    tx_close();
    ASSERT("B1 shutdown: exits on proven-dead transport after alive retries", tx_npending_ack == 0);
    ASSERT("B1 shutdown: polled STATS (real loop ran)", mock_stats_polls >= 3);
    ASSERT("B1 shutdown: close() called after dead", mock_close_count == 1);
}

static void test_b5_unknown_and_stale_release_terminal_ack_no_slot_free(void) {
    reset_tx();
    /* one live busy slot */
    tx.slots[0].live = 1; tx.slots[0].busy = 1; tx.slots[0].desc.id = 7;
    tx.slots[0].desc.size = 4096; tx.slots[0].frame_seq = 42;
    tx.slots[0].map = (uint8_t*)0x1000; tx.slots[0].map_size = 4096;

    /* dequeue: unknown slot, then stale generation of same slot, then valid release.
     * Backend answers unknown/stale with STATUS_RELEASE_TERMINAL -> -EALREADY. */
    mock_dequeue_count = 3;
    mock_releases[0].slot = 99; mock_releases[0].frame_seq = 1;
    mock_releases[1].slot = 7;  mock_releases[1].frame_seq = 41;
    mock_releases[2].slot = 7;  mock_releases[2].frame_seq = 42;
    mock_ack_result_count = 3;
    mock_ack_results[0] = EALREADY;
    mock_ack_results[1] = EALREADY;
    mock_ack_results[2] = 0;
    mock_ack_result_idx = 0;

    tx_drain_releases();

    ASSERT("B5: unknown/stale/valid ACK all attempted", mock_ack_result_idx == 3);
    ASSERT("B5: unknown and stale terminal rejections not retried", tx_npending_ack == 0);
    ASSERT("B5: only valid release ACK succeeded", mock_ack_count == 1 && mock_acked_count == 1);
    ASSERT("B5: live slot freed only by matching valid release", tx.slots[0].busy == 0);
    ASSERT("B5: live slot frame_seq cleared by valid release only", tx.slots[0].frame_seq == 0);
}

static void test_b5_unknown_release_transient_ack_failure_queued(void) {
    reset_tx();
    /* no known slots */
    mock_dequeue_count = 1;
    mock_releases[0].slot = 55; mock_releases[0].frame_seq = 9;
    mock_ack_fail_count = 1; /* transient failure once */
    mock_ack_fail_errno = EIO;

    tx_drain_releases();
    ASSERT("B5: unknown release transient ACK failure queued for retry", tx_npending_ack == 1);
    ASSERT("B5: queued entry is the unknown release", tx_pending_ack[0].slot == 55 && tx_pending_ack[0].frame_seq == 9);

    /* retry succeeds */
    mock_ack_fail_count = 0;
    tx_flush_pending_acks();
    ASSERT("B5: queued unknown release ACK retried to terminal completion", tx_npending_ack == 0);
    ASSERT("B5: ACK eventually sent", mock_ack_count == 1);
}

static void test_b5_terminal_reject_does_not_free_newer_generation(void) {
    reset_tx();
    tx.slots[0].live = 1; tx.slots[0].busy = 1; tx.slots[0].desc.id = 7;
    tx.slots[0].desc.size = 4096; tx.slots[0].frame_seq = 43;
    tx.slots[0].map = (uint8_t*)0x1000; tx.slots[0].map_size = 4096;

    mock_dequeue_count = 1;
    mock_releases[0].slot = 7; mock_releases[0].frame_seq = 42;
    mock_ack_result_count = 1;
    mock_ack_results[0] = EALREADY; /* backend STATUS_RELEASE_TERMINAL */
    mock_ack_result_idx = 0;
    tx_drain_releases();

    ASSERT("B5 terminal: obsolete generation ACK attempted", mock_ack_result_idx == 1);
    ASSERT("B5 terminal: obsolete release not queued", tx_npending_ack == 0);
    ASSERT("B5 terminal: newer generation remains busy", tx.slots[0].busy == 1);
    ASSERT("B5 terminal: newer generation frame_seq untouched", tx.slots[0].frame_seq == 43);
    ASSERT("B5 terminal: no local slot released", mock_ack_count == 0);
}

static void test_b5_ealready_resolves_obsolete_or_already_treated_ack(void) {
    /* Obsolete pending ACK for a slot whose active generation is newer. */
    reset_tx();
    tx.slots[0].live = 1; tx.slots[0].busy = 1; tx.slots[0].desc.id = 7;
    tx.slots[0].desc.size = 4096; tx.slots[0].frame_seq = 43;
    tx.slots[0].map = (uint8_t*)0x1000; tx.slots[0].map_size = 4096;
    tx_npending_ack = 1;
    tx_pending_ack[0].slot = 7;
    tx_pending_ack[0].frame_seq = 42;
    mock_ack_result_count = 1;
    mock_ack_results[0] = EALREADY; /* STATUS_RELEASE_TERMINAL */
    mock_ack_result_idx = 0;
    tx_flush_pending_acks();
    ASSERT("B5 EALREADY: obsolete pending ACK resolved", tx_npending_ack == 0);
    ASSERT("B5 EALREADY: obsolete pending ACK attempted once", mock_ack_result_idx == 1);
    ASSERT("B5 EALREADY: newer generation still busy", tx.slots[0].busy == 1 && tx.slots[0].frame_seq == 43);
    ASSERT("B5 EALREADY: no local slot freed for obsolete release", mock_ack_count == 0);

    /* Already-treated pending ACK whose retired slot matches exactly. */
    reset_tx();
    tx.nretired = 1;
    tx.retired[0].desc.id = 8;
    tx.retired[0].desc.size = 4096;
    tx.retired[0].map = (uint8_t*)0x1000;
    tx.retired[0].map_size = 4096;
    tx.retired[0].busy = 1;
    tx.retired[0].frame_seq = 2000;
    tx_npending_ack = 1;
    tx_pending_ack[0].slot = 8;
    tx_pending_ack[0].frame_seq = 2000;
    mock_ack_result_count = 1;
    mock_ack_results[0] = EALREADY;
    mock_ack_result_idx = 0;
    tx_flush_pending_acks();
    ASSERT("B5 EALREADY: already-treated pending ACK resolved", tx_npending_ack == 0);
    ASSERT("B5 EALREADY: retired exact match cleaned up", tx.nretired == 0 && mock_destroy_count == 1);

    /* EALREADY on a still-known exact release resolves terminal and cleans exact local slot. */
    reset_tx();
    tx.slots[0].live = 1; tx.slots[0].busy = 1; tx.slots[0].desc.id = 9;
    tx.slots[0].desc.size = 4096; tx.slots[0].frame_seq = 77;
    tx.slots[0].map = (uint8_t*)0x1000; tx.slots[0].map_size = 4096;
    mock_dequeue_count = 1;
    mock_releases[0].slot = 9;
    mock_releases[0].frame_seq = 77;
    mock_ack_result_count = 1;
    mock_ack_results[0] = EALREADY;
    mock_ack_result_idx = 0;
    tx_drain_releases();
    ASSERT("B5 EALREADY: exact known release terminal not queued", tx_npending_ack == 0);
    ASSERT("B5 EALREADY: exact known release cleaned", tx.slots[0].busy == 0 && tx.slots[0].frame_seq == 0);
}

static void test_b5_unresolved_errors_keep_slot_and_pending_ack(void) {
    const int errors[] = { ESTALE, EPROTO, EINVAL, ENOENT, EIO };
    const char *names[] = { "ESTALE", "EPROTO", "EINVAL", "ENOENT", "EIO" };
    for (unsigned k = 0; k < sizeof(errors) / sizeof(errors[0]); k++) {
        char label[160];

        /* Known busy slot: failed ACK must not free slot, must conserve ACK. */
        reset_tx();
        tx.slots[0].live = 1; tx.slots[0].busy = 1; tx.slots[0].desc.id = 7;
        tx.slots[0].desc.size = 4096; tx.slots[0].frame_seq = 42;
        tx.slots[0].map = (uint8_t*)0x1000; tx.slots[0].map_size = 4096;
        mock_dequeue_count = 1;
        mock_releases[0].slot = 7;
        mock_releases[0].frame_seq = 42;
        mock_ack_result_count = 1;
        mock_ack_results[0] = errors[k];
        mock_ack_result_idx = 0;
        tx_drain_releases();
        snprintf(label, sizeof(label), "B5 %s drain: occupied slot not freed", names[k]);
        ASSERT(label, tx.slots[0].busy == 1 && tx.slots[0].frame_seq == 42);
        snprintf(label, sizeof(label), "B5 %s drain: ACK conserved pending", names[k]);
        ASSERT(label, tx_npending_ack == 1 && tx_pending_ack[0].slot == 7 && tx_pending_ack[0].frame_seq == 42);
        snprintf(label, sizeof(label), "B5 %s drain: no success counted", names[k]);
        ASSERT(label, mock_ack_count == 0);

        /* Pending flush: same errors must not resolve pending nor free slot. */
        reset_tx();
        tx.slots[0].live = 1; tx.slots[0].busy = 1; tx.slots[0].desc.id = 7;
        tx.slots[0].desc.size = 4096; tx.slots[0].frame_seq = 42;
        tx.slots[0].map = (uint8_t*)0x1000; tx.slots[0].map_size = 4096;
        tx_npending_ack = 1;
        tx_pending_ack[0].slot = 7;
        tx_pending_ack[0].frame_seq = 42;
        mock_ack_result_count = 1;
        mock_ack_results[0] = errors[k];
        mock_ack_result_idx = 0;
        tx_flush_pending_acks();
        snprintf(label, sizeof(label), "B5 %s flush: pending ACK not resolved", names[k]);
        ASSERT(label, tx_npending_ack == 1);
        snprintf(label, sizeof(label), "B5 %s flush: occupied slot not freed", names[k]);
        ASSERT(label, tx.slots[0].busy == 1 && tx.slots[0].frame_seq == 42);
        snprintf(label, sizeof(label), "B5 %s flush: no success counted", names[k]);
        ASSERT(label, mock_ack_count == 0);

        /* Unknown release: unresolved error is conserved, not resolved. */
        reset_tx();
        mock_dequeue_count = 1;
        mock_releases[0].slot = 55;
        mock_releases[0].frame_seq = 9;
        mock_ack_result_count = 1;
        mock_ack_results[0] = errors[k];
        mock_ack_result_idx = 0;
        tx_drain_releases();
        snprintf(label, sizeof(label), "B5 %s unknown: ACK conserved pending", names[k]);
        ASSERT(label, tx_npending_ack == 1 && tx_pending_ack[0].slot == 55 && tx_pending_ack[0].frame_seq == 9);
        snprintf(label, sizeof(label), "B5 %s unknown: no success counted", names[k]);
        ASSERT(label, mock_ack_count == 0);
    }
}

static void test_b5_pending_flush_terminal_resolves_without_retry(void) {
    reset_tx();
    tx_npending_ack = 1;
    tx_pending_ack[0].slot = 55;
    tx_pending_ack[0].frame_seq = 9;
    mock_ack_result_count = 1;
    mock_ack_results[0] = EALREADY;
    mock_ack_result_idx = 0;
    tx_flush_pending_acks();
    ASSERT("B5 flush: STATUS_RELEASE_TERMINAL/EALREADY resolves pending ACK", tx_npending_ack == 0);
    ASSERT("B5 flush: terminal outcome was attempted once", mock_ack_result_idx == 1);
}

int main(void) {
    test_b1_ack_retry_beyond_old_capacity();
    test_b2_retire_beyond_old_limit();
    test_b2_resize_interrupted_then_resumes();
    test_b1_shutdown_retries_until_ack_resolved();
    test_b1_shutdown_abandons_only_when_dead();
    test_b1_shutdown_blocks_while_alive_then_dead();
    test_b5_unknown_and_stale_release_terminal_ack_no_slot_free();
    test_b5_unknown_release_transient_ack_failure_queued();
    test_b5_terminal_reject_does_not_free_newer_generation();
    test_b5_ealready_resolves_obsolete_or_already_treated_ack();
    test_b5_unresolved_errors_keep_slot_and_pending_ack();
    test_b5_pending_flush_terminal_resolves_without_retry();
    if (failures) {
        fprintf(stderr, "%d failure(s)\n", failures);
        return 1;
    }
    printf("ALL OK\n");
    return 0;
}
