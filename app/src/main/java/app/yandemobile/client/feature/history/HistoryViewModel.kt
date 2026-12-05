package app.yandemobile.client.feature.history

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import app.yandemobile.client.YandeApplication
import app.yandemobile.client.core.data.DownloadRepository
import app.yandemobile.client.core.data.FavoriteRepository
import app.yandemobile.client.core.data.HistoryRepository
import app.yandemobile.client.core.model.Post
import app.yandemobile.client.feature.gallery.QuickActionState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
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
    private val downloads: DownloadRepository,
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
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
        initialValue = HistoryUiState(),
    )

    init {
        // Favourite and download flags for the tile shortcuts.
        viewModelScope.launch {
            favorites.observeFavoriteIds().collect { ids ->
                quickActions.update { it.copy(favoriteIds = ids) }
            }
        }
        viewModelScope.launch {
            downloads.observeDownloads().collect { rows ->
                quickActions.update {
                    it.copy(downloads = QuickActionState.ofDownloads(rows))
                }
            }
        }
    }

    fun toggleFavorite(post: Post) {
        viewModelScope.launch { favorites.toggle(post) }
    }

    fun download(post: Post) {
        viewModelScope.launch { downloads.enqueue(post) }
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

        fun factory(): ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val app = this[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY]
                    as YandeApplication
                HistoryViewModel(
                    repository = app.container.historyRepository,
                    favorites = app.container.favoriteRepository,
                    downloads = app.container.downloadRepository,
                )
            }
        }
    }
}
