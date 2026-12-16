package app.yandemobile.client.core.util

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.yield
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.concurrent.Executors

/**
 * Pins the one behavioural difference from a plain semaphore: a slot goes to the newest
 * waiter, not the oldest.
 *
 * This is the fix for a flick across screens leaving the new tiles queued behind the ones
 * the user had already scrolled past.
 *
 * Run on a **single-threaded** dispatcher on purpose: the test needs to know that one
 * waiter is in the queue before the next arrives, and on a multi-core dispatcher `yield`
 * does not guarantee that - which is exactly how the first version of this test failed
 * while the code was right.
 */
class PrefetchQueueTest {

    private val executor = Executors.newSingleThreadExecutor()
    private val dispatcher = executor.asCoroutineDispatcher()

    @After
    fun tearDown() {
        dispatcher.close()
        executor.shutdownNow()
    }

    /**
     * Callers are served by **lowest order first**, whatever order they arrived in.
     *
     * This is the behaviour a scrolling grid needs: a screenful of tiles all queue within a
     * few milliseconds of each other, and the user should see them load top to bottom rather
     * than in whatever order they happened to compose.
     *
     * The order is recorded at the point a caller *passes the gate*, not when it finishes -
     * that is what a scrolling grid cares about.
     */
    @Test
    fun `lowest order is served first`() = runBlocking(dispatcher) {
        val queue = PrefetchQueue(permits = 1)
        val order = mutableListOf<String>()
        val holderEntered = CompletableDeferred<Unit>()
        val releaseHolder = CompletableDeferred<Unit>()

        // Occupy the only permit.
        val holder = launch {
            queue.run {
                holderEntered.complete(Unit)
                releaseHolder.await()
            }
        }
        holderEntered.await()

        // Queued high-to-low; must be served low-to-high.
        val last = launch { queue.run(order = 2) { order += "third" } }
        yield()
        val middle = launch { queue.run(order = 1) { order += "second" } }
        yield()
        val first = launch { queue.run(order = 0) { order += "first" } }
        yield()

        releaseHolder.complete(Unit)
        withTimeout(TIMEOUT_MILLIS) {
            holder.join()
            first.join()
            middle.join()
            last.join()
        }

        assertEquals(listOf("first", "second", "third"), order)
    }

    /**
     * A cancelled waiter is skipped rather than taking the permit when its turn comes.
     *
     * This is the scrolling case: a tile flicked past cancels its coroutine, and the slot
     * must pass to whoever is still on screen.
     */
    @Test
    fun `cancelled waiter is skipped`() = runBlocking(dispatcher) {
        val queue = PrefetchQueue(permits = 1)
        val order = mutableListOf<String>()
        val holderEntered = CompletableDeferred<Unit>()
        val releaseHolder = CompletableDeferred<Unit>()

        val holder = launch {
            queue.run {
                holderEntered.complete(Unit)
                releaseHolder.await()
            }
        }
        holderEntered.await()

        val willCancel = launch { queue.run { order += "cancelled" } }
        yield()
        val survivor = launch { queue.run { order += "survivor" } }
        yield()

        willCancel.cancelAndJoin()
        releaseHolder.complete(Unit)
        withTimeout(TIMEOUT_MILLIS) {
            holder.join()
            survivor.join()
        }

        assertEquals(listOf("survivor"), order)
    }

    /** A permit is never lost: far more callers than permits all get through. */
    @Test
    fun `releases its permit`() = runBlocking(dispatcher) {
        val queue = PrefetchQueue(permits = 2)
        var count = 0
        withTimeout(TIMEOUT_MILLIS) {
            repeat(20) { queue.run { count++ } }
        }
        assertEquals(20, count)
    }

    /**
     * Cancelling a waiter at the moment its permit is handed over must not lose the permit.
     *
     * This is the regression test for the bug that made a tile show its cheap rendition and
     * never load the chosen one: `release` handed a permit to a waiter that had already been
     * cancelled, the waiter's own `release` never ran, and the slot was gone for ever. Enough
     * of those and every later acquire waited indefinitely.
     *
     * Churn is what provokes it - many short-lived callers competing for two permits, most of
     * them cancelled. If permits leaked, the final `run` below would never complete and the
     * timeout would fail the test.
     */
    @Test
    fun `survives cancellations under churn`() = runBlocking(dispatcher) {
        val queue = PrefetchQueue(permits = 2)

        val churn = launch {
            repeat(200) { i ->
                val job = launch { queue.run { /* held briefly */ } }
                // Cancel roughly half of them, at varying moments - some before they queue,
                // some while queued, some as they are handed a permit.
                if (i % 2 == 0) {
                    if (i % 4 == 0) yield()
                    job.cancel()
                }
            }
        }
        withTimeout(TIMEOUT_MILLIS) { churn.join() }

        // If any permit leaked, this would never complete.
        var ran = 0
        withTimeout(TIMEOUT_MILLIS) { queue.run { ran++ } }
        assertEquals(1, ran)
    }

    private companion object {
        const val TIMEOUT_MILLIS = 5_000L
    }
}
