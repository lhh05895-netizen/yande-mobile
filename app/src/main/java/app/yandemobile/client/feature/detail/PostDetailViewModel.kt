package app.yandemobile.client.feature.detail

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import app.yandemobile.client.YandeApplication
import app.yandemobile.client.core.data.DownloadRepository
import app.yandemobile.client.core.data.FavoriteFolder
import app.yandemobile.client.core.data.FavoriteRepository
import app.yandemobile.client.core.data.GallerySession
import app.yandemobile.client.core.data.HistoryRepository
import app.yandemobile.client.core.data.PostRepository
import app.yandemobile.client.core.data.SettingsRepository
import app.yandemobile.client.core.database.entity.FavoriteFolderEntity
import app.yandemobile.client.core.model.ImageQuality
import app.yandemobile.client.core.model.Post
import app.yandemobile.client.core.model.TagQuery
import app.yandemobile.client.core.network.ApiErrors
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class PostDetailUiState(
    val posts: List<Post> = emptyList(),
    val startIndex: Int = 0,
    /** Preview quality keeps the pager snappy; the toolbar toggle upgrades to original. */
    val quality: ImageQuality = ImageQuality.SAMPLE,
    val isLoading: Boolean = false,
    val errorMessage: String? = null,
    /** Filter of the gallery this pager belongs to; tapping a tag extends it. */
    val galleryQuery: TagQuery = TagQuery(),
    /** Whether the currently displayed post is favourited. */
    val isFavorite: Boolean = false,
    /** Folder the current post is filed under, when favourited. */
    val favoriteFolderId: Long = FavoriteFolderEntity.DEFAULT_FOLDER_ID,
    /**
     * Folders the "save to" sheet can offer.
     *
     * Excludes the built-in bucket: it is the absence of a folder, and listing it beside
     * real folders makes "which one am I in" harder to read than it needs to be.
     */
    val folders: List<FavoriteFolder> = emptyList(),
    /** True while a download is running, so the button can show progress. */
    val isDownloading: Boolean = false,
    /** One-shot message for the snackbar. */
    val message: String? = null,
    /** Tags the server considers related to the current post; empty while loading. */
    val relatedTags: List<String> = emptyList(),
) {
    val currentPost: Post? get() = posts.getOrNull(startIndex)
}

