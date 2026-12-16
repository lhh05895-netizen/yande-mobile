package app.yandemobile.client.core.util

import kotlinx.coroutines.CompletableDeferred

/**
 * A concurrency gate whose slots go to the **most recently queued** caller first.
 *
 * ## The problem with a plain semaphore
 *
 * [kotlinx.coroutines.sync.Semaphore] hands out slots first-come-first-served. In a scrolling
 * grid that is the wrong order. A grid keeps a screenful of margin, so the tiles of the
 * screen the user just left are still queued; when they flick to the next screen, the tiles
 * they are now looking at line up *behind* those. Measured: several seconds of nothing
 * happening after a flick, because the new screen's bytes did not start until the old
 * screen's had finished.
 *
 * Nothing was being wasted - both sets are queued - the work was just in the wrong order.
 *
 * ## What this does instead
 *
 * A slot that frees up goes to the **last** waiter in the queue rather than the first. The
 * queue always holds the tiles around wherever the user is now, so the newest arrival is the
 * one at the middle of the screen in the common case, and is never a tile already scrolled
 * past.
 *
 * ## Why "last" rather than a real priority value
 *
 * A priority would mean the grid telling this class how near the viewport centre each tile
 * is - a second channel of state to keep in sync, for an ordering that is already right in
 * practice: within one flick, later-requested tiles are nearer to where the user landed.
 * Reversing the queue is the whole fix and it needs nothing from its callers.
 *
 * ## Why `synchronized` and not a `Mutex`
 *
 * Everything guarded here is a few instructions of plain memory work - a counter, a deque,
 * a `complete` call. A suspending mutex would mean the release path (which runs in a
 * `finally`, where suspending is not allowed) could not take it at all. A plain monitor is
 * the right tool, and it never spans a suspension: [acquire] releases it before awaiting.
 *
 * ## Cancellation
 *
 * Each waiter holds a [CompletableDeferred] it suspends on. Cancelling the coroutine cancels
 * that deferred, and the entry is skipped when its turn comes - so a tile that scrolls away
 * is dropped from the queue without anyone having to deregister it.
 */
internal class PrefetchQueue(permits: Int) {

    private val permits = permits.coerceAtLeast(1)

    private val lock = Any()

    /** Slots currently handed out. Guarded by [lock]. */
    private var inFlight = 0

    /** Queued callers, oldest first. Slots are handed out from the **last** entry. */
    private val waiting = ArrayDeque<CompletableDeferred<Unit>>()

    /**
     * Runs [block] once a slot is free, taking the slot **ahead of** any earlier waiter.
     *
     * The slot is held for the duration of [block] and released when it returns or throws -
     * including when the coroutine is cancelled.
     */
    suspend fun <T> run(block: suspend () -> T): T {
        acquire()
        try {
            return block()
        } finally {
            release()
        }
    }

    private suspend fun acquire() {
        val gate: CompletableDeferred<Unit>? = synchronized(lock) {
            if (inFlight < permits) {
                inFlight++
                null
            } else {
                CompletableDeferred<Unit>().also { waiting.addLast(it) }
            }
        }
        // Awaited *outside* the monitor: this is the only suspension point, and holding a
        // lock across it would block every other caller's acquire and every release.
        gate?.await()
    }

    private fun release() {
        // Looped because a hand-off can still fail: if the woken waiter was cancelled in the
        // instant between being picked and `complete` succeeding, its `release` will never
        // run and the permit would be lost for ever. Re-trying the hand-off here hands that
        // permit to the next waiter instead.
        while (true) {
            val next = synchronized(lock) {
                // Newest first - see the class comment. A cancelled waiter is one whose
                // deferred is already completed; drop those and try the one behind it.
                var candidate = waiting.removeLastOrNull()
                while (candidate != null && candidate.isCompleted) {
                    candidate = waiting.removeLastOrNull()
                }
                // No live waiter: give the slot back to the pool rather than passing it on.
                if (candidate == null) inFlight--
                candidate
            } ?: return
            // Completed outside the monitor so the woken coroutine cannot run its
            // continuation while this thread still holds the lock.
            if (next.complete(Unit)) return
            // `complete` returned false: the waiter had already been cancelled, so this
            // permit is still unclaimed and the loop tries the next one.
        }
    }
}
