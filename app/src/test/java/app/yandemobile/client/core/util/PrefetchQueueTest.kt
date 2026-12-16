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
     * Three callers contend for one permit; the newest must be served first.
     *
     * The order is recorded at the point a caller *passes the gate*, not when it finishes -
     * that is what a scrolling grid cares about.
     */
    @Test
    fun `newest waiter is served first`() = runBlocking(dispatcher) {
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

        // Queued in this order; served in the opposite one.
        val first = launch { queue.run { order += "first" } }
        yield()
        val second = launch { queue.run { order += "second" } }
        yield()

        releaseHolder.complete(Unit)
        withTimeout(TIMEOUT_MILLIS) {
            holder.join()
            first.join()
            second.join()
        }

        assertEquals(listOf("second", "first"), order)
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

    private companion object {
        const val TIMEOUT_MILLIS = 5_000L
    }
}
