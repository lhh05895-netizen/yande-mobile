package app.yandemobile.client.core.data

import app.yandemobile.client.core.database.dao.DownloadDao
import app.yandemobile.client.core.database.dao.FavoriteDao
import app.yandemobile.client.core.database.entity.DownloadStatus
import app.yandemobile.client.core.model.Post
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

/**
 * Outcome of asking to favourite a post.
 *
 * A sealed result rather than a bare Boolean because the two refusals mean different things
 * to the user, and only one of them is permanent: an already-downloaded post is blocked by
 * the exclusive rule, while a download still in flight is temporarily blocked and says so.
 */
sealed interface FavoriteRequest {
    /** The row was written, or was already there. */
    data object Saved : FavoriteRequest

    /** Refused: the post is downloaded and [FavoriteDownloadGate] says download wins. */
    data object RejectedDownloaded : FavoriteRequest

    /**
     * Refused: a download for this post is queued or running.
     *
     * Kept separate from [RejectedDownloaded] so a tap during a transfer does not claim the
     * file is on disk yet — it may yet fail, in which case favouriting becomes legal again.
     */
    data object RejectedDownloading : FavoriteRequest
}

/**
 * The one place the "download beats favourite" rules live.
 *
 * **Why a separate class.** The exclusive mode is a *data* invariant, not a button state:
 * six ViewModels (gallery, ranking, history, detail, downloads, favourites) each start
 * downloads and write favourites, and enforcing the rule in any one of them would leave the
 * other five able to break it. Every write that could violate the rule funnels through
 * here instead, wired in [app.yandemobile.client.AppContainer].
 *
 * **The precedence, in one sentence:** a downloaded post can never be favourited, and a
 * favourite that finishes downloading is un-favourited — but only after the bytes are
 * actually on disk.
 *
 * **When the mode is off every method degrades to the original behaviour.** That is why
 * callers do not branch on the setting themselves: [favorite] saves unconditionally and
 * [afterDownloadSucceeded] does nothing.
 */
class FavoriteDownloadGate(
    private val favorites: FavoriteRepository,
    private val favoriteDao: FavoriteDao,
    private val downloadDao: DownloadDao,
    private val settings: SettingsRepository,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) {

    /**
     * Favourites a post, refusing when the exclusive rule says download wins.
     *
     * Unlike [FavoriteRepository.toggle] this is *idempotent*: asking for a post that is
     * already favourited returns [FavoriteRequest.Saved] without touching the row and
     * without deleting it. A tap that lands twice, or a picker that re-files an existing
     * favourite, must never un-favourite as a side effect.
     *
     * The download check and the insert run in the same suspending block, so a download
     * that completes in between cannot slip past the gate.
     */
    suspend fun favorite(post: Post): FavoriteRequest = withContext(ioDispatcher) {
        if (settings.favoriteDownloadExclusive.first()) {
            when (downloadStateOf(post.id)) {
                // Rule 1: already on disk. Refused outright — the download row and the file
                // are left untouched.
                DownloadState.DOWNLOADED -> return@withContext FavoriteRequest.RejectedDownloaded
                // Requirement 4: a transfer in flight. Retryable once it either succeeds
                // (then refused for good) or fails (then legal again).
                DownloadState.IN_FLIGHT -> return@withContext FavoriteRequest.RejectedDownloading
                DownloadState.ABSENT -> Unit
            }
        }

        if (!favoriteDao.isFavorite(post.id)) {
            favorites.insertIfAbsent(post)
        }
        FavoriteRequest.Saved
    }

    /**
     * Removes a favourite.
     *
     * Always allowed: nothing about the mode prevents un-favouriting, and the favourites
     * screen's delete paths must keep working regardless of download state.
     */
    suspend fun unfavorite(post: Post) = favorites.remove(post.id)

    /**
     * Rule 2: called once a download has actually reached DONE.
     *
     * Only then is the favourite dropped. A failed or cancelled transfer never reaches this
     * call, which is what makes "下载失败不能取消原有收藏" true without any extra
     * bookkeeping — there is no optimistic un-favourite to roll back, and cancelling a task
     * leaves the favourite exactly where it was.
     *
     * @return true when a favourite was actually removed.
     */
    suspend fun afterDownloadSucceeded(postId: Long): Boolean = withContext(ioDispatcher) {
        if (!settings.favoriteDownloadExclusive.first()) return@withContext false
        if (!favoriteDao.isFavorite(postId)) return@withContext false
        favorites.remove(postId)
        true
    }

    /**
     * Rule 3: drops favourites whose post is already downloaded.
     *
     * Runs as one DELETE driven by a subquery on the downloads table, so a crash midway
     * cannot leave a half-cleaned table. Download rows and their files are never touched.
     *
     * @return how many favourite rows were removed; zero means no prompt is needed.
     */
    suspend fun purgeDownloadedFavorites(): Int = withContext(ioDispatcher) {
        favoriteDao.deleteDownloaded()
    }

    /**
     * Rule 3 end to end: switch the mode on and clean up, reporting what happened.
     *
     * Cleanup only runs when turning the mode *on*. Turning it off restores the coexisting
     * behaviour and deliberately does **not** resurrect purged favourites — they were a
     * genuine state change, and inventing them back would fabricate saves the user never
     * made (rule 4).
     */
    suspend fun setExclusive(enabled: Boolean): ExclusiveChange = withContext(ioDispatcher) {
        settings.setFavoriteDownloadExclusive(enabled)
        if (!enabled) return@withContext ExclusiveChange(enabled = false, purged = 0)

        ExclusiveChange(enabled = true, purged = purgeDownloadedFavorites())
    }

    private suspend fun downloadStateOf(postId: Long): DownloadState = when (
        downloadDao.statusOf(postId)?.let(DownloadStatus::fromStorage)
    ) {
        DownloadStatus.DONE -> DownloadState.DOWNLOADED
        DownloadStatus.PENDING, DownloadStatus.RUNNING -> DownloadState.IN_FLIGHT
        // FAILED, CANCELLED, and "no row at all" all mean the file is not on disk, so
        // favouriting is legal. A cancelled transfer must not block a favourite forever
        // (requirement 5).
        DownloadStatus.FAILED, DownloadStatus.CANCELLED, null -> DownloadState.ABSENT
    }

    private enum class DownloadState { DOWNLOADED, IN_FLIGHT, ABSENT }
}

/** What [FavoriteDownloadGate.setExclusive] did. */
data class ExclusiveChange(
    val enabled: Boolean,
    /** Favourite rows dropped because their post was already downloaded. */
    val purged: Int,
)
