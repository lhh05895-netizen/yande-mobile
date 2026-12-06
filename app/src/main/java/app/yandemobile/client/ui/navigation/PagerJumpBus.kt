package app.yandemobile.client.ui.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow

/**
 * Delivers pager button presses from the shell to whichever screen currently owns the pager.
 *
 * ## Why an event bus rather than a parameter
 *
 * The shell draws the pager, but only the screen knows how to satisfy "go to page N": the
 * network gallery appends a fetched page, while the favourites and downloads screens just
 * move their scroll position over data they already hold.
 *
 * Passing the request down as a parameter was tried first and is subtly broken. The request
 * travels shell -> DiscoverScreen -> GalleryRoute, and Compose is free to skip recomposing
 * an intermediate composable when only the parameter that leads to the final one changed -
 * so the second press of the same button could be swallowed, leaving the pager visibly
 * dead after one successful jump.
 *
 * A `SharedFlow` sidesteps the whole question: emission is an event, not state, so there is
 * nothing for an intermediate composable to "skip". Each subscriber receives every emission
 * in order, and a screen that is not in the tree simply has no subscriber.
 *
 * `replay = 0` is deliberate. A jump is a command, not a state: replaying it to a screen
 * that subscribes later would re-trigger a navigation the user already performed, for
 * instance after rotating the device.
 */
class PagerJumpBus {

    private val _requests = MutableSharedFlow<Int>(
        // Enough buffering that a burst of taps is delivered in order rather than dropped.
        extraBufferCapacity = 8,
    )

    /** Emitted pages, 1-based. Hot, and not connected to the shell's recomposition. */
    val requests: SharedFlow<Int> = _requests.asSharedFlow()

    /** Requests a jump. Ignored when no screen is listening, which is the correct outcome. */
    fun request(page: Int) {
        _requests.tryEmit(page)
    }
}

/**
 * The bus the shell owns.
 *
 * Defaults to a private instance so a screen previewed or tested without a shell still
 * compiles and runs; it simply never receives anything.
 */
val LocalPagerJumpBus = compositionLocalOf { PagerJumpBus() }

/** Remembers the shell's bus for the lifetime of the shell. */
@Composable
fun rememberPagerJumpBus(): PagerJumpBus = remember { PagerJumpBus() }
