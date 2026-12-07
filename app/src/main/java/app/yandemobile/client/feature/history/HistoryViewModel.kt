package app.yandemobile.client.feature.history

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import app.yandemobile.client.YandeApplication
import app.yandemobile.client.core.data.DownloadRepository
import app.yandemobile.client.core.data.FavoriteRepository
import app.yandemobile.client.core.data.DownloadCollection
import app.yandemobile.client.core.data.DownloadCollectionRepository
import app.yandemobile.client.core.data.FavoriteDownloadGate
import app.yandemobile.client.core.data.FavoriteFolder
import app.yandemobile.client.core.data.FavoriteRequest
import app.yandemobile.client.core.data.GallerySession
import app.yandemobile.client.core.data.HistoryRepository
import app.yandemobile.client.core.data.SettingsRepository
import app.yandemobile.client.core.model.Post
import app.yandemobile.client.feature.gallery.QuickActionState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class HistoryUiState(
    val posts: List<Post> = emptyList(),
    val isLoading: Boolean = true,
    /** One-shot message for the snackbar. */
    val message: String? = null,
    /** Favourite and download flags for the grid's quick actions. */
    val quickActions: QuickActionState = QuickActionState(),
    /** Destinations offered by a long press on a tile's heart. */
    val favoriteFolders: List<FavoriteFolder> = emptyList(),
    /** Destinations offered by a long press on a tile's download button. */
    val downloadCollections: List<DownloadCollection> = emptyList(),
    /** Pre-ticked row in the collection picker. */
    val downloadCollectionId: Long = 0L,
)

/**
 * Read-only view over the history table.
 *
 * No paging: the table is capped at [HistoryRepository.MAX_ENTRIES] by the repository, and
 * a recency trail that long is already more than anyone scrolls.
 */
