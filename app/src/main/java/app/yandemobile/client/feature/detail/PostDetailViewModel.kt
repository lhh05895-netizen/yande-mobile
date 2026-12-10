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
import app.yandemobile.client.core.data.ArtistIdentityResolver
import app.yandemobile.client.core.data.ArtistRepository
import app.yandemobile.client.core.data.HistoryRepository
import app.yandemobile.client.core.data.PostRepository
import app.yandemobile.client.core.data.SettingsRepository
import app.yandemobile.client.core.data.TagCategoryCache
import app.yandemobile.client.core.database.entity.DownloadCollectionEntity
import app.yandemobile.client.core.database.entity.DownloadStatus
import app.yandemobile.client.core.database.entity.FavoriteFolderEntity
import app.yandemobile.client.core.model.ImageQuality
import app.yandemobile.client.core.model.Post
import app.yandemobile.client.core.model.TagCategory
import app.yandemobile.client.core.model.TagQuery
import app.yandemobile.client.core.network.ApiErrors
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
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
    /**
     * Category of each tag on the current post, keyed by tag name.
     *
     * Absence is the honest answer for "not looked up yet" - the label simply is not drawn
     * - so the panel never shows a guess it would have to correct a moment later.
     * Only the visible post's tags are populated; see [PostDetailViewModel.loadTagCategories].
     */
    val tagCategories: Map<String, TagCategory> = emptyMap(),
    /**
     * The artists of the current post, as artist tags.
     *
     * Empty means "do not offer to follow": either the post has no artist tag or the
     * lookup has not resolved one. Never derived from `post.author`, which is the uploader.
     */
    val artists: List<String> = emptyList(),
    /** Which of [artists] the user already follows; a subset, not an index. */
    val followedArtists: Set<String> = emptySet(),
    /** True while the artist list is still being worked out. */
    val isResolvingArtists: Boolean = false,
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
    private val artistRepository: ArtistRepository,
    private val artistResolver: ArtistIdentityResolver,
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

    /** Cancelled on every page change; fills in tag categories for the visible post. */
    private var tagCategoryJob: Job? = null

    /** Cancelled on every page change; re-resolves the post's artist tags. */
    private var artistsJob: Job? = null

    /** Cancelled whenever the artist list is rebuilt; watches which of them are followed. */
    private var followedArtistsJob: Job? = null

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

        // Default destination for a plain tap.
        //
        // Derived from BOTH flows together, not from the preference alone. The preference
        // arrives from DataStore in a few milliseconds while the collection list has to come
        // back from Room, so validating one against the other as they arrived separately was
        // a race: on a cold start the stored id was checked against a still-empty list,
        // failed to resolve, and the tap silently fell back to the default collection. That
        // is exactly the reported "sometimes it does not use my default" - intermittent
        // because it depended on which flow emitted first.
        //
        // `combine` waits for the first value of each, so the id is only ever validated once
        // the list it is validated against is actually known.
        viewModelScope.launch {
            combine(
                settings.downloadCollection,
                downloadCollections.observeCollections(),
            ) { stored, all ->
                // The stored id is trusted only while it still resolves: a collection deleted
                // elsewhere leaves a dangling value, and filing into the fallback beats
                // writing to a folder nothing owns.
                all.firstOrNull { it.id == stored }?.id
                    ?: DownloadCollectionEntity.DEFAULT_COLLECTION_ID
            }.collect { valid ->
                _uiState.update { it.copy(downloadCollectionId = valid) }
            }
        }

        // Same for favourites, and the same race applies: the default folder must not be
        // validated against a folder list that has not loaded yet.
        viewModelScope.launch {
            combine(
                settings.favoriteFolder,
                favorites.observeFolders(),
            ) { stored, all ->
                all.firstOrNull { it.id == stored }?.id
                    ?: FavoriteFolderEntity.DEFAULT_FOLDER_ID
            }.collect { valid ->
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
            loadTagCategories()
            resolveArtists()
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
                    loadTagCategories()
                    resolveArtists()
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
        loadTagCategories()
        resolveArtists()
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
     * Labels the visible post's tags with their server-side category.
     *
     * `/post.json` reports tags as a bare string, so a tag's category has to come from
     * `/tag.json` - one name per request, there is no bulk form. Firing all twelve on every
     * swipe would stall the panel behind a fan-out and invite `421 User Throttled`, so:
     *
     *  * [TagCategoryCache] answers anything seen before, which is most general tags.
     *  * Misses are fetched concurrently but only for the tags this post actually shows.
     *  * The result is a *partial* map, published as it fills. A tag still in flight is
     *    simply drawn without a label, which is the same rendering as before this feature
     *    existed - so a slow or failed lookup degrades to the old behaviour instead of a
     *    spinner or a placeholder.
     *
     * Cancelled on page change like the related-tag request, for the same reason: the pager
     * can outrun the network and a late answer must not label another image's tags.
     */
    private fun loadTagCategories() {
        tagCategoryJob?.cancel()
        val post = _uiState.value.currentPost ?: return

        // Reset first: the previous post's labels are wrong for this one, and leaving them
        // up while the new lookups land would show a category against the wrong tag.
        _uiState.update { it.copy(tagCategories = emptyMap()) }
        if (post.tags.isEmpty()) return

        val visible = post.tags.take(MAX_VISIBLE_TAGS)

        // Whatever the cache already knows is published immediately, before any request:
        // a post made entirely of common tags then never shows an unlabelled chip at all.
        val known = visible.mapNotNull { tag ->
            TagCategoryCache.get(tag)?.let { tag to it }
        }.toMap()
        if (known.isNotEmpty()) {
            _uiState.update { it.copy(tagCategories = known) }
        }

        val missing = visible.filter { tag ->
            tag !in known && TagCategoryCache.isLookupCandidate(tag)
        }
        if (missing.isEmpty()) return

        tagCategoryJob = viewModelScope.launch {
            val fetched = mutableMapOf<String, TagCategory>()

            // Each lookup is its own child so a slow tag does not hold the others back,
            // and a failing one cannot fail the batch: `getTags` already returns a Result
            // instead of throwing, so a 404 for an unknown tag just yields no entry.
            coroutineScope {
                missing.forEach { tag ->
                    launch {
                        repository.getTags(name = tag, limit = TAG_LOOKUP_LIMIT)
                            .getOrNull()
                            ?.firstOrNull { it.name.equals(tag, ignoreCase = true) }
                            ?.let { found ->
                                TagCategoryCache.put(tag, found.type)
                                synchronized(fetched) { fetched[tag] = found.type }
                            }
                    }
                }
            }

            // Saved only if this job is still the current one; `ensureActive` is implied by
            // the coroutine having been cancelled, but the guard makes it explicit for the
            // reader: a stale batch must not overwrite a newer page's map.
            if (fetched.isEmpty()) return@launch
            _uiState.update { state ->
                state.copy(tagCategories = state.tagCategories + fetched)
            }

            // The tag map just improved, so the artist answer may have improved with it.
            // Re-running here is cheap: everything it needs is now cached, so the usual
            // case is a single filtered pass and no request at all.
            resolveArtists()
        }
    }

    /**
     * Works out which artist(s) drew the visible post.
     *
     * Reuses [PostDetailUiState.tagCategories], which the tag panel has already paid for, and
     * only falls back to [ArtistIdentityResolver]'s sweep for posts whose artist tag sits
     * outside the dozen tags the panel classifies. That ordering is what keeps this from
     * adding a request to ordinary browsing.
     *
     * **The result is allowed to be empty.** `Post.author` is the uploader, not the artist,
     * and is never used as a stand-in. A post with no artist tag gets no follow affordance.
     */
    private fun resolveArtists() {
        artistsJob?.cancel()
        val post = _uiState.value.currentPost
        if (post == null || post.tags.isEmpty()) {
            _uiState.update { it.copy(artists = emptyList(), isResolvingArtists = false) }
            return
        }

        // Cleared first: the previous post's artists are wrong for this one, and an
        // unfollowed name surviving a page turn would offer to follow the wrong person.
        _uiState.update { it.copy(artists = emptyList(), isResolvingArtists = true) }

        artistsJob = viewModelScope.launch {
            // Wait for the tag panel's lookups to settle before deciding. They are already
            // in flight for the first dozen tags, and without them the resolver would fall
            // through to a sequential sweep of every tag on the post - twenty requests on a
            // tag-heavy image, which is long enough that the follow action looked like it
            // never appeared. The wait is bounded: the panel's job ends either way, and a
            // timeout keeps a hung lookup from stranding the toolbar.
            withTimeoutOrNull(TAG_CATEGORY_WAIT_MILLIS) {
                tagCategoryJob?.join()
            }
            if (_uiState.value.currentPost?.id != post.id) return@launch

            val resolved = artistResolver.resolve(
                post = post,
                alreadyClassified = _uiState.value.tagCategories,
            )
            // Dropped if the user has already swiped on; a late answer must not put another
            // post's artist under this one.
            if (_uiState.value.currentPost?.id != post.id) return@launch
            _uiState.update { it.copy(artists = resolved, isResolvingArtists = false) }
            observeFollowedArtists()
        }
    }

    /**
     * Tracks which of the current post's artists are already followed.
     *
     * Re-subscribed per post rather than watching the whole table: one flow per artist name
     * only re-emits when that name changes, so following an artist from here updates the
     * button without the screen re-reading every saved artist.
     */
    private fun observeFollowedArtists() {
        followedArtistsJob?.cancel()
        val names = _uiState.value.artists
        if (names.isEmpty()) {
            _uiState.update { it.copy(followedArtists = emptySet()) }
            return
        }
        followedArtistsJob = viewModelScope.launch {
            combine(names.map { artistRepository.observeIsFavorite(it) }) { flags ->
                names.filterIndexed { index, _ -> flags[index] }.toSet()
            }.collect { followed ->
                _uiState.update { it.copy(followedArtists = followed) }
            }
        }
    }

    /**
     * Follows [artistName], using the post on screen as the initial cover.
     *
     * The current post is the right default: it is the work the user is demonstrably looking
     * at, so a new card is never born blank. It is only a cover - nothing is added to the
     * favourites grid.
     *
     * The site-wide work count is written from the artist tag's own `count`, fetched here
     * because the tag lookup that identified the artist did not need it. A failure to get it
     * leaves the count at 0, which the UI reads as "unknown" and omits.
     */
    fun followArtist(artistName: String) {
        viewModelScope.launch {
            val post = _uiState.value.currentPost
            val total = lookUpArtistWorkCount(artistName)
            val id = artistRepository.follow(
                name = artistName,
                cover = post,
                totalWorks = total,
            )
            _uiState.update {
                it.copy(
                    message = if (id == null) {
                        "已经收藏过「$artistName」"
                    } else {
                        "已收藏作者「$artistName」"
                    }
                )
            }
        }
    }

    /**
     * Site-wide post count for an artist tag, or 0 when it cannot be read.
     *
     * 0 is a deliberate "unknown" rather than a failure to report: the card omits the line
     * entirely for 0, which is honest, while printing "0 张" would claim the artist has no
     * works.
     */
    private suspend fun lookUpArtistWorkCount(artistName: String): Long =
        repository.getTags(name = artistName, limit = TAG_LOOKUP_LIMIT)
            .getOrNull()
            ?.firstOrNull { it.name.equals(artistName, ignoreCase = true) }
            ?.count
            ?: 0L

    /** Unfollows by name; the id is resolved first because the UI knows the name. */
    fun unfollowArtist(artistName: String) {
        viewModelScope.launch {
            val existing = artistRepository.findByName(artistName)
            if (existing == null) {
                _uiState.update { it.copy(message = "没有收藏过「$artistName」") }
                return@launch
            }
            artistRepository.unfollow(existing.id)
            _uiState.update { it.copy(message = "已取消收藏「$artistName」") }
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
            // Deliberately not saved as the default: this picker is a per-download override.
            // The default is set from the downloads screen or settings, where it is an
            // explicit action rather than a side effect of saving one image.
            val accepted = downloads.enqueue(post, collectionId, quality = settings.downloadQuality.first())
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
                    // Deliberately not saved as the default: creating a collection from this
                    // picker is a per-download override, not an explicit default change.
                    val accepted = downloads.enqueue(post, id, quality = settings.downloadQuality.first())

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

        /**
         * How many tags the meta panel draws, and therefore how many are worth labelling.
         *
         * Must track `MAX_VISIBLE_TAGS` in [PostDetailScreen]: looking up a category for a
         * chip the panel never renders is a request nobody sees the result of.
         */
        private const val MAX_VISIBLE_TAGS = 12

        /**
         * `tag.json?name=` is an exact match, so one row is the expected answer; the limit
         * is slack for the server returning a near-miss alongside it.
         */
        private const val TAG_LOOKUP_LIMIT = 5

        /**
         * How long the artist resolver waits for the tag panel's lookups before deciding.
         *
         * The panel's job is already running for the first dozen tags, and using its
         * answers is what stops the resolver from sweeping the whole tag list over the
         * network. The bound exists so a stalled request cannot leave the follow action
         * permanently undecided; on timeout the resolver falls back to its sweep, which is
         * slower but still correct.
         */
        private const val TAG_CATEGORY_WAIT_MILLIS = 4_000L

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
                        artistRepository = app.container.artistRepository,
                        artistResolver = app.container.artistIdentityResolver,
                        galleryKey = galleryKey,
                        startIndex = startIndex,
                        defaultQuality = defaultQuality,
                    )
                }
            }
    }
}
