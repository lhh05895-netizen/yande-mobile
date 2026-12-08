package app.yandemobile.client.feature.favorite

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import app.yandemobile.client.YandeApplication
import app.yandemobile.client.core.data.FavoriteFolder
import app.yandemobile.client.core.data.FavoriteDownloadGate
import app.yandemobile.client.core.data.ArtistRepository
import app.yandemobile.client.core.data.FavoriteArtist
import app.yandemobile.client.core.data.FavoriteRepository
import app.yandemobile.client.core.data.DownloadCollection
import app.yandemobile.client.core.data.DownloadCollectionRepository
import app.yandemobile.client.core.data.DownloadRepository
import app.yandemobile.client.core.data.GallerySession
import app.yandemobile.client.core.data.PostRepository
import app.yandemobile.client.core.data.SettingsRepository
import app.yandemobile.client.core.database.entity.FavoriteFolderEntity
import app.yandemobile.client.core.model.Post
import app.yandemobile.client.feature.gallery.QuickActionState
import app.yandemobile.client.ui.components.PagerUiState
import app.yandemobile.client.ui.components.pageCountOf
import app.yandemobile.client.ui.components.pageOfIndex
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class FavoriteUiState(
    /** Everything the user has favourited, newest first. */
    val allPosts: List<Post> = emptyList(),
    /** Which tab is showing. Purely a view concern; neither list affects the other. */
    val category: FavoriteCategory = FavoriteCategory.PICTURES,
    /** Saved artists, newest first, each with its style notes attached. */
    val artists: List<FavoriteArtist> = emptyList(),
    val folders: List<FavoriteFolder> = emptyList(),
    /** Selected folder; the default one is pre-selected. */
    val selectedFolderId: Long = FavoriteFolderEntity.DEFAULT_FOLDER_ID,
    /** Folder membership by post id, so the grid can filter without another query. */
    val folderByPost: Map<Long, Long> = emptyMap(),
    val query: String = "",
    val isLoading: Boolean = true,
    /** One-shot message for the snackbar. */
    val message: String? = null,
    /** Download flags for the grid's quick action. */
    val quickActions: QuickActionState = QuickActionState(),
    /** Destinations offered by a long press on a tile's download button. */
    val downloadCollections: List<DownloadCollection> = emptyList(),
    /** Pre-ticked row in the collection picker. */
    val downloadCollectionId: Long = 0L,
    /** Folder a plain heart tap files into; starred in the folder strip. */
    val defaultFolderId: Long = FavoriteFolderEntity.DEFAULT_FOLDER_ID,
) {
    /**
     * What the grid actually shows: the selected folder, then the search.
     *
     * Computed once per state rather than in a getter. The screen reads this list several
     * times per composition (the grid, the index map, the empty-state checks, the pager),
     * so a getter meant re-running the same filter and tag scan four or five times on every
     * recomposition — which is where a large collection spent its scroll budget.
     *
     * Both filters run in memory. A user's collection fits comfortably in RAM, and pushing
     * either to SQL would mean re-querying on every keystroke and tab switch.
     */
    val posts: List<Post> = run {
        val inFolder = if (selectedFolderId == FavoriteFolderEntity.DEFAULT_FOLDER_ID) {
            allPosts
        } else {
            allPosts.filter { folderByPost[it.id] == selectedFolderId }
        }

        if (query.isBlank()) {
            inFolder
        } else {
            val needle = query.trim()
            // Search runs over the tags the favourite snapshot kept, which is what a user
            // types when looking for a saved image again.
            inFolder.filter { post ->
                post.tags.any { it.contains(needle, ignoreCase = true) }
            }
        }
    }

    val isEmpty: Boolean get() = allPosts.isEmpty() && !isLoading

    /**
     * Count shown on the artist tab.
     *
     * Held separately from [artists] so the tab label does not depend on the grid having
     * been built yet - the two arrive from the same query but the tab renders immediately.
     */
    val artistCount: Int get() = artists.size

    /** True when the artist side has nothing to show. */
    val isArtistEmpty: Boolean get() = artists.isEmpty() && !isLoading

    /** True when the selected folder holds nothing but collections exist elsewhere. */
    val isFolderEmpty: Boolean
        get() = allPosts.isNotEmpty() && posts.isEmpty() && query.isBlank()

    /** True when a search is active but nothing matched. */
    val isNoMatch: Boolean
        get() = query.isNotBlank() && posts.isEmpty() && allPosts.isNotEmpty()

    /**
     * Total pages the visible list occupies.
     *
     * Derived from the list itself - favourites live in Room, so there is no server page
     * concept and no count to ask for. Rounds up, so a partial final page still counts as a
     * page and can be jumped to.
     */
    val totalPages: Int get() = pageCountOf(posts.size)

    /**
     * Pager snapshot for the bar.
     *
     * @param visibleIndex first item currently on screen, which the screen supplies from
     *   its grid state so the number tracks free scrolling instead of only changing when a
     *   pager button is pressed.
     */
    fun pagerState(visibleIndex: Int): PagerUiState {
        val page = pageOfIndex(visibleIndex)
        return PagerUiState(
            currentPage = page,
            totalPages = totalPages,
            hasPrevious = page > 1,
            hasNext = page < totalPages,
            // Favourites are entirely local, so everything is already loaded and the last
            // page of the collection is the last page of the list.
            lastLoadedPage = totalPages,
        )
    }
}

