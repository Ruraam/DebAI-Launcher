#include <stdio.h>
#include <stdint.h>
#include <stdbool.h>
#include <string.h>
#include <errno.h>

/* Mirrors the driver's bounded release queue (capacity 128), held-event
 * backpressure buffer, virtqueue used backlog, and poll readiness. */
#define MAX_SLOTS 64
#define CAP (MAX_SLOTS * 2)
#define EVENT_BUFS 8
#define EPOLLIN 0x001
#define EPOLLRDNORM 0x040
#define EPOLLHUP 0x010

struct rel { uint32_t slot; uint64_t frame_seq; };
struct ring_entry { struct rel r; bool used; };

static struct ring_entry releases[CAP];
static unsigned release_head, release_tail, release_count;

/* One notification buffer held out of the vq when the ring is full. */
static bool held_valid;
static struct rel held;

/* Virtqueue used backlog (not consumed while held) and backend pending. */
static struct rel vq_used[EVENT_BUFS];
static int vq_used_n;
static struct rel incoming[512];
static int incoming_n, incoming_head;
static int vq_available = EVENT_BUFS;

static bool removed, failed;

static bool queue_has(struct rel r) {
    for (unsigned i = 0; i < release_count; i++) {
        unsigned idx = (release_head + i) % CAP;
        if (releases[idx].used && releases[idx].r.slot == r.slot &&
            releases[idx].r.frame_seq == r.frame_seq)
            return true;
    }
    return false;
}

static bool queue_push(struct rel r) {
    if (queue_has(r))
        return true; /* duplicate deduped */
    if (release_count >= CAP)
        return false;
    unsigned tail = release_tail;
    releases[tail].r = r;
    releases[tail].used = true;
    release_tail = (tail + 1) % CAP;
    release_count++;
    return true;
}

static unsigned poll_mask(void) {
    unsigned mask = 0;
    if (release_count > 0 || held_valid)
        mask |= EPOLLIN | EPOLLRDNORM;
    if (removed || failed)
        mask |= EPOLLHUP;
    return mask;
}

/* Driver debwl_event_consume(): if held exists retry only while room; else
 * consume one used buffer; if full, hold it and stop without overwrite. */
static void event_consume(void) {
    for (;;) {
        struct rel r;
        if (held_valid) {
            if (release_count >= CAP)
                break;
            r = held;
            held_valid = false;
            vq_available++; /* buffer reposted */
            if (!queue_push(r)) {
                fprintf(stderr, "FAIL: held notification lost (should be space)\n");
            }
            continue;
        }
        if (vq_used_n == 0)
            break;
        r = vq_used[0];
        memmove(&vq_used[0], &vq_used[1], (size_t)(vq_used_n - 1) * sizeof(vq_used[0]));
        vq_used_n--;
        if (queue_has(r)) {
            vq_available++; /* duplicate: repost */
        } else if (release_count < CAP) {
            queue_push(r);
            vq_available++;
        } else {
            /* queue full: never overwrite; hold this buffer and stop. */
            held = r;
            held_valid = true;
            break;
        }
    }
}

static void backend_pump(void) {
    while (incoming_head < incoming_n && vq_available > 0) {
        /* backend writes into an available posted event buffer (used). */
        vq_used[vq_used_n++] = incoming[incoming_head++];
        vq_available--;
    }
    if (vq_used_n > 0) {
        /* driver callback runs; may consume until full and leave rest used */
        event_consume();
        /* after callback, backend may recycle newly available buffers */
        while (incoming_head < incoming_n && vq_available > 0) {
            vq_used[vq_used_n++] = incoming[incoming_head++];
            vq_available--;
        }
    }
}

static int dequeue(struct rel *out) {
    if (release_count == 0)
        return -1;
    unsigned head = release_head;
    *out = releases[head].r;
    releases[head].used = false;
    release_head = (head + 1) % CAP;
    release_count--;
    /* DEQUEUE_RELEASE resumes event processing after freeing an entry. */
    event_consume();
    backend_pump();
    return 0;
}


/* Mirrors the driver's DEBAI_WL_IOC_ACK_RELEASE status mapping. */
#define DEBWL_STATUS_OK 0u
#define DEBWL_STATUS_SLOT 4u
#define DEBWL_STATUS_RELEASE_TERMINAL 9u
static int map_ack_status(uint32_t status) {
    switch (status) {
    case DEBWL_STATUS_OK: return 0;
    case DEBWL_STATUS_RELEASE_TERMINAL: return -EALREADY;
    case DEBWL_STATUS_SLOT: return -ESTALE;
    default: return -EPROTO;
    }
}

static int failures = 0;
#define ASSERT(name, cond) do { if (!(cond)) { fprintf(stderr, "FAIL: %s\n", name); failures++; } else { fprintf(stderr, "OK: %s\n", name); } } while(0)