class PostDetailViewModel(
    private val repository: PostRepository,
    private val session: GallerySession,
    private val favorites: FavoriteRepository,
    private val downloads: DownloadRepository,
    private val settings: SettingsRepository,
    private val history: HistoryRepository,
    /** Identifies which gallery this pager swipes through; see [GallerySession]. */
    private val galleryKey: String,
    private val startIndex: Int,
    /** Starting quality from settings. */
    defaultQuality: ImageQuality = ImageQuality.SAMPLE,
) : ViewModel() {

    private val _uiState = MutableStateFlow(
        PostDetailUiState(
            startIndex = startIndex,
            quality = defaultQuality,
            // The gallery key is the tag expression, so the pager knows which filters are
            // already active and can extend them instead of replacing them.
            galleryQuery = TagQuery.parse(galleryKey),
        )
    )
    val uiState: StateFlow<PostDetailUiState> = _uiState.asStateFlow()

    /** Swapped every time the visible page changes; see [observeFavoriteState]. */
    private var favoritesJob: Job? = null

    /** Cancelled on every page change so a slow response cannot tag the wrong post. */
    private var relatedJob: Job? = null

    init {
        load()

        // Folder list for the "save to" sheet. Watched rather than fetched on demand so a
        // folder created on the favourites screen shows up here without a restart.
        viewModelScope.launch {
            favorites.observeFolders().collect { all ->
                _uiState.update {
                    it.copy(folders = all.filterNot { folder -> folder.isDefault })
                }
            }
        }
    }

    private fun load() {
        // Fast path: the gallery already has this list in memory.
        val existing = session.postsOf(galleryKey)
        if (existing.isNotEmpty()) {
            _uiState.update {
                it.copy(
                    posts = existing,
                    startIndex = startIndex.coerceIn(0, existing.lastIndex),
                )
            }
            observeFavoriteState()
            loadRelatedTags()
            recordHistory()
            return
        }

        // Slow path: process death or deep link. Refetch the first page so the pager has
        // neighbours to swipe through.
        _uiState.update { it.copy(isLoading = true) }
        viewModelScope.launch {
            repository.getPosts(tags = galleryKey.takeIf { it.isNotBlank() }, page = 1)
                .onSuccess { posts ->
                    _uiState.update {
                        it.copy(
                            posts = posts,
                            startIndex = startIndex.coerceIn(0, posts.lastIndex.coerceAtLeast(0)),
                            isLoading = false,
                        )
                    }
                    observeFavoriteState()
                    loadRelatedTags()
                    recordHistory()
                }
                .onFailure { error ->
                    _uiState.update {
                        it.copy(isLoading = false, errorMessage = ApiErrors.toUserMessage(error))
                    }
                }
        }
    }

    fun onPageChanged(index: Int) {
        _uiState.update { it.copy(startIndex = index) }
        observeFavoriteState()
        loadRelatedTags()
        recordHistory()
    }

    /**
     * Records the visible post.
     *
     * Fired on page change and on first load rather than in a lifecycle observer: what the
     * user actually looked at is the page the pager settled on, not every page it scrolled
     * past on the way there.
     */
    private fun recordHistory() {
        val post = _uiState.value.currentPost ?: return
        viewModelScope.launch { history.record(post) }
    }

    /**
     * Fetches related tags for the visible post.
     *
     * Swapping pages cancels the previous request: the pager can move faster than the
     * network, and a stale response would attach another post's tags to this one.
     */
    private fun loadRelatedTags() {
        relatedJob?.cancel()
        val post = _uiState.value.currentPost ?: return
        if (post.tags.isEmpty()) return

        // One seed tag is enough for the endpoint and keeps the URL short; using all of
        // them produces a query long enough to be rejected.
        val seed = post.tags.firstOrNull() ?: return

        relatedJob = viewModelScope.launch {
            _uiState.update { it.copy(relatedTags = emptyList()) }
            repository.getRelatedTags(seed)
                .onSuccess { related ->
                    // Exclude tags already on the post; they are not new information.
                    val existing = post.tags.toSet()
                    _uiState.update {
                        it.copy(
                            relatedTags = related
                                .map { tag -> tag.name }
                                .filterNot(existing::contains)
                                .take(MAX_RELATED_TAGS),
                        )
                    }
                }
        }
    }

    /**
     * Favourite state is observed per post, so swiping to another image swaps the
     * subscription rather than leaving a stale heart behind.
     */
    private fun observeFavoriteState() {
        favoritesJob?.cancel()
        val postId = _uiState.value.currentPost?.id ?: return
        favoritesJob = viewModelScope.launch {
            favorites.observeIsFavorite(postId).collect { isFavorite ->
                _uiState.update { it.copy(isFavorite = isFavorite) }
            }
        }
    }

    /**
     * Saves the current post into [folderId], creating the favourite if needed.
     *
     * This is the entry point behind the folder picker. Choosing a folder while the post
     * is already favourited moves it, so "save here" behaves the same whether the heart
     * was empty or not.
     */
    fun favoriteInto(folderId: Long) {
        val post = _uiState.value.currentPost ?: return
        viewModelScope.launch {
            val alreadyFavorite = _uiState.value.isFavorite

            val saved = if (alreadyFavorite) {
                Result.success(true)
            } else {
                favorites.toggle(post)
            }

            saved.onSuccess {
                favorites.moveToFolder(post.id, folderId).onSuccess {
                    observeFavoriteState()
                    _uiState.update {
                        it.copy(
                            isFavorite = true,
                            favoriteFolderId = folderId,
                            message = if (alreadyFavorite) "已移动" else "已收藏",
                        )
                    }
                }.onFailure {
                    _uiState.update { it.copy(message = "移动失败") }
                }
            }.onFailure {
                _uiState.update { it.copy(message = "收藏失败") }
            }
        }
    }

    fun toggleFavorite() {
        val post = _uiState.value.currentPost ?: return
        viewModelScope.launch {
            favorites.toggle(post)
                .onSuccess { nowFavorite ->
                    // Re-subscribe before publishing the new value: a page change that
                    // landed while the write was in flight cancels the previous
                    // observation, and without rebinding the heart would go stale.
                    observeFavoriteState()
                    _uiState.update {
                        it.copy(
                            isFavorite = nowFavorite,
                            // A fresh save always lands in the default bucket, because the
                            // heart itself carries no folder choice.
                            favoriteFolderId = FavoriteFolderEntity.DEFAULT_FOLDER_ID,
                            message = if (nowFavorite) "已收藏" else "已取消收藏",
                        )
                    }
                }
                .onFailure {
                    _uiState.update { it.copy(message = "操作失败") }
                }
        }
    }

    /**
     * Hands the current post to the download queue.
     *
     * Returns immediately rather than waiting for the transfer: the queue runs in the
     * application scope, so the user can keep swiping or leave the screen while it works.
     * The button reflects queue membership, not a blocking operation.
     */
    fun downloadCurrent() {
        val post = _uiState.value.currentPost ?: return

        viewModelScope.launch {
            val accepted = downloads.enqueue(post)
            _uiState.update {
                it.copy(
                    message = if (accepted) {
                        "已加入下载队列"
                    } else {
                        "这个帖子已在队列中或已下载"
                    },
                )
            }
        }
    }

    /** Clears a consumed one-shot message so it is not re-shown on recomposition. */
    fun consumeMessage() {
        _uiState.update { it.copy(message = null) }
    }

    /** Publishes a transient message from the UI layer (e.g. a clipboard copy). */
    fun showMessage(text: String) {
        _uiState.update { it.copy(message = text) }
    }

    /**
     * Cycles the viewing quality and remembers the choice.
     *
     * Persisted rather than session-only: the user picked a quality deliberately, and
     * silently reverting it on the next post reads as the setting being broken.
     */
    fun toggleQuality() {
        val next = when (_uiState.value.quality) {
            ImageQuality.PREVIEW -> ImageQuality.SAMPLE
            ImageQuality.SAMPLE -> ImageQuality.JPEG
            ImageQuality.JPEG -> ImageQuality.ORIGINAL
            ImageQuality.ORIGINAL -> ImageQuality.PREVIEW
        }
        _uiState.update { it.copy(quality = next) }
        viewModelScope.launch { settings.setImageQuality(next) }
    }

    companion object {
        /** More than this and the panel becomes a wall of chips nobody reads. */
        private const val MAX_RELATED_TAGS = 10

        fun factory(
            galleryKey: String,
            startIndex: Int,
            defaultQuality: ImageQuality = ImageQuality.SAMPLE,
        ): ViewModelProvider.Factory =
            viewModelFactory {
                initializer {
                    val app = this[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY]
                        as YandeApplication
                    PostDetailViewModel(
                        repository = app.container.postRepository,
                        session = app.container.gallerySession,
                        favorites = app.container.favoriteRepository,
                        downloads = app.container.downloadRepository,
                        settings = app.container.settingsRepository,
                        history = app.container.historyRepository,
                        galleryKey = galleryKey,
                        startIndex = startIndex,
                        defaultQuality = defaultQuality,
                    )
                }
            }
    }
}
