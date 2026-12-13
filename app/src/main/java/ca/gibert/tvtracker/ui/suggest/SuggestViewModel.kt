package ca.gibert.tvtracker.ui.suggest

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import ca.gibert.tvtracker.data.AppContainer
import ca.gibert.tvtracker.data.HiddenShowStore
import ca.gibert.tvtracker.data.NetworkOverrideStore
import ca.gibert.tvtracker.data.RuntimeFilter
import ca.gibert.tvtracker.data.Show
import ca.gibert.tvtracker.data.TraktRepository
import ca.gibert.tvtracker.data.rankSuggestions
import ca.gibert.tvtracker.data.withNetworkOverride
import ca.gibert.tvtracker.util.friendlyError
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class SuggestUiState(
    /** Every watchlist show, unranked; [visible] applies the filter. */
    val shows: List<Show> = emptyList(),
    val filter: RuntimeFilter = RuntimeFilter.ALL,
    val isLoading: Boolean = true,
    val isRefreshing: Boolean = false,
    val errorMessage: String? = null,
    val showingCached: Boolean = false,
    val lastUpdated: Long? = null,
    val hiddenIds: Set<Int> = emptySet(),
    val networkOverrides: Map<Int, String> = emptyMap(),
) {
    val visible: List<Show>
        get() = rankSuggestions(shows, filter, hiddenIds)
            .map { it.withNetworkOverride(networkOverrides) }
}

class SuggestViewModel(
    private val repository: TraktRepository,
    private val hiddenShows: HiddenShowStore,
    private val networkOverrides: NetworkOverrideStore,
) : ViewModel() {

    private val _state = MutableStateFlow(SuggestUiState())
    val state: StateFlow<SuggestUiState> = _state.asStateFlow()

    private val _messages = Channel<String>(Channel.BUFFERED)
    val messages = _messages.receiveAsFlow()

    private var loadJob: Job? = null
    private var appliedMutationVersion = 0L

    init {
        load(initial = true)
    }

    fun refresh() = load(initial = false, userInitiated = true)

    fun setFilter(filter: RuntimeFilter) {
        _state.update { it.copy(filter = filter) }
    }

    fun onResume() {
        viewModelScope.launch { syncLocalPrefs() }
        if (_state.value.isLoading || _state.value.isRefreshing) return

        // Adding a show from search changes the watchlist.
        val hasLocalMutation = repository.mutationVersion != appliedMutationVersion
        if (!hasLocalMutation && isFresh(_state.value.lastUpdated)) return

        load(initial = false)
    }

    private suspend fun syncLocalPrefs() {
        val hidden = hiddenShows.readIds()
        val overrides = networkOverrides.readMap()
        _state.update { it.copy(hiddenIds = hidden, networkOverrides = overrides) }
    }

    private fun load(initial: Boolean, userInitiated: Boolean = false) {
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            syncLocalPrefs()
            val mutationVersionAtStart = repository.mutationVersion

            if (initial) {
                repository.cachedSuggestions()?.let { cached ->
                    _state.update {
                        it.copy(
                            shows = cached.shows,
                            lastUpdated = cached.fetchedAt,
                            isLoading = false,
                            showingCached = true,
                        )
                    }
                }
            }

            _state.update {
                it.copy(
                    isLoading = it.shows.isEmpty(),
                    isRefreshing = it.shows.isNotEmpty(),
                    errorMessage = null,
                )
            }

            try {
                val snapshot = repository.refreshSuggestions()
                appliedMutationVersion = mutationVersionAtStart
                _state.update {
                    it.copy(
                        shows = snapshot.shows,
                        lastUpdated = snapshot.fetchedAt,
                        isLoading = false,
                        isRefreshing = false,
                        showingCached = false,
                        errorMessage = null,
                    )
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                val message = friendlyError(error)
                val hasShows = _state.value.shows.isNotEmpty()
                _state.update {
                    it.copy(
                        isLoading = false,
                        isRefreshing = false,
                        errorMessage = if (hasShows) null else message,
                        showingCached = hasShows,
                    )
                }
                if (userInitiated && hasShows) _messages.send(message)
            }
        }
    }

    private fun isFresh(lastUpdated: Long?): Boolean =
        lastUpdated != null &&
            System.currentTimeMillis() - lastUpdated < AUTO_REFRESH_INTERVAL_MS

    companion object {
        private const val AUTO_REFRESH_INTERVAL_MS = 30 * 60 * 1000L

        fun factory(container: AppContainer): ViewModelProvider.Factory = viewModelFactory {
            initializer {
                SuggestViewModel(
                    repository = container.traktRepository,
                    hiddenShows = container.hiddenShowStore,
                    networkOverrides = container.networkOverrideStore,
                )
            }
        }
    }
}