int main(void) {
    memset(releases, 0, sizeof(releases));
    memset(incoming, 0, sizeof(incoming));
    release_head = release_tail = release_count = 0;
    held_valid = false;
    vq_used_n = 0;
    incoming_n = incoming_head = 0;
    vq_available = EVENT_BUFS;
    removed = failed = false;

    ASSERT("B4 poll not readable when empty", poll_mask() == 0);

    /* Basic notification / drain cycle. */
    incoming[incoming_n++] = (struct rel){ .slot = 7, .frame_seq = 42 };
    backend_pump();
    ASSERT("B4 poll readable after notification", (poll_mask() & (EPOLLIN|EPOLLRDNORM)) == (EPOLLIN|EPOLLRDNORM));
    struct rel out = {0};
    ASSERT("B4 dequeue succeeds", dequeue(&out) == 0 && out.slot == 7 && out.frame_seq == 42);
    ASSERT("B4 poll not readable after drain", poll_mask() == 0);

    /* Fill to capacity (128), then deliver > capacity distinct notifications
     * including many generations for the same slots. */
    incoming_n = incoming_head = 0;
    int total = 260;
    for (int i = 0; i < total; i++) {
        incoming[incoming_n].slot = (uint32_t)(i % MAX_SLOTS);
        incoming[incoming_n].frame_seq = (uint64_t)(1000 + i);
        incoming_n++;
    }
    /* Let backend deliver until backpressured. */
    backend_pump();
    for (int k = 0; k < 20; k++) { backend_pump(); }
    ASSERT("B4 ring reaches bounded capacity", release_count == CAP);
    ASSERT("B4 overflow held out of vq without overwrite", held_valid == true);
    ASSERT("B4 remaining notifications backpressured in backend queue", incoming_head < incoming_n);
    ASSERT("B4 poll stays readable while saturated", (poll_mask() & EPOLLIN) != 0);

    bool seen[512]; memset(seen, 0, sizeof(seen));
    int drained = 0, duplicates = 0, unexpected = 0;
    for (int guard = 0; guard < 2000; guard++) {
        int rc = dequeue(&out);
        if (rc != 0) {
            if (incoming_head < incoming_n) { backend_pump(); continue; }
            break;
        }
        int idx = (int)(out.frame_seq - 1000);
        if (idx < 0 || idx >= total) { unexpected++; continue; }
        if (seen[idx]) duplicates++;
        seen[idx] = true;
        drained++;
        backend_pump();
    }
    ASSERT("B4 drained all notifications beyond capacity (260)", drained == total);
    ASSERT("B4 no duplicate delivery", duplicates == 0);
    ASSERT("B4 no unexpected notification", unexpected == 0);
    bool all = true;
    for (int i = 0; i < total; i++) if (!seen[i]) all = false;
    ASSERT("B4 no notification lost across capacity boundary", all);
    ASSERT("B4 ring empty after drain", release_count == 0 && !held_valid);
    ASSERT("B4 vq backlog fully consumed", vq_used_n == 0 && incoming_head == incoming_n);
    ASSERT("B4 all event buffers reposted/available", vq_available == EVENT_BUFS);
    ASSERT("B4 poll not readable after full drain", poll_mask() == 0);

    /* Duplicate notification while queued is deduped and remains single. */
    incoming_n = incoming_head = 0;
    incoming[incoming_n++] = (struct rel){ .slot = 3, .frame_seq = 77 };
    incoming[incoming_n++] = (struct rel){ .slot = 3, .frame_seq = 77 };
    backend_pump();
    ASSERT("B4 duplicate notification queued once", release_count == 1);
    ASSERT("B4 duplicate dequeued once", dequeue(&out) == 0 && out.slot == 3 && out.frame_seq == 77);
    ASSERT("B4 duplicate leaves queue empty", dequeue(&out) != 0 && poll_mask() == 0);

    /* B5 driver mapping: explicit terminal distinct from STATUS_SLOT and
     * from arbitrary nonzero backend statuses (no blanket -ESTALE). */
    ASSERT("B5 map OK -> 0", map_ack_status(DEBWL_STATUS_OK) == 0);
    ASSERT("B5 map RELEASE_TERMINAL -> -EALREADY", map_ack_status(DEBWL_STATUS_RELEASE_TERMINAL) == -EALREADY);
    ASSERT("B5 map STATUS_SLOT -> -ESTALE", map_ack_status(DEBWL_STATUS_SLOT) == -ESTALE);
    ASSERT("B5 map RELEASE_TERMINAL distinct from STATUS_SLOT", map_ack_status(9) != map_ack_status(4));
    for (uint32_t st = 1; st <= 12; st++) {
        if (st == DEBWL_STATUS_SLOT || st == DEBWL_STATUS_RELEASE_TERMINAL) continue;
        ASSERT("B5 map other nonzero status -> -EPROTO (not -ESTALE)",
               map_ack_status(st) == -EPROTO && map_ack_status(st) != -ESTALE);
    }

    if (failures) { fprintf(stderr, "%d failure(s)\n", failures); return 1; }
    printf("ALL OK\n");
    return 0;
}
