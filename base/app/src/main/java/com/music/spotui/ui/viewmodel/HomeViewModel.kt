package com.music.spotui.ui.viewmodel

import com.music.spotui.di.Graph
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.music.spotui.data.api.Response
import com.music.spotui.data.entity.HomeFeedModel
import com.music.spotui.ui.repository.AppRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.launch

class HomeViewModel constructor(private val repository: AppRepository = Graph.repository)  : ViewModel() {

    private val _home : MutableStateFlow<Response<HomeFeedModel>> = MutableStateFlow(Response.Loading())
    val home : StateFlow<Response<HomeFeedModel>> = _home

    /** Selected home chip ("" = All). */
    val facet = androidx.compose.runtime.mutableStateOf("")
    private var homeJob: kotlinx.coroutines.Job? = null
    /** When the feed was last asked for. */
    private var fetchedAt = 0L
    @Volatile private var requestVersion = 0L
    private val _refreshing = MutableStateFlow(false)
    val refreshing: StateFlow<Boolean> = _refreshing

    init {
        viewModelScope.launch {
            androidx.compose.runtime.snapshotFlow {
                com.music.spotui.data.preferences.AccountProviderPref.id
            }.collect {
                facet.value = ""
                _home.value = Response.Loading()
                fetchHome()
            }
        }
        viewModelScope.launch {
            androidx.compose.runtime.snapshotFlow {
                !com.music.spotui.data.offline.OfflineStore.isOfflineNow
            }.distinctUntilChanged().drop(1).filter { it }.collect {
                if (_home.value is Response.Error || System.currentTimeMillis() - fetchedAt >= STALE_MS) {
                    fetchHome(preserve = _home.value is Response.Success)
                }
            }
        }
        // A Home that failed (player still signing in, network back) loads again by itself:
        // when the player is ready again, then a few times with growing pauses.
        viewModelScope.launch {
            app.myspoti.host.android.MyspotiRuntime.api.ready.collect { ready ->
                if (ready && _home.value is Response.Error) fetchHome()
            }
        }
        viewModelScope.launch {
            var tries = 0
            _home.collect { state ->
                if (state is Response.Success) tries = 0
                if (state is Response.Error && tries < RETRY_DELAYS_MS.size) {
                    kotlinx.coroutines.delay(RETRY_DELAYS_MS[tries++])
                    if (_home.value is Response.Error) fetchHome()
                }
            }
        }
    }

    /** Tries again now (the Home error's button). */
    fun retry() {
        _home.value = Response.Loading()
        fetchHome()
    }

    /**
     * Home shown again (back on its tab, the app reopened): read again once it is older than
     * [STALE_MS], behind the feed shown. It was read once per launch, and an app kept open for
     * days showed the same releases and picks (reported: nothing new to discover).
     */
    fun refreshIfStale() {
        if (System.currentTimeMillis() - fetchedAt >= STALE_MS) refresh()
    }

    /**
     * The chip [f] tapped: it is picked, or unpicked when it already was: a sub-chip (Following) goes
     * back to its parent (Music), a top chip back to everything.
     */
    fun selectFacet(f: String) {
        facet.value = if (facet.value != f) f
            else com.music.spotui.data.entity.HomeSubChips.parentOf(f)?.takeIf { it != f } ?: ""
        fetchHome()
    }

    private companion object {
        val RETRY_DELAYS_MS = longArrayOf(2_000, 5_000, 15_000, 30_000)
        const val STALE_MS = 30 * 60_000L
    }

    fun refresh() = fetchHome(preserve = true)

    private fun fetchHome(preserve: Boolean = false) {
        requestVersion++
        homeJob?.cancel()
        val previous = (_home.value as? Response.Success)?.takeIf { preserve }
        val version = requestVersion
        _refreshing.value = previous != null
        val f = facet.value
        fetchedAt = System.currentTimeMillis()
        homeJob = viewModelScope.launch(Dispatchers.IO) {
            try {
                repository.provideHomeFeed(f).collect { feed ->
                    if (version != requestVersion) return@collect
                    if (previous == null || feed is Response.Success) _home.value = feed
                    if (feed is Response.Success) fetchedAt = System.currentTimeMillis()
                }
            } finally { if (version == requestVersion) _refreshing.value = false }
        }
    }
}
