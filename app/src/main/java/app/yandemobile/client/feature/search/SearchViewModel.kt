package app.yandemobile.client.feature.search

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import app.yandemobile.client.YandeApplication
import app.yandemobile.client.core.data.PostRepository
import app.yandemobile.client.core.data.SearchHistoryRepository
import app.yandemobile.client.core.model.Tag
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class SearchUiState(
    /** Text in the field, including any half-typed tag. */
    val input: String = "",
    /** Committed tag chips. */
    val tags: List<String> = emptyList(),
    /** Autocomplete results for the fragment being typed. */
    val suggestions: List<Tag> = emptyList(),
    val isSuggesting: Boolean = false,
    val recentSearches: List<String> = emptyList(),
) {
    /**
     * The fragment currently being typed: everything after the last space.
     * Empty when the input ends in a space, meaning a new tag is about to start.
     */
    val activeToken: String
        get() = input.substringAfterLast(' ')

    /** Committed chips plus whatever is still in the field. */
    val effectiveQuery: String
        get() = buildList {
            addAll(tags)
            input.trim().takeIf { it.isNotEmpty() }?.let(::add)
        }.joinToString(" ")

    val canSearch: Boolean
        get() = effectiveQuery.isNotBlank()
}

/**
 * Backs the search screen.
 *
 * Tag completion is debounced and cancelled on every keystroke: yande.re throttles clients
 * that fire a request per character, and the list is unusable until the user pauses anyway.
 */
class SearchViewModel(
    private val postRepository: PostRepository,
    private val history: SearchHistoryRepository,
) : ViewModel() {

    private val _uiState = MutableStateFlow(SearchUiState())
    val uiState: StateFlow<SearchUiState> = _uiState.asStateFlow()

    private var suggestJob: Job? = null

    init {
        viewModelScope.launch {
            history.observeRecent.collect { recent ->
                _uiState.update { it.copy(recentSearches = recent) }
            }
        }
    }

    fun onInputChange(value: String) {
        _uiState.update { it.copy(input = value) }

        val token = value.substringAfterLast(' ')

        // Two characters is where the tag list becomes meaningfully narrow while still
        // answering fast; one character matches thousands of rows.
        if (token.length < MIN_SUGGEST_LENGTH) {
            suggestJob?.cancel()
            _uiState.update { it.copy(suggestions = emptyList(), isSuggesting = false) }
            return
        }

        suggestJob?.cancel()
        suggestJob = viewModelScope.launch {
            _uiState.update { it.copy(isSuggesting = true) }

            // Debounce: restarting the job on every keystroke means only a pause reaches
            // the network.
            delay(SUGGEST_DEBOUNCE_MS)

            // `name_pattern` is silently ignored by yande.re (it returns the whole tag
            // list sorted by count), whereas `name` performs the substring match the
            // autocomplete needs. The `*` form is kept off deliberately: the server
            // rejects it here too.
            postRepository.getTags(namePattern = null, name = token, limit = SUGGEST_LIMIT)
                .onSuccess { tags ->
                    _uiState.update { it.copy(suggestions = tags, isSuggesting = false) }
                }
                .onFailure {
                    _uiState.update { it.copy(suggestions = emptyList(), isSuggesting = false) }
                }
        }
    }

    /** Turns the active token into a committed chip. */
    fun commitActiveToken() {
        val token = _uiState.value.activeToken.trim()
        if (token.isEmpty()) return
        addTag(token)
    }

    fun addTag(tag: String) {
        val normalised = tag.trim()
        if (normalised.isEmpty()) return

        _uiState.update { state ->
            if (state.tags.contains(normalised)) {
                state.copy(input = "", suggestions = emptyList())
            } else {
                state.copy(
                    tags = state.tags + normalised,
                    input = "",
                    suggestions = emptyList(),
                )
            }
        }
    }

    fun removeTag(tag: String) {
        _uiState.update { it.copy(tags = it.tags - tag) }
    }

    fun clearAll() {
        suggestJob?.cancel()
        _uiState.update { SearchUiState(recentSearches = it.recentSearches) }
    }

    /** Uses a previous search verbatim, replacing the current chips. */
    fun applyRecent(expression: String) {
        _uiState.update {
            it.copy(
                tags = expression.split(' ').filter { tag -> tag.isNotBlank() },
                input = "",
                suggestions = emptyList(),
            )
        }
    }

    /**
     * Records the search and returns the expression to open.
     *
     * Recording happens here rather than in the gallery, so history only reflects searches
     * the user explicitly ran instead of every gallery that happened to be browsed.
     */
    fun onSearchConfirmed(): String? {
        val query = _uiState.value.effectiveQuery
        if (query.isBlank()) return null
        viewModelScope.launch { history.record(query) }
        return query
    }

    fun removeRecent(expression: String) {
        viewModelScope.launch { history.remove(expression) }
    }

    companion object {
        private const val SUGGEST_DEBOUNCE_MS = 300L
        private const val MIN_SUGGEST_LENGTH = 2
        private const val SUGGEST_LIMIT = 12

        fun factory(): ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val app = this[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY]
                    as YandeApplication
                SearchViewModel(
                    postRepository = app.container.postRepository,
                    history = app.container.searchHistoryRepository,
                )
            }
        }
    }
}