/**
 * Backs the favourites screen.
 *
 * Folder membership is fetched once as a lookup rather than joined per row: the grid needs
 * to answer "is this post in the selected folder" for every tile, and a map turns that into
 * a constant-time check.
 */
class FavoriteViewModel(
    private val repository: FavoriteRepository,
    private val artists: ArtistRepository,
    private val gate: FavoriteDownloadGate,
    private val downloads: DownloadRepository,
    private val session: GallerySession,
    private val settings: SettingsRepository,
    private val collections: DownloadCollectionRepository,
    private val posts: PostRepository,
) : ViewModel() {

    private val query = MutableStateFlow("")
    private val selectedFolder = MutableStateFlow(FavoriteFolderEntity.DEFAULT_FOLDER_ID)
    private val message = MutableStateFlow<String?>(null)
    private val quickActions = MutableStateFlow(QuickActionState())

    /**
     * Which tab is showing.
     *
     * A plain StateFlow rather than something inside the big combine: it changes only when
     * the user taps a tab, and folding it into the flow graph would make every favourite
     * emission rebuild the artist list's copy of the state as a side effect.
     */
    private val category = MutableStateFlow(FavoriteCategory.PICTURES)

    fun selectCategory(next: FavoriteCategory) {
        category.value = next
    }

    val uiState: StateFlow<FavoriteUiState> = combine(
        repository.observeFolderedFavorites(),
        repository.observeFolders(),
        query,
        selectedFolder,
        message,
    ) { foldered, folders, currentQuery, folderId, msg ->
        FavoriteUiState(
            allPosts = foldered.map { it.post },
            folders = folders,
            selectedFolderId = folderId,
            folderByPost = foldered.associate { it.post.id to it.folderId },
            query = currentQuery,
            isLoading = false,
            message = msg,
        )
    }.combine(quickActions) { state, actions ->
        // Folded in as a separate combine because Kotlin's typed combine overloads stop at
        // five flows, and this is the sixth source.
        state.copy(quickActions = actions)
    }.combine(artists.artists) { state, saved ->
        state.copy(artists = saved)
    }.combine(category) { state, current ->
        state.copy(category = current)
    }.combine(collections.observeCollections()) { state, all ->
        state.copy(downloadCollections = all)
    }.combine(settings.favoriteFolder) { state, id ->
        // Validated against the live list: a folder deleted on this screen leaves a
        // dangling id behind, and the built-in bucket beats a destination that is gone.
        val resolved = state.folders.firstOrNull { it.id == id }?.id
            ?: FavoriteFolderEntity.DEFAULT_FOLDER_ID
        state.copy(defaultFolderId = resolved)
    }.combine(settings.downloadCollection) { state, id ->
        // Validate against the live list, so a collection deleted elsewhere does not leave
        // the picker ticking a row that no longer exists.
        val resolved = state.downloadCollections.firstOrNull { it.id == id }?.id ?: 0L
        state.copy(downloadCollectionId = resolved)
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
        initialValue = FavoriteUiState(),
    )

    init {
        // Publish the unfiltered list so the detail pager can swipe through favourites
        // itself instead of falling back to a network fetch for purely local content.
        //
        // Driven from the grid's own state rather than from a second repository
        // subscription: both read the same rows, and two collectors would each hold their
        // own copy of every mapped Post for as long as the screen is alive.
        viewModelScope.launch {
            uiState
                .map { it.allPosts }
                .distinctUntilChanged()
                .collect { posts -> session.publish(FAVORITES_KEY, posts) }
        }

        // Download flags for the tile shortcut; favourite state is not needed because every
        // tile here is already a favourite.
        //
        // Flags only, not full rows: the queue writes progress ~20 times per file and a
        // `SELECT *` re-emits the whole table each time. The projection omits progress, so
        // those ticks produce an identical list and never reach this collector. See
        // DownloadRepository.observeDownloadFlags for the query and QuickActionState for the
        // reason the flags are cached on this screen at all.
        viewModelScope.launch {
            downloads.observeDownloadFlags().collect { flags ->
                val next = QuickActionState.downloadsOnly(flags)
                if (next != quickActions.value) {
                    quickActions.value = next
                }
            }
        }

        // Re-check followed artists for new works whenever the artist tab is opened (and on
        // first build of this screen, if that tab is already the one showing).
        //
        // Driven by [category] rather than by the screen calling in: the tab is the trigger,
        // and the ViewModel is the only thing that knows it changed. `distinctUntilChanged`
        // then keeps a tab that is switched away from and back to from re-running the sweep,
        // which is what stops it hammering the site.
        viewModelScope.launch {
            combine(category, settings.checkArtistUpdates) { tab, enabled ->
                tab == FavoriteCategory.ARTISTS && enabled
            }
                .distinctUntilChanged()
                .collect { shouldCheck -> if (shouldCheck) refreshArtistUpdates() }
        }
    }

    /**
     * Asks the site for each followed artist's current work count.
     *
     * Runs one request per artist, sequentially. Both halves of that are deliberate:
     *
     * * **Per artist, because there is no bulk endpoint.** yande.re's `/tag.json` answers
     *   for one tag at a time, and the artist's tag name *is* its identity here, so there is
     *   nothing to batch.
     * * **Sequentially, because this is a background nicety.** Firing eighty of them at once
     *   would burst the connection pool shared with whatever the user is actually looking at,
     *   and the site would see a spike from one client. One at a time costs a few seconds and
     *   is invisible; the badge simply appears when its turn comes.
     *
     * The snapshot is taken once at the start, not re-read per artist: an artist followed
     * while the sweep is running is already "seen" (see [ArtistRepository.follow]) and needs
     * no badge anyway.
     */
    private suspend fun refreshArtistUpdates() {
        val followed = uiState.value.artists
        if (followed.isEmpty()) return

        for (artist in followed) {
            if (artist.name.isBlank()) continue

            val current = posts.getTags(name = artist.name.trim(), limit = ARTIST_LOOKUP_LIMIT)
                .getOrNull()
                ?.firstOrNull { it.name.equals(artist.name.trim(), ignoreCase = true) }
                ?.count

            // A failed or empty lookup leaves the stored figure alone. Writing 0 on a
            // network error would wipe the count and, worse, make the badge comparison
            // meaningless until the next successful check.
            if (current == null) continue

            when {
                // Never recorded (a row saved before this column existed): adopt today's
                // count as the baseline and show nothing. Without this the first sweep after
                // an upgrade would light up every single artist.
                artist.lastSeenWorks == 0L -> artists.markSeen(artist.id, current)

                // Only write when it actually moved, so an unchanged artist is not a
                // database write every time the tab is opened.
                current != artist.totalWorks -> artists.setTotalWorks(artist.id, current)
            }
        }
    }

    /**
     * Quick download from a favourite tile.
     *
     * Destination comes from settings at tap time so a change made elsewhere applies
     * immediately, without this ViewModel caching a stale id.
     */
    fun download(post: Post) {
        viewModelScope.launch {
            // Two separate reads rather than combine(): both settings are one-shot snapshots
            // taken at tap time, and a combine() would add a suspension point that outlives
            // the single frame this is meant to occupy.
            val collectionId = settings.downloadCollection.first()
            val quality = settings.downloadQuality.first()
            downloads.enqueue(post, collectionId, quality = quality)
        }
    }

    /** Quick download into an explicitly chosen collection, from the long-press picker. */
    fun downloadInto(post: Post, collectionId: Long) {
        viewModelScope.launch {
            // Deliberately not saved as the default: this picker is a per-download override.
            // The default is set from the favorites/downloads screen or settings, where it is
            // an explicit action rather than a side effect of saving one post.
            val accepted = downloads.enqueue(post, collectionId, quality = settings.downloadQuality.first())
            if (!accepted && downloads.isDownloaded(post.id)) {
                // Already on disk: re-file rather than write a second copy.
                downloads.moveToCollection(post.id, collectionId)
            }
        }
    }

    /** Creates a download collection and enqueues this post into it. */
    fun createCollectionAndDownload(post: Post, name: String) {
        viewModelScope.launch {
            collections.createCollection(name).onSuccess { id ->
                // Deliberately not saved as the default: creating a collection from this
                // picker is a per-download override, not an explicit default change.
                val accepted = downloads.enqueue(post, id, quality = settings.downloadQuality.first())
                if (!accepted && downloads.isDownloaded(post.id)) {
                    downloads.moveToCollection(post.id, id)
                }
            }
        }
    }

    /** Makes [id] the folder a plain heart tap saves into. */
    fun setDefaultFolder(id: Long) {
        viewModelScope.launch {
            settings.setFavoriteFolder(id)
            message.value = "已设为默认收藏夹"
        }
    }

    fun onQueryChange(value: String) {
        query.value = value
    }

    fun selectFolder(id: Long) {
        selectedFolder.value = id
    }

    /**
     * Removes a favourite.
     *
     * Un-favouriting is always allowed, whatever the download state, so it goes straight to
     * the gate's delete rather than through the toggle: the tile on this screen is a filled
     * heart, and the gesture means "remove" without exception.
     */
    fun remove(post: Post) {
        viewModelScope.launch { gate.unfavorite(post) }
    }

    fun createFolder(name: String) {
        viewModelScope.launch {
            repository.createFolder(name)
                .onSuccess { id ->
                    // Switch to the folder just created. Leaving the selection behind made
                    // the new folder look like it had not been created: the strip scrolled
                    // it off screen and the grid stayed on "全部收藏".
                    selectedFolder.value = id
                    message.value = "已创建「${name.trim()}」"
                }
                .onFailure { message.value = it.message ?: "创建失败" }
        }
    }

    fun renameFolder(id: Long, name: String) {
        viewModelScope.launch {
            repository.renameFolder(id, name)
                .onSuccess { message.value = "已重命名" }
                .onFailure { message.value = it.message ?: "重命名失败" }
        }
    }

    fun deleteFolder(id: Long) {
        viewModelScope.launch {
            repository.deleteFolder(id)
                .onSuccess {
                    // Fall back to the default folder so the tab strip does not point at a
                    // folder that no longer exists.
                    if (selectedFolder.value == id) {
                        selectedFolder.value = FavoriteFolderEntity.DEFAULT_FOLDER_ID
                    }
                    message.value = "已删除，其中的收藏已移回全部收藏"
                }
                .onFailure { message.value = it.message ?: "删除失败" }
        }
    }

    fun moveToFolder(postId: Long, folderId: Long) {
        viewModelScope.launch {
            repository.moveToFolder(postId, folderId)
                .onSuccess { message.value = "已移动" }
                .onFailure { message.value = it.message ?: "移动失败" }
        }
    }

    fun consumeMessage() {
        message.value = null
    }

    companion object {
        /**
         * Session key for the favourites gallery.
         *
         * Uses a marker the tag parser can never produce so it cannot collide with a real
         * tag filter. The leading space is not legal in a tag.
         */
        const val FAVORITES_KEY = " @favorites"

        /** Survives a configuration change without tearing down the Room query. */
        private const val STOP_TIMEOUT_MILLIS = 5_000L

        /**
         * `tag.json?name=` is an exact match, so one row is the answer; the limit is slack
         * for the server returning a near-miss alongside it. Same figure the artist screen
         * uses for its own look-up.
         */
        private const val ARTIST_LOOKUP_LIMIT = 5

        fun factory(): ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val app = this[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY]
                    as YandeApplication
                FavoriteViewModel(
                    repository = app.container.favoriteRepository,
                    artists = app.container.artistRepository,
                    gate = app.container.favoriteDownloadGate,
                    downloads = app.container.downloadRepository,
                    session = app.container.gallerySession,
                    settings = app.container.settingsRepository,
                    collections = app.container.downloadCollectionRepository,
            posts = app.container.postRepository,
                )
            }
        }
    }
}
