package com.music.spotui.radio.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import com.music.spotui.radio.RadioBrowserApi
import com.music.spotui.radio.RadioStation
import com.music.spotui.radio.radioRegionByCode
import kotlinx.coroutines.delay

/**
 * Allowed broadcast/music content-type tags for the compact filter chips (regions live inside
 * the dedicated Region picker so country/continent tags like "usa" or "south-america" never leak here).
 */
private val ALLOWED_TYPE_TAGS = setOf(
    "pop", "rock", "news", "jazz", "classical", "hiphop", "hip-hop", "rap",
    "electronic", "dance", "indie", "ambient", "lofi", "lo-fi", "metal",
    "country", "blues", "folk", "chill", "rnb", "soul", "reggae", "talk",
    "sports", "acoustic", "bollywood", "house", "techno", "oldies", "retro",
    "latin", "kpop", "k-pop", "podcast", "comedy", "alternative", "punk",
    "funk", "disco", "gospel", "trance", "world", "soundtrack",
)

private val FALLBACK_TYPE_TAGS = listOf("pop", "rock", "news", "jazz", "lofi", "chill")

/**
 * What the Live Radio screen shows: the search typed, the genre/region picked, and the
 * directory's answer to them, drawn by [LiveRadioScreen].
 */
@Stable
internal class LiveRadioState(query: String = "", genre: String = "", region: String = "") {
    var query by mutableStateOf(query)
    var genre by mutableStateOf(genre)
        private set
    var region by mutableStateOf(region)
        private set
    var genres by mutableStateOf<List<String>>(emptyList())
        private set
    var results by mutableStateOf<List<RadioStation>?>(null)
        private set
    var loading by mutableStateOf(true)
        private set
    /** How many more stations matched the search that the app cannot play: said under the list. */
    var unplayable by mutableStateOf(0)
        private set
    /** The directory did not answer the last ask: said on the screen, even over the curated picks. */
    var error by mutableStateOf(false)
        private set

    /** The suggestions are being drawn again after a pull down: the pull's indicator shows. */
    var refreshing by mutableStateOf(false)
        private set
    /** Counts the pulls down: each one is a new key for the asks, so the suggestions are drawn again. */
    var drawn by mutableIntStateOf(0)
        private set

    /** [results] is a random draw (not a search's answer): it can stay on screen while the next draw is asked for. */
    private var showsRandom = false
    /** Cached browse ("All") draw so switching Region → All returns instantly instead of re-fetching. */
    private var cachedAll: List<RadioStation>? = null
    /** Small in-memory cache per region code (only for empty query & empty genre). */
    private val regionCache = mutableMapOf<String, List<RadioStation>>()
    private val regionUnplayable = mutableMapOf<String, Int>()
    private var lastDrawn = -1

    /** Nothing searched or picked: the favorites and the popular stations show. */
    val browsing: Boolean get() = query.isBlank() && genre.isBlank() && region.isBlank()

    /** Pulled down: draws the suggestions again (a search, genre, or region shown is asked again). */
    fun refresh() {
        refreshing = true
        drawn++
    }

    /** A genre chip tapped: picked (a search typed is cleared), or put down when it already was. */
    fun pick(tag: String) {
        val next = if (genre == tag) "" else tag
        if (next != genre || query.isNotBlank()) {
            genre = next
            query = ""
            results = if (next.isBlank() && region.isBlank()) cachedAll else if (next.isBlank()) regionCache[region] else null
            loading = results == null
        }
    }

    /** A region picked from the Region sheet ("" = All). */
    fun pickRegion(code: String) {
        val normalized = radioRegionByCode(code).code
        if (normalized != region) {
            region = normalized
            val cached = if (query.isBlank() && genre.isBlank()) {
                if (normalized.isBlank()) cachedAll else regionCache[normalized]
            } else null
            results = cached
            unplayable = if (cached != null && normalized.isNotBlank()) regionUnplayable[normalized] ?: 0 else 0
            showsRandom = normalized.isBlank() && cached != null
            loading = cached == null
        }
    }

    /** Compact set of content-type chips (never regions); falls back cleanly when directory lacks enough matches. */
    suspend fun loadGenres() {
        val picked = try {
            RadioBrowserApi.tags(limit = 120)
                .map { it.name.trim() }
                .filter { tag -> tag.lowercase() in ALLOWED_TYPE_TAGS }
                .distinctBy { it.lowercase() }
                .take(8)
        } catch (e: java.io.IOException) {
            emptyList()
        }
        genres = if (picked.size >= 4) picked else FALLBACK_TYPE_TAGS
    }

