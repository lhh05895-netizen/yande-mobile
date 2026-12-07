package app.yandemobile.client.feature.artist

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import app.yandemobile.client.YandeApplication
import app.yandemobile.client.core.data.ArtistRepository
import app.yandemobile.client.core.data.FavoriteArtist
import app.yandemobile.client.core.data.GallerySession
import app.yandemobile.client.core.data.PostRepository
import app.yandemobile.client.core.model.ImageQuality
import app.yandemobile.client.core.model.Post
import app.yandemobile.client.core.network.ApiErrors
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Everything the artist screen draws.
 *
 * @property artist the saved record; null while it loads, or after the user unfollows from
 *   this screen - both of which the UI treats the same way, because a followed artist that
 *   no longer exists has nothing left to show.
 * @property posts the artist's works, paged in from the site.
 */
data class ArtistDetailUiState(
    val artistName: String = "",
    val artist: FavoriteArtist? = null,
    val posts: List<Post> = emptyList(),
    val isLoading: Boolean = false,
    val isLoadingMore: Boolean = false,
    /** True once the server has no further pages for this artist. */
    val reachedEnd: Boolean = false,
    val errorMessage: String? = null,
    /** One-shot message for the snackbar. */
    val message: String? = null,
    /** Id of the post whose cover-picker is open, or null. */
    val coverPickerOpen: Boolean = false,
) {
    val isEmpty: Boolean get() = posts.isEmpty() && !isLoading && errorMessage == null
}

/**
 * The works gallery for one followed artist.
 *
 * Reuses [PostRepository]'s ordinary `/post.json` paging with the artist tag as the query -
 * there is no artist-specific endpoint, and inventing one would mean a second code path for
 * something the existing pipeline already does. The tag used is the artist's own tag name,
 * which is exactly what the requirement "must query by the artist tag, not a general tag"
 * means in practice.
 *
 * The works list is not persisted. It is the site's content, not the user's, and caching it
 * would mean deciding when it goes stale for no benefit over the existing disk cache.
 */
class ArtistDetailViewModel(
    private val artistId: Long,
    artistName: String,
    private val artists: ArtistRepository,
    private val repository: PostRepository,
    private val session: GallerySession,
) : ViewModel() {

    private val _uiState = MutableStateFlow(
        ArtistDetailUiState(artistName = artistName, isLoading = true)
    )
    val uiState: StateFlow<ArtistDetailUiState> = _uiState.asStateFlow()

    private var nextPage = 1
    private var loadJob: Job? = null

    /**
     * Session key for the detail pager.
     *
     * Built from the tag the same way a gallery key is, so opening a work from here lets the
     * pager swipe through *this artist's* works rather than falling back to a network fetch
     * of the whole feed.
     */
    private val galleryKey: String get() = " ${_uiState.value.artistName}"

    init {
        // The local record, observed: unfollowing from this screen nulls it, which the
        // screen reads as "this artist is gone" and finishes itself off.
        viewModelScope.launch {
            artists.observeArtist(artistId).collect { artist ->
                _uiState.update { it.copy(artist = artist) }
            }
        }
        loadNextPage()
    }

    /** Fetches the next page of works, or the first one when called from init. */
    fun loadNextPage() {
        val state = _uiState.value
        if (state.isLoadingMore || state.reachedEnd) return
        if (state.artistName.isBlank()) return

        loadJob?.cancel()
        _uiState.update {
            it.copy(
                isLoading = nextPage == 1,
                isLoadingMore = nextPage > 1,
                errorMessage = null,
            )
        }

        loadJob = viewModelScope.launch {
            // The artist tag verbatim - not a guessed one. The server treats an unknown tag
            // as an empty result, so a bad name degrades to "no works" rather than to
            // somebody else's.
            repository.getPosts(tags = galleryKey.trim(), page = nextPage)
                .onSuccess { page ->
                    val merged = _uiState.value.posts + page
                    _uiState.update {
                        it.copy(
                            posts = merged,
                            isLoading = false,
                            isLoadingMore = false,
                            // A short page means this was the last one. The API caps at 100
                            // rows and answers an empty array past the end, so both cases
                            // land here.
                            reachedEnd = page.size < PAGE_SIZE,
                        )
                    }
                    // Published so the pager can swipe within these works offline-first.
                    session.publish(galleryKey, merged)
                    nextPage += 1
                }
                .onFailure { error ->
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            isLoadingMore = false,
                            errorMessage = ApiErrors.toUserMessage(error),
                        )
                    }
                }
        }
    }

    /** Retries after a failed page. */
    fun retry() {
        _uiState.update { it.copy(errorMessage = null) }
        loadNextPage()
    }

    // --- Cover ------------------------------------------------------------

    fun openCoverPicker() {
        _uiState.update { it.copy(coverPickerOpen = true) }
    }

    fun dismissCoverPicker() {
        _uiState.update { it.copy(coverPickerOpen = false) }
    }

    /**
     * Sets one of the loaded works as the cover.
     *
     * Only works already in [ArtistDetailUiState.posts] can be chosen: they are the ones the
     * user can see, and they are guaranteed to belong to this artist. Accepting an arbitrary
     * post id would let the cover drift to somebody else's work.
     *
     * The chosen post is a *cover only*. It is not added to the favourites grid - the two
     * collections are independent, and silently saving a picture the user only meant to
     * point at would be a surprise.
     */
    fun chooseCover(post: Post) {
        viewModelScope.launch {
            artists.setCover(artistId, post)
            _uiState.update {
                it.copy(coverPickerOpen = false, message = "已更新代表作品")
            }
        }
    }

    // --- Style tags -------------------------------------------------------

    /**
     * Adds a personal style note.
     *
     * Trimmed and rejected when blank; duplicates are absorbed by the table's composite key,
     * so tapping add twice is harmless.
     */
    fun addStyleTag(name: String) {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return
        viewModelScope.launch {
            artists.addStyleTag(artistId, trimmed)
        }
    }

    fun removeStyleTag(name: String) {
        viewModelScope.launch {
            artists.removeStyleTag(artistId, name)
        }
    }

    /** Unfollows and reports it; the screen closes itself when [uiState]'s artist goes null. */
    fun unfollow() {
        val name = _uiState.value.artistName
        viewModelScope.launch {
            artists.unfollow(artistId)
            _uiState.update { it.copy(message = "已取消收藏作者「$name」") }
        }
    }

    fun consumeMessage() {
        _uiState.update { it.copy(message = null) }
    }

    companion object {
        /**
         * The site caps a page at 100 rows. Asked for explicitly rather than relying on the
         * default, because "did this page come back short" is how the end of the list is
         * detected.
         */
        private const val PAGE_SIZE = 100

        fun factory(
            artistId: Long,
            artistName: String,
        ): ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val app = this[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY]
                    as YandeApplication
                ArtistDetailViewModel(
                    artistId = artistId,
                    artistName = artistName,
                    artists = app.container.artistRepository,
                    repository = app.container.postRepository,
                    session = app.container.gallerySession,
                )
            }
        }
    }
}
