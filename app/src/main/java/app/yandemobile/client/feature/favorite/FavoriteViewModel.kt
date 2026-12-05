package app.yandemobile.client.feature.favorite

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import app.yandemobile.client.YandeApplication
import app.yandemobile.client.core.data.FavoriteFolder
import app.yandemobile.client.core.data.FavoriteRepository
import app.yandemobile.client.core.data.DownloadRepository
import app.yandemobile.client.core.data.GallerySession
import app.yandemobile.client.core.database.entity.FavoriteFolderEntity
import app.yandemobile.client.core.model.Post
import app.yandemobile.client.feature.gallery.QuickActionState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class FavoriteUiState(
    /** Everything the user has favourited, newest first. */
    val allPosts: List<Post> = emptyList(),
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
) {
    /**
     * What the grid actually shows: the selected folder, then the search.
     *
     * Both filters run in memory. A user's collection fits comfortably in RAM, and pushing
     * either to SQL would mean re-querying on every keystroke and tab switch.
     */
    val posts: List<Post>
        get() {
            val inFolder = if (selectedFolderId == FavoriteFolderEntity.DEFAULT_FOLDER_ID) {
                allPosts
            } else {
                allPosts.filter { folderByPost[it.id] == selectedFolderId }
            }

            if (query.isBlank()) return inFolder

            val needle = query.trim()
            // Search runs over the tags the favourite snapshot kept, which is what a user
            // types when looking for a saved image again.
            return inFolder.filter { post ->
                post.tags.any { it.contains(needle, ignoreCase = true) }
            }
        }

    val isEmpty: Boolean get() = allPosts.isEmpty() && !isLoading

    /** True when the selected folder holds nothing but collections exist elsewhere. */
    val isFolderEmpty: Boolean
        get() = allPosts.isNotEmpty() && posts.isEmpty() && query.isBlank()

    /** True when a search is active but nothing matched. */
    val isNoMatch: Boolean
        get() = query.isNotBlank() && posts.isEmpty() && allPosts.isNotEmpty()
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
    private val downloads: DownloadRepository,
    private val session: GallerySession,
) : ViewModel() {

    private val query = MutableStateFlow("")
    private val selectedFolder = MutableStateFlow(FavoriteFolderEntity.DEFAULT_FOLDER_ID)
    private val message = MutableStateFlow<String?>(null)
    private val quickActions = MutableStateFlow(QuickActionState())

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
        viewModelScope.launch {
            downloads.observeDownloads().collect { rows ->
                // Only republish when a flag actually changed. The downloads table has no
                // cap and its flow re-emits the whole table, so an unconditional write here
                // would recompose the grid on unrelated progress ticks.
                val next = QuickActionState.downloadsOnly(rows)
                if (next != quickActions.value) {
                    quickActions.value = next
                }
            }
        }
    }

    /** Quick download from a favourite tile. */
    fun download(post: Post) {
        viewModelScope.launch { downloads.enqueue(post) }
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
     * Uses the existing toggle rather than a dedicated delete: the repository already owns
     * the insert/delete decision, and duplicating it here would let the two drift apart.
     */
    fun remove(post: Post) {
        viewModelScope.launch { repository.toggle(post) }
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

        fun factory(): ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val app = this[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY]
                    as YandeApplication
                FavoriteViewModel(
                    repository = app.container.favoriteRepository,
                    downloads = app.container.downloadRepository,
                    session = app.container.gallerySession,
                )
            }
        }
    }
}
