package app.yandemobile.client.ui.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import app.yandemobile.client.ui.components.PagerUiState

/**
 * What a screen tells the shell about its chrome.
 *
 * The shell owns two things that move together - the bottom navigation bar and the floating
 * pager - and only the screen knows when they should move. Rather than thread half a dozen
 * callbacks and booleans through every route, a screen publishes this snapshot into a
 * [ChromeChannel] and the shell reads it.
 */
data class ChromeState(
    /** True when the user is scrolling down and the bottom bar should slide away. */
    val bottomBarHidden: Boolean = false,
    /**
     * True when the user is scrolling down and *this screen's own top bar* should slide
     * away as well.
     *
     * Unlike [bottomBarHidden], which the shell acts on because it owns the bottom bar, this
     * flag is read by the screen itself: each screen draws its own top bar, and only the
     * screen knows what else belongs in that strip (folder chips, period tabs, the pager's
     * page number). The shell only uses it for the immersive status-bar padding.
     *
     * Both flags are normally driven by the *same* scroll tracker, which is what makes the
     * two bars move as one: the top bar costs about 56dp of images at two columns, so it has
     * to give that back exactly when the bottom bar does.
     */
    val topBarHidden: Boolean = false,
    /**
     * The screen's pager, or null when it has none.
     *
     * Null is meaningful: the settings, ranking and detail screens do not paginate, and the
     * shell must then draw nothing at all rather than an empty bar.
     */
    val pager: PagerUiState? = null,
)

/**
 * The single channel through which the visible screen describes its chrome.
 *
 * A class rather than a bare `MutableState` because it has to answer one question the shell
 * cannot: *which* screen published last. Navigation swaps compositions in an order the shell
 * does not control - the incoming screen can compose before the outgoing one is disposed -
 * so an unconditional "clear when I leave" would let the departing screen wipe the bar the
 * arriving screen had just installed.
 *
 * Each publisher claims a token; a release is only honoured when the caller still owns the
 * current one.
 */
class ChromeChannel {

    private val state = mutableStateOf(ChromeState())
    private var owner: Any? = null

    /** The current chrome, as a Compose-observable state. */
    val current: State<ChromeState> get() = state

    /** Publishes [value] on behalf of [token], taking ownership of the channel. */
    fun publish(token: Any, value: ChromeState) {
        owner = token
        state.value = value
    }

    /**
     * Clears the channel, but only if [token] still owns it.
     *
     * This guard is what stops a closing screen from blanking the chrome of the screen that
     * replaced it.
     */
    fun release(token: Any) {
        if (owner !== token) return
        owner = null
        state.value = ChromeState()
    }
}

/**
 * The channel the shell owns and provides to its content.
 *
 * CompositionLocal rather than a parameter because every screen already takes the shell's
 * padding and navigation callbacks as arguments; adding a chrome channel would mean editing
 * every route signature and every preview in the app for something only three screens use.
 *
 * The default is a throwaway channel, so a screen using [PublishChrome] in a preview or an
 * isolation test works without a shell.
 */
val LocalChromeChannel = compositionLocalOf { ChromeChannel() }

/**
 * Publishes [pager], [hidden] and [topBarHidden] for as long as this composable is in the
 * tree, and clears them when it leaves - but only if this screen is still the owner.
 *
 * Publishing happens during composition rather than in a `LaunchedEffect` on purpose. An
 * effect runs *after* the frame it was scheduled in, so the shell - which reads the state in
 * the same frame - would draw one frame with the previous screen's bar, or none at all.
 *
 * Writing to a `MutableState` during composition is safe here because the value is read by
 * an ancestor that already composed this frame and will recompose on change, which is the
 * supported "publish upward" pattern.
 */
@Composable
fun PublishChrome(
    pager: PagerUiState?,
    hidden: Boolean,
    /**
     * Whether this screen's own top bar should be out of the way too.
     *
     * Defaults to false so screens that never hide their top bar (settings, history,
     * search) need no change. Screens that do hide it normally pass the same value as
     * [hidden]: one scroll signal, two surfaces moving together.
     */
    topBarHidden: Boolean = false,
    channel: ChromeChannel = LocalChromeChannel.current,
) {
    // Identity for this publishing instance: stable across this screen's recompositions,
    // distinct from every other screen's.
    val token = remember { Any() }

    // Keyed on the inputs so the write happens once per distinct snapshot rather than on
    // every recomposition. The lambda returns the pager so this is not a `Unit`-returning
    // remember, which the compiler rejects.
    remember(pager, hidden, topBarHidden, channel, token) {
        channel.publish(
            token,
            ChromeState(
                pager = pager,
                bottomBarHidden = hidden,
                topBarHidden = topBarHidden,
            ),
        )
        pager
    }

    DisposableEffect(channel, token) {
        onDispose { channel.release(token) }
    }
}