class HistoryViewModel(
    private val repository: HistoryRepository,
    private val favorites: FavoriteRepository,
    private val favoriteGate: FavoriteDownloadGate,
    private val downloads: DownloadRepository,
    private val settings: SettingsRepository,
    private val collections: DownloadCollectionRepository,
    private val session: GallerySession,
) : ViewModel() {

    private val message = MutableStateFlow<String?>(null)
    private val quickActions = MutableStateFlow(QuickActionState())

    val uiState: StateFlow<HistoryUiState> = combine(
        repository.observeRecent(),
        message,
    ) { posts, msg ->
        HistoryUiState(posts = posts, isLoading = false, message = msg)
    }.combine(quickActions) { state, actions ->
        state.copy(quickActions = actions)
    }.combine(favorites.observeFolders()) { state, all ->
        state.copy(favoriteFolders = all)
    }.combine(collections.observeCollections()) { state, all ->
        state.copy(downloadCollections = all)
    }.combine(settings.downloadCollection) { state, id ->
        // Validated against the live list so a collection deleted elsewhere does not leave
        // the picker ticking a row that no longer exists.
        val resolved = state.downloadCollections.firstOrNull { it.id == id }?.id ?: 0L
        state.copy(downloadCollectionId = resolved)
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
        initialValue = HistoryUiState(),
    )

    init {
        // Publish the list so the detail pager can swipe through *these* posts.
        //
        // Without it the pager was pushed with an empty gallery key and fell back to
        // fetching page 1 of the server feed - a completely different list from the one the
        // user tapped. The index it had been given then pointed at an unrelated post, which
        // is why opening history entries appeared to show the wrong picture and why
        // swiping from there moved through the live feed instead of the trail.
        viewModelScope.launch {
            uiState
                .map { it.posts }
                .distinctUntilChanged()
                .collect { posts -> session.publish(HISTORY_KEY, posts) }
        }

        // Favourite and download flags for the tile shortcuts.
        viewModelScope.launch {
            favorites.observeFavoriteIds().collect { ids ->
                quickActions.update { it.copy(favoriteIds = ids) }
            }
        }
        viewModelScope.launch {
            // Flags only, not full rows - see DownloadRepository.observeDownloadFlags.
            downloads.observeDownloadFlags().collect { flags ->
                quickActions.update {
                    it.copy(downloads = QuickActionState.ofFlags(flags))
                }
            }
        }
    }

    fun toggleFavorite(post: Post) {
        viewModelScope.launch {
            // A filled heart means remove, which the exclusive mode never blocks.
            if (quickActions.value.isFavorite(post.id)) {
                favoriteGate.unfavorite(post)
                return@launch
            }
            when (favoriteGate.favorite(post)) {
                FavoriteRequest.Saved -> Unit
                FavoriteRequest.RejectedDownloaded -> message.value = BLOCKED_DOWNLOADED_MESSAGE
                FavoriteRequest.RejectedDownloading -> message.value = BLOCKED_DOWNLOADING_MESSAGE
            }
        }
    }

    /** Quick download; destination follows the default collection in settings. */
    fun download(post: Post) {
        viewModelScope.launch {
            val collectionId = settings.downloadCollection.first()
            val accepted = downloads.enqueue(
                post,
                collectionId,
                quality = settings.downloadQuality.first(),
            )
            if (!accepted) message.value = "这张图已经下载过了"
        }
    }

    /**
     * Favourites the post into a specific folder.
     *
     * Idempotent rather than a toggle: the gesture means "file this here", and
     * un-favouriting a post that happened to already be saved would undo the request.
     */
    fun favoriteInto(post: Post, folderId: Long) {
        viewModelScope.launch {
            // Also becomes the default for plain taps, so the picker's tick and the stored
            // preference never drift apart.
            settings.setFavoriteFolder(folderId)

            if (!quickActions.value.isFavorite(post.id)) {
                when (favoriteGate.favorite(post)) {
                    FavoriteRequest.Saved -> Unit
                    FavoriteRequest.RejectedDownloaded -> {
                        message.value = BLOCKED_DOWNLOADED_MESSAGE
                        return@launch
                    }

                    FavoriteRequest.RejectedDownloading -> {
                        message.value = BLOCKED_DOWNLOADING_MESSAGE
                        return@launch
                    }
                }
            }
            favorites.moveToFolder(post.id, folderId).onSuccess {
                message.value = "已保存到收藏夹"
            }
        }
    }

    fun createFolderAndFavorite(post: Post, name: String) {
        viewModelScope.launch {
            favorites.createFolder(name)
                .onSuccess { folderId ->
                    settings.setFavoriteFolder(folderId)
                    if (!quickActions.value.isFavorite(post.id)) {
                        if (favoriteGate.favorite(post) != FavoriteRequest.Saved) {
                            message.value = BLOCKED_DOWNLOADED_MESSAGE
                            return@onSuccess
                        }
                    }
                    favorites.moveToFolder(post.id, folderId)
                    message.value = "已保存到「${name.trim()}」"
                }
                .onFailure { error -> message.value = error.message ?: "创建收藏夹失败" }
        }
    }

    /** Quick download into an explicitly chosen collection. */
    fun downloadInto(post: Post, collectionId: Long) {
        viewModelScope.launch {
            // Deliberately not saved as the default: this picker is a per-download override.
            // The default is set from the downloads screen or settings, where it is an
            // explicit action rather than a side effect of saving one image.
            val accepted = downloads.enqueue(
                post,
                collectionId,
                quality = settings.downloadQuality.first(),
            )
            when {
                accepted -> message.value = "已加入下载队列"
                // Already on disk: re-file rather than duplicate.
                downloads.isDownloaded(post.id) -> {
                    downloads.moveToCollection(post.id, collectionId)
                    message.value = "这张图已下载，已改为归档到该集合"
                }
                else -> message.value = "这张图已经在下载队列中"
            }
        }
    }

    fun createCollectionAndDownload(post: Post, name: String) {
        viewModelScope.launch {
            collections.createCollection(name)
                .onSuccess { id ->
                    // Deliberately not saved as the default: creating a collection from this
                    // picker is a per-download override, not an explicit default change.
                    val accepted = downloads.enqueue(
                        post,
                        id,
                        quality = settings.downloadQuality.first(),
                    )
                    message.value = if (accepted || !downloads.isDownloaded(post.id)) {
                        "已创建「${name.trim()}」并加入下载队列"
                    } else {
                        downloads.moveToCollection(post.id, id)
                        "已创建「${name.trim()}」并归档到其中"
                    }
                }
                .onFailure { error -> message.value = error.message ?: "创建集合失败" }
        }
    }

    fun remove(postId: Long) {
        viewModelScope.launch {
            repository.remove(postId)
            message.value = "已从历史中移除"
        }
    }

    fun clearAll() {
        viewModelScope.launch {
            repository.clear()
            message.value = "浏览历史已清空"
        }
    }

    fun consumeMessage() {
        message.value = null
    }

    companion object {
        private const val STOP_TIMEOUT_MILLIS = 5_000L

        /** Shown when the exclusive mode refuses a favourite because the file exists. */
        private const val BLOCKED_DOWNLOADED_MESSAGE =
            "该图片已下载，互斥模式下无法收藏。"

        /** Shown when the refusal is temporary: the transfer has not finished yet. */
        private const val BLOCKED_DOWNLOADING_MESSAGE =
            "该图片正在下载，请等待下载完成后再收藏。"

        /**
         * Session key for the history list.
         *
         * The leading space is not legal in a tag expression, so it cannot collide with a
         * real gallery key - the same trick [app.yandemobile.client.feature.favorite.FavoriteViewModel.FAVORITES_KEY]
         * uses.
         */
        const val HISTORY_KEY = " @history"

        fun factory(): ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val app = this[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY]
                    as YandeApplication
                HistoryViewModel(
                    repository = app.container.historyRepository,
                    favorites = app.container.favoriteRepository,
                    favoriteGate = app.container.favoriteDownloadGate,
                    downloads = app.container.downloadRepository,
                    settings = app.container.settingsRepository,
                    collections = app.container.downloadCollectionRepository,
                    session = app.container.gallerySession,
                )
            }
        }
    }
}
