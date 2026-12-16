package app.yandemobile.client.core.util

import kotlinx.coroutines.CompletableDeferred

/**
 * A concurrency gate whose slots go to the waiter with the **lowest [order]**.
 *
 * ## Why order and not first-come
 *
 * [kotlinx.coroutines.sync.Semaphore] hands out slots first-come-first-served, which in a
 * scrolling grid is the wrong order in both directions:
 *
 * * **Flicking across screens** - the tiles of the screen the user left are still queued (a
 *   grid keeps a screenful of margin), so the tiles they are now looking at line up *behind*
 *   them. Measured: several seconds before the new screen's bytes even started.
 * * **Within one screen** - a screenful of tiles all queue within a few milliseconds of each
 *   other, so which one goes first is arbitrary. With no order the user cannot tell what is
 *   loading: nine bars start and finish at random.
 *
 * So a caller passes its position in the list, and the lowest goes first. A screenful is
 * then served top to bottom, left to right, with the current screen ahead of any screen the
 * user has left - one rule covers both cases.
 *
 * ## Why an order and not a real priority number
 *
 * The index in the grid *is* the priority: smaller is nearer the top of what is on screen.
 * Deriving anything more elaborate (distance to the viewport centre, an urgency score) would
 * mean a second channel of state to keep in sync, for an ordering that is already obvious to
 * the eye.
 *
 * ## Cancellation
 *
 * Each waiter holds a [CompletableDeferred] it suspends on. Cancelling the coroutine cancels
 * that deferred, and the entry is skipped when its turn comes - so a tile that scrolls away
 * is dropped from the queue without anyone having to deregister it.
 *
 * ## Why `synchronized` and not a `Mutex`
 *
 * Everything guarded here is a few instructions of plain memory work - a counter, a list, a
 * `complete` call. A suspending mutex would mean the release path (which runs in a `finally`,
 * where suspending is not allowed) could not take it at all. A plain monitor is the right
 * tool, and it never spans a suspension: [acquire] releases it before awaiting.
 */
internal class PrefetchQueue(permits: Int) {

    private val permits = permits.coerceAtLeast(1)

    private val lock = Any()

    /** Slots currently handed out. Guarded by [lock]. */
    private var inFlight = 0

    /** One queued caller, with the order it is competing under. */
    private class Waiter(val order: Int, val gate: CompletableDeferred<Unit>)

    /** Queued callers, in no particular order - [release] scans for the lowest [Waiter.order]. */
    private val waiting = mutableListOf<Waiter>()

    /**
     * Runs [block] once a slot is free, taking it ahead of any waiter with a larger [order].
     *
     * The slot is held for the duration of [block] and released when it returns or throws -
     * including when the coroutine is cancelled.
     *
     * @param order position in the list being loaded; lower goes first. Callers that have no
     *   meaningful position can pass a constant, in which case this behaves like a plain
     *   semaphore.
     */
    suspend fun <T> run(order: Int = 0, block: suspend () -> T): T {
        acquire(order)
        try {
            return block()
        } finally {
            release()
        }
    }

    private suspend fun acquire(order: Int) {
        val waiter = synchronized(lock) {
            if (inFlight < permits) {
                inFlight++
                null
            } else {
                Waiter(order, CompletableDeferred<Unit>()).also { waiting.add(it) }
            }
        } ?: return

        // Awaited *outside* the monitor: this is the only suspension point, and holding a
        // lock across it would block every other caller's acquire and every release.
        try {
            waiter.gate.await()
        } catch (e: kotlinx.coroutines.CancellationException) {
            // ### Why the waiter has to be removed by hand
            //
            // Cancelling the coroutine that is suspended in `await` cancels *the await*, not
            // the deferred - so `isCompleted` stayed false and a dead waiter went on competing
            // for the pick in `release`. When it won, `complete` succeeded (the deferred was
            // still live), the permit was handed to a coroutine that no longer existed, and
            // its `release` never ran: the slot was lost for ever. Measured as a test that
            // hung and every later prefetch waiting indefinitely.
            //
            // So a cancelled waiter takes itself out of the queue here, and [release] never
            // sees it.
            synchronized(lock) { waiting.remove(waiter) }
            throw e
        }
    }

    private fun release() {
        // ### Why this is a loop, and why the counter is decremented here
        //
        // A hand-off can fail: the waiter picked out of the queue may be cancelled in the
        // instant between being picked and `complete` succeeding. Its `release` will then
        // never run, so this permit has no owner any more.
        //
        // The first version of this loop lost that permit - it only decremented `inFlight`
        // when the queue was empty, and assumed a picked waiter always took ownership. A few
        // such races drove `inFlight` to the ceiling with nobody holding the slots, every
        // later `acquire` waited for ever, and the symptom was that a tile showed its cheap
        // rendition and then **never** loaded the chosen one: the visible request is not
        // queued, only the prefetch is.
        //
        // So ownership is only given up once a waiter actually accepts: `inFlight` is
        // decremented unless `complete` returned true.
        while (true) {
            // The pick, the decision and the counter change all happen under one lock, so an
            // `acquire` on another thread cannot slip in between "queue is empty" and
            // "decrement" and end up sharing a permit with nobody.
            val next = synchronized(lock) {
                // A cancelled waiter is one whose deferred is already completed; drop those
                // and keep looking, so a dead entry cannot win the pick. Since [acquire]
                // removes its own entry on cancellation this is belt and braces, but a
                // completed gate is still not something to hand a permit to.
                waiting.removeAll { it.gate.isCompleted }
                // Lowest order first - a screenful is then served top to bottom. Ties are
                // broken by list order, which is fine: equal orders mean "no preference".
                val best = waiting.minByOrNull { it.order }
                if (best != null) waiting.remove(best)
                // Queue empty: nobody to hand the permit to, so return it to the pool.
                if (best == null) inFlight--
                best
            } ?: return

            // Completed outside the monitor so the woken coroutine cannot run its
            // continuation while this thread still holds the lock.
            if (next.gate.complete(Unit)) return

            // `complete` returned false: the waiter had already been cancelled, so this
            // permit is still unclaimed and the loop tries the next one.
        }
    }
}
