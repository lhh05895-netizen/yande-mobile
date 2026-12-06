package app.yandemobile.client.feature.detail

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import app.yandemobile.client.YandeApplication
import app.yandemobile.client.core.data.DownloadCollection
import app.yandemobile.client.core.data.DownloadCollectionRepository
import app.yandemobile.client.core.data.DownloadRepository
import app.yandemobile.client.core.data.FavoriteDownloadGate
import app.yandemobile.client.core.data.FavoriteFolder
import app.yandemobile.client.core.data.FavoriteRepository
import app.yandemobile.client.core.data.FavoriteRequest
import app.yandemobile.client.core.data.GallerySession
import app.yandemobile.client.core.data.HistoryRepository
import app.yandemobile.client.core.data.PostRepository
import app.yandemobile.client.core.data.SettingsRepository
import app.yandemobile.client.core.database.entity.DownloadCollectionEntity
import app.yandemobile.client.core.database.entity.DownloadStatus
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
     * Where a plain heart tap files a *newly* saved post; mirrors the user's default from
     * settings.
     *
     * Deliberately separate from [favoriteFolderId]: that one describes the post on screen,
     * this one describes the user's preference. Deriving the tap destination from the former
     * would file a fresh save into whatever folder the previous post sat in.
     */
    val defaultFavoriteFolderId: Long = FavoriteFolderEntity.DEFAULT_FOLDER_ID,
    /**
     * Folders the "save to" sheet can offer.
     *
     * Excludes the built-in bucket: it is the absence of a folder, and listing it beside
     * real folders makes "which one am I in" harder to read than it needs to be.
     */
    val folders: List<FavoriteFolder> = emptyList(),
    /** True while a download is running, so the button can show progress. */
    val isDownloading: Boolean = false,
    /**
     * The file for the current post is already on disk.
     *
     * Distinct from [isDownloading]: a finished download is not progress, and the button
     * has to say so. Derived from an observed row, so removing the record on the downloads
     * screen flips this back to false here without a page change.
     */
    val isDownloaded: Boolean = false,
    /** Collections the long-press picker can offer. Default first. */
    val downloadCollections: List<DownloadCollection> = emptyList(),
    /** Where a plain tap saves; mirrors the user's default from settings. */
    val downloadCollectionId: Long = DownloadCollectionEntity.DEFAULT_COLLECTION_ID,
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
    private val favoriteGate: FavoriteDownloadGate,
    private val downloads: DownloadRepository,
    private val downloadCollections: DownloadCollectionRepository,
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

    /** Swapped whenever the visible page changes; watches that post's download row. */
    private var downloadsJob: Job? = null

    init {
        load()

        // Folder list for the "save to" sheet. Watched rather than fetched on demand so a
        // folder created on the favourites screen shows up here without a restart.
        viewModelScope.launch {
            favorites.observeFolders().collect { all ->
                // The default bucket is kept in the list: when filing a new save, "the
                // default folder" is a real destination, and dropping it here made the
                // detail sheet offer fewer choices than the grid's sheet did.
                _uiState.update { it.copy(folders = all) }
            }
        }

        // Download collections, watched for the same reason: a collection created from the
        // downloads screen must be pickable here without leaving the pager.
        viewModelScope.launch {
            downloadCollections.observeCollections().collect { all ->
                _uiState.update { it.copy(downloadCollections = all) }
            }
        }

        // Default destination for a plain tap. The stored id is trusted only while it still
        // resolves: a collection deleted elsewhere leaves a dangling value, and silently
        // filing the image into the fallback beats writing to a folder nothing owns.
        viewModelScope.launch {
            settings.downloadCollection.collect { stored ->
                val valid = _uiState.value.downloadCollections
                    .firstOrNull { it.id == stored }
                    ?.id
                    ?: DownloadCollectionEntity.DEFAULT_COLLECTION_ID
                _uiState.update { it.copy(downloadCollectionId = valid) }
            }
        }

        // Same for favourites: the default folder is validated against the live list, so a
        // folder deleted on the favourites screen falls back to the built-in bucket rather
        // than filing into an id nothing owns.
        viewModelScope.launch {
            settings.favoriteFolder.collect { stored ->
                val valid = _uiState.value.folders
                    .firstOrNull { it.id == stored }
                    ?.id
                    ?: FavoriteFolderEntity.DEFAULT_FOLDER_ID
                _uiState.update { it.copy(defaultFavoriteFolderId = valid) }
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
            observeDownloadState()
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
                    observeDownloadState()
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
        observeDownloadState()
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
     * Watches the visible post's download row.
     *
     * Re-pointed on every page change, and on any write to the downloads table: the row is
     * the single source of truth, so the button reads "downloading" while a transfer runs,
     * "downloaded" once it lands, and goes back to idle the moment the record is removed on
     * the downloads screen. A one-shot read would leave all three states stale.
     */
    private fun observeDownloadState() {
        downloadsJob?.cancel()
        val postId = _uiState.value.currentPost?.id ?: return
        downloadsJob = viewModelScope.launch {
            downloads.observeStatus(postId).collect { status ->
                _uiState.update {
                    it.copy(
                        isDownloading = status == DownloadStatus.PENDING ||
                            status == DownloadStatus.RUNNING,
                        isDownloaded = status == DownloadStatus.DONE,
                    )
                }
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
            // Picking a folder also makes it the default for plain heart taps.
            settings.setFavoriteFolder(folderId)

            val alreadyFavorite = _uiState.value.isFavorite

            if (!alreadyFavorite) {
                // The save goes through the gate so the exclusive mode can refuse it. A
                // refusal must not touch the folder preference decision the user just made.
                when (favoriteGate.favorite(post)) {
                    FavoriteRequest.Saved -> Unit
                    FavoriteRequest.RejectedDownloaded -> {
                        _uiState.update { it.copy(message = BLOCKED_DOWNLOADED_MESSAGE) }
                        return@launch
                    }

                    FavoriteRequest.RejectedDownloading -> {
                        _uiState.update { it.copy(message = BLOCKED_DOWNLOADING_MESSAGE) }
                        return@launch
                    }
                }
            }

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
        }
    }

    /**
     * Creates a folder and files the current post into it.
     *
     * Exists for the same reason [createCollectionAndDownload] does: from the picker, "make
     * a new one and put it there" is one intent, and making the user create it, reopen the
     * sheet and pick it would be three taps for a case with only one sensible outcome.
     */
    fun createFolderAndFavorite(name: String) {
        val post = _uiState.value.currentPost ?: return
        viewModelScope.launch {
            favorites.createFolder(name)
                .onSuccess { folderId ->
                    settings.setFavoriteFolder(folderId)
                    if (!_uiState.value.isFavorite) {
                        if (favoriteGate.favorite(post) != FavoriteRequest.Saved) {
                            _uiState.update { it.copy(message = BLOCKED_DOWNLOADED_MESSAGE) }
                            return@onSuccess
                        }
                    }
                    favorites.moveToFolder(post.id, folderId).onSuccess {
                        observeFavoriteState()
                        _uiState.update {
                            it.copy(
                                isFavorite = true,
                                favoriteFolderId = folderId,
                                message = "已保存到「${name.trim()}」",
                            )
                        }
                    }
                }
                .onFailure { error ->
                    _uiState.update { it.copy(message = error.message ?: "创建收藏夹失败") }
                }
        }
    }

    /**
     * Heart tap: favourites into the user's default folder, or un-favourites.
     *
     * The folder is read from settings at tap time rather than baked in, so changing the
     * default on the settings screen applies here without a restart. It is validated
     * against the live folder list first: a folder deleted on the favourites screen leaves
     * a dangling id, and filing into the built-in bucket beats writing nothing.
     */
    fun toggleFavorite() {
        val post = _uiState.value.currentPost ?: return
        viewModelScope.launch {
            val target = _uiState.value.defaultFavoriteFolderId
            val wasFavorite = _uiState.value.isFavorite

            // Un-favouriting is always legal, so it is decided first and never goes near
            // the exclusive gate — otherwise a downloaded-and-favourited post could not be
            // un-favourited from here.
            if (wasFavorite) {
                favoriteGate.unfavorite(post)
                observeFavoriteState()
                _uiState.update { it.copy(isFavorite = false, message = "已取消收藏") }
                return@launch
            }

            when (favoriteGate.favorite(post)) {
                FavoriteRequest.Saved -> Unit

                // Rule 1. The download row and the file are left exactly as they are; the
                // heart stays empty and the message explains why.
                FavoriteRequest.RejectedDownloaded -> {
                    _uiState.update { it.copy(message = BLOCKED_DOWNLOADED_MESSAGE) }
                    return@launch
                }

                FavoriteRequest.RejectedDownloading -> {
                    _uiState.update { it.copy(message = BLOCKED_DOWNLOADING_MESSAGE) }
                    return@launch
                }
            }

            // A fresh save goes to the configured default.
            favorites.moveToFolder(post.id, target)

            // Re-subscribe before publishing the new value: a page change that landed
            // while the write was in flight cancels the previous observation, and without
            // rebinding the heart would go stale.
            observeFavoriteState()
            val folderName = _uiState.value.folders.firstOrNull { it.id == target }?.name
            _uiState.update {
                it.copy(
                    isFavorite = true,
                    favoriteFolderId = target,
                    message = if (
                        folderName != null &&
                        target != FavoriteFolderEntity.DEFAULT_FOLDER_ID
                    ) {
                        "已收藏到「$folderName」"
                    } else {
                        "已收藏"
                    },
                )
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
        downloadCurrentInto(_uiState.value.downloadCollectionId)
    }

    /**
     * Enqueues the current post into [collectionId].
     *
     * Used by the long-press picker, which passes an explicit collection rather than the
     * saved default.
     */
    fun downloadCurrentInto(collectionId: Long) {
        val post = _uiState.value.currentPost ?: return

        viewModelScope.launch {
            // Picking a collection also makes it the default for plain download taps.
            settings.setDownloadCollection(collectionId)

            val accepted = downloads.enqueue(post, collectionId)
            val name = _uiState.value.downloadCollections
                .firstOrNull { it.id == collectionId }?.name
                ?: DownloadCollectionEntity.DEFAULT_DISPLAY_NAME

            if (!accepted && downloads.isDownloaded(post.id)) {
                // Already on disk: a second copy is refused, but re-filing the existing one
                // is exactly what "save this to that collection" means in that state.
                downloads.moveToCollection(post.id, collectionId)
                _uiState.update { it.copy(message = "这张图已下载，已改为归档到「$name」") }
                return@launch
            }

            _uiState.update {
                it.copy(
                    message = if (accepted) {
                        "已加入「$name」的下载队列"
                    } else {
                        "这张图已经在下载队列中"
                    },
                )
            }
        }
    }

    /** Creates a collection and immediately downloads into it. */
    fun createCollectionAndDownload(name: String) {
        val post = _uiState.value.currentPost ?: return

        viewModelScope.launch {
            downloadCollections.createCollection(name)
                .onSuccess { id ->
                    settings.setDownloadCollection(id)
                    val accepted = downloads.enqueue(post, id)

                    // New collection, existing file: file it there instead of writing a
                    // duplicate image into a second album.
                    if (!accepted && downloads.isDownloaded(post.id)) {
                        downloads.moveToCollection(post.id, id)
                        _uiState.update {
                            it.copy(message = "已创建「${name.trim()}」并归档到其中")
                        }
                        return@onSuccess
                    }

                    _uiState.update {
                        it.copy(
                            message = if (accepted) {
                                "已创建「${name.trim()}」并加入下载队列"
                            } else {
                                "已创建「${name.trim()}」，但这张图已在队列中"
                            },
                        )
                    }
                }
                .onFailure { error ->
                    _uiState.update { it.copy(message = error.message ?: "创建集合失败") }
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

        /** Rule 1: the exclusive mode refuses to favourite a post already on disk. */
        private const val BLOCKED_DOWNLOADED_MESSAGE =
            "该图片已下载，互斥模式下无法收藏。"

        /** Temporary refusal: the transfer is still running and may yet fail. */
        private const val BLOCKED_DOWNLOADING_MESSAGE =
            "该图片正在下载，请等待下载完成后再收藏。"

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
                        favoriteGate = app.container.favoriteDownloadGate,
                        downloads = app.container.downloadRepository,
                        downloadCollections = app.container.downloadCollectionRepository,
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