    /**
     * Asks the directory for what [query], [genre], and [region] say, a little after the user
     * stops typing (a newer ask cancels this one: its caller is keyed on all three).
     */
    suspend fun load() {
        val q = query; val g = genre; val r = region
        val forceRefresh = lastDrawn != drawn
        lastDrawn = drawn
        error = false
        unplayable = 0
        if (q.isBlank() && g.isBlank() && r.isBlank()) {
            // Returning from a region or genre reuses the cached "All" list immediately;
            // only initial open or pull-to-refresh fetches a new random draw.
            val existing = if (!forceRefresh) cachedAll else null
            if (existing != null) {
                results = existing
                showsRandom = true
                loading = false
                refreshing = false
                return
            }
            if (!showsRandom) results = null
            loading = true
            try {
                ask { RadioBrowserApi.randomStations() }?.let {
                    results = it
                    cachedAll = it
                    showsRandom = true
                }
                if (results == null) results = emptyList()
            } finally {
                loading = false
                refreshing = false
            }
            return
        }
        if (q.isBlank() && g.isBlank() && r.isNotBlank() && !forceRefresh) {
            regionCache[r]?.let { cached ->
                results = cached
                unplayable = regionUnplayable[r] ?: 0
                showsRandom = false
                loading = false
                refreshing = false
                return
            }
        }
        if (q.isNotBlank()) delay(400)
        loading = true
        try {
            // A station's uuid pasted from the directory's site is looked up as such, a name otherwise.
            val uuid = RadioBrowserApi.asStationUuid(q)
            val found = uuid?.let { ask { RadioBrowserApi.byUuid(it) }?.takeIf { res -> res.stations.isNotEmpty() || res.unplayable > 0 } }
                ?: ask { RadioBrowserApi.search(query = q, tag = g, regionCode = r) }
            results = found?.stations
            if (found != null && q.isBlank() && g.isBlank() && r.isNotBlank()) {
                regionCache[r] = found.stations
                regionUnplayable[r] = found.unplayable
            }
            showsRandom = false
            unplayable = found?.unplayable ?: 0
        } finally {
            loading = false
            refreshing = false
        }
    }

    /** [call]'s answer, or null with [error] set when the directory could not be reached. */
    private suspend fun <T> ask(call: suspend () -> T): T? =
        try { call() } catch (e: java.io.IOException) { error = true; null }

    companion object {
        val Saver = listSaver<LiveRadioState, String>(
            save = { listOf(it.query, it.genre, it.region) },
            restore = { LiveRadioState(it.getOrElse(0) { "" }, it.getOrElse(1) { "" }, it.getOrElse(2) { "" }) },
        )
    }
}

/** The screen's [LiveRadioState], kept across a rotation, with its asks to the directory running. */
@Composable
internal fun rememberLiveRadioState(): LiveRadioState {
    val state = rememberSaveable(saver = LiveRadioState.Saver) { LiveRadioState() }
    LaunchedEffect(Unit) { state.loadGenres() }
    val allowHttp = com.music.spotui.radio.RadioFeaturePref.allowHttp
    LaunchedEffect(state.query, state.genre, state.region, state.drawn, allowHttp) { state.load() }
    return state
}

/** Says what a shuffle could not do: nothing when a station started (or another was picked meanwhile). */
internal fun announceShuffle(context: android.content.Context, result: com.music.spotui.radio.RadioPlayer.Shuffled) {
    val message = when (result) {
        com.music.spotui.radio.RadioPlayer.Shuffled.NOTHING_FOUND -> app.myspoti.engine.R.string.live_radio_shuffle_none
        com.music.spotui.radio.RadioPlayer.Shuffled.DIRECTORY_UNREACHABLE -> app.myspoti.engine.R.string.live_radio_error
        else -> return
    }
    android.widget.Toast.makeText(context, message, android.widget.Toast.LENGTH_SHORT).show()
}

/** A station's line under its name, either look: its country, first genre and bitrate. */
internal fun stationSubtitle(station: RadioStation): String = listOfNotNull(
    station.country.takeIf { it.isNotBlank() },
    station.tags.firstOrNull()?.takeIf { it.isNotBlank() },
    station.bitrateKbps.takeIf { it > 0 }?.let { "$it kbps" },
).joinToString(" · ")
