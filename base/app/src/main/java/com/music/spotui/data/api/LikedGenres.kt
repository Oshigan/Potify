/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.data.api

import android.content.Context
import app.myspoti.engine.R
import app.myspoti.host.android.MyspotiRuntime
import com.music.spotui.data.entity.SongsModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder

/** Broad music-type filters inferred from artist/track genres across Spotify & public catalog metadata. */
enum class LikedGenre(val label: Int, private vararg val words: String) {
    POP(R.string.liked_genre_pop, "pop", "k-pop", "kpop", "j-pop", "jpop", "synth-pop", "synthpop", "electropop", "dream pop", "bedroom pop", "art pop"),
    ROCK(R.string.liked_genre_rock, "rock", "punk", "grunge", "shoegaze", "britpop", "emo", "post-punk"),
    HIP_HOP(R.string.liked_genre_hip_hop, "hip hop", "hip-hop", "hiphop", "rap", "trap", "drill", "grime", "boom bap"),
    ELECTRONIC(R.string.liked_genre_electronic, "electronic", "electro", "edm", "house", "techno", "trance", "dubstep", "drum and bass", "dnb", "dance", "uk garage", "synthwave"),
    R_AND_B(R.string.liked_genre_r_and_b, "r&b", "rnb", "rhythm and blues", "soul", "funk", "neo-soul", "neo soul", "motown"),
    INDIE(R.string.liked_genre_indie, "indie", "alternative", "alt rock", "alt-rock", "dream pop", "bedroom pop", "shoegaze"),
    ACOUSTIC(R.string.liked_genre_acoustic, "acoustic", "folk", "singer/songwriter", "singer-songwriter", "chill", "ambient", "lofi", "lo-fi", "bossa nova"),
    DESI(R.string.liked_genre_desi, "indian", "bollywood", "hindi", "punjabi", "desi", "filmi", "sufi", "tamil", "telugu", "bengali", "marathi", "ghazal", "hindustani", "carnatic"),
    METAL(R.string.liked_genre_metal, "metal", "metalcore", "deathcore", "nu-metal", "djent"),
    JAZZ(R.string.liked_genre_jazz, "jazz", "blues", "swing", "bebop"),
    CLASSICAL(R.string.liked_genre_classical, "classical", "orchestra", "orchestral", "opera", "baroque", "chamber", "piano"),
    LATIN(R.string.liked_genre_latin, "latin", "reggaeton", "salsa", "bachata", "urbano", "corrido", "cumbia"),
    COUNTRY(R.string.liked_genre_country, "country", "bluegrass", "americana"),
    SOUNDTRACK(R.string.liked_genre_soundtrack, "soundtrack", "film score", "original score", "score", "anime", "video game");

    private val patterns: List<Regex> = words.map { w ->
        Regex("(?<![a-z0-9])${Regex.escape(w)}(?![a-z0-9])", RegexOption.IGNORE_CASE)
    }

    companion object {
        fun fromNames(names: List<String>): Set<LikedGenre> = entries.filterTo(linkedSetOf()) { genre ->
            names.any { raw ->
                val cleaned = raw.trim().lowercase()
                cleaned.isNotEmpty() && genre.patterns.any { it.containsMatchIn(cleaned) }
            }
        }
    }
}

/**
 * Resolves and caches artist music types once per artist across Spotify `/v1/artists` and public
 * iTunes catalog fallback (when Spotify rate-limits or blocks Web API artist lookups).
 */
object LikedGenres {
    private const val PREFS = "liked_artist_genres_v3"
    private const val LEGACY_PREFS = "liked_artist_genres_v2"
    private const val NAME_KEY_PREFIX = "name:"
    private const val MAX_ITUNES_LOOKUPS_PER_LOAD = 150
    private val idPattern = Regex("[A-Za-z0-9]{22}")

    @Volatile private var spotifyArtistsBlocked = false

    internal fun nameKey(artistName: String): String =
        NAME_KEY_PREFIX + artistName.trim().lowercase()

    internal fun primaryArtistName(singer: String): String =
        singer.split(",", "&", "feat.", "ft.", ignoreCase = true)
            .firstOrNull()
            ?.trim()
            .orEmpty()

    internal fun artistKeys(song: SongsModel): List<String> = buildList {
        song.artistIds.forEach { raw ->
            val id = raw.substringAfterLast(':').trim()
            if (id.isNotBlank()) add(id)
        }
        song.singer.split(",").forEach { part ->
            val trimmed = part.trim()
            if (trimmed.isNotBlank()) add(nameKey(trimmed))
        }
        val primary = primaryArtistName(song.singer)
        if (primary.isNotBlank()) {
            val k = nameKey(primary)
            if (k !in this) add(k)
        }
    }

    fun songGenres(song: SongsModel, byArtist: Map<String, Set<LikedGenre>>): Set<LikedGenre> =
        buildSet {
            for (k in artistKeys(song)) {
                byArtist[k]?.let(::addAll)
            }
        }

    fun filter(tracks: List<SongsModel>, genre: LikedGenre?, byArtist: Map<String, Set<LikedGenre>>): List<SongsModel> =
        if (genre == null) tracks else tracks.filter { song -> genre in songGenres(song, byArtist) }

    suspend fun load(context: Context, tracks: List<SongsModel>, onBatch: (Map<String, Set<LikedGenre>>) -> Unit) {
        if (tracks.isEmpty()) return
        val counts = LinkedHashMap<String, Int>()
        val idToSampleSong = LinkedHashMap<String, SongsModel>()
        val nameToKey = LinkedHashMap<String, String>()
        val artistIdsOrdered = ArrayList<String>()

        for (song in tracks) {
            val pName = primaryArtistName(song.singer)
            val ids = song.artistIds.map { it.substringAfterLast(':').trim() }.filter { idPattern.matches(it) }
            if (ids.isNotEmpty()) {
                for (id in ids) {
                    counts[id] = (counts[id] ?: 0) + 1
                    if (id !in idToSampleSong) {
                        idToSampleSong[id] = song
                        artistIdsOrdered += id
                    }
                }
            } else if (pName.isNotBlank()) {
                val nk = nameKey(pName)
                counts[nk] = (counts[nk] ?: 0) + 1
                if (nk !in idToSampleSong) {
                    idToSampleSong[nk] = song
                    nameToKey[nk] = pName
                }
            }
        }

        val allKeys = (artistIdsOrdered + nameToKey.keys + tracks.flatMap(::artistKeys)).distinct()
        val rawNames = withContext(Dispatchers.IO) {
            val prefs = context.getSharedPreferences(PREFS, 0)
            val loaded = LinkedHashMap<String, List<String>>()
            for (key in allKeys) {
                val stored = prefs.getString(key, null) ?: continue
                runCatching { JSONArray(stored) }.getOrNull()?.let { array ->
                    val list = (0 until array.length()).mapNotNull { array.optString(it).takeIf(String::isNotBlank) }
                    if (list.isNotEmpty()) loaded[key] = list
                }
            }
            // Only keep legacy entries for Spotify artist IDs (exact API hits), not old fuzzy name guesses.
            val legacy = context.getSharedPreferences(LEGACY_PREFS, 0)
            for (key in allKeys) {
                if (key in loaded || key.startsWith(NAME_KEY_PREFIX)) continue
                val stored = legacy.getString(key, null) ?: continue
                runCatching { JSONArray(stored) }.getOrNull()?.let { array ->
                    val list = (0 until array.length()).mapNotNull { array.optString(it).takeIf(String::isNotBlank) }
                    if (list.isNotEmpty()) loaded[key] = list
                }
            }
            loaded
        }

        fun publishCurrent() {
            val mapped = rawNames.mapValues { LikedGenre.fromNames(it.value) }.filterValues { it.isNotEmpty() }
            if (mapped.isNotEmpty()) onBatch(mapped)
        }
        publishCurrent()

        fun cacheResolved(entries: Map<String, List<String>>) {
            if (entries.isEmpty()) return
            val prefs = context.getSharedPreferences(PREFS, 0).edit()
            entries.forEach { (k, genres) ->
                if (genres.isNotEmpty()) prefs.putString(k, JSONArray(genres).toString())
            }
            prefs.apply()
        }

        // 1. Try Spotify's batch artist endpoint while allowed.
        val missingSpotifyIds = artistIdsOrdered.filter { it !in rawNames }
        if (!spotifyArtistsBlocked && missingSpotifyIds.isNotEmpty()) {
            var failures = 0
            for (batch in missingSpotifyIds.chunked(50)) {
                val fetched = withContext(Dispatchers.IO) {
                    val raw = runCatching {
                        MyspotiRuntime.spotify.raw.get("https://api.spotify.com/v1/artists?ids=${batch.joinToString(",")}")
                    }.getOrNull() as? JsonObject ?: return@withContext emptyMap<String, List<String>>()
                    val artists = raw["artists"] as? JsonArray ?: return@withContext emptyMap<String, List<String>>()
                    val found = LinkedHashMap<String, List<String>>()
                    for (entry in artists) {
                        val artist = entry as? JsonObject ?: continue
                        val id = artist["id"]?.jsonPrimitive?.contentOrNull ?: continue
                        val genres = (artist["genres"] as? JsonArray).orEmpty().mapNotNull { it.jsonPrimitive.contentOrNull }
                        if (genres.isNotEmpty()) found[id] = genres
                    }
                    cacheResolved(found)
                    found
                }
                if (fetched.isNotEmpty()) {
                    failures = 0
                    rawNames.putAll(fetched)
                    publishCurrent()
                } else {
                    if (++failures >= 1) {
                        spotifyArtistsBlocked = true
                        break
                    }
                }
            }
        }

        // 2. Public iTunes catalog fallback for any artists Spotify couldn't resolve,
        // prioritizing the user's most-liked artists first so filters populate fast.
        val missingKeys = (artistIdsOrdered + nameToKey.keys)
            .distinct()
            .filter { it !in rawNames }
            .sortedByDescending { counts[it] ?: 1 }
            .take(MAX_ITUNES_LOOKUPS_PER_LOAD)

        val resolvedBatch = LinkedHashMap<String, List<String>>()
        val seenArtistNames = HashSet<String>()
        var consecutiveErrors = 0
        for (key in missingKeys) {
            val sample = idToSampleSong[key] ?: continue
            val artistName = primaryArtistName(sample.singer)
            if (artistName.isBlank()) continue
            val nk = nameKey(artistName)
            val alreadyKnown = rawNames[nk]
            if (alreadyKnown != null) {
                rawNames[key] = alreadyKnown
                resolvedBatch[key] = alreadyKnown
                continue
            }
            if (!seenArtistNames.add(nk)) continue
            val fetchedGenres = withContext(Dispatchers.IO) {
                lookupItunesGenres(artistName, sample.title)
            }
            if (fetchedGenres == null) {
                if (++consecutiveErrors >= 3) break
                delay(250)
                continue
            }
            consecutiveErrors = 0
            if (fetchedGenres.isNotEmpty()) {
                rawNames[key] = fetchedGenres
                rawNames[nk] = fetchedGenres
                resolvedBatch[key] = fetchedGenres
                resolvedBatch[nk] = fetchedGenres
                if (resolvedBatch.size >= 5) {
                    withContext(Dispatchers.IO) { cacheResolved(resolvedBatch) }
                    resolvedBatch.clear()
                    publishCurrent()
                }
            }
            delay(75)
        }
        if (resolvedBatch.isNotEmpty()) {
            withContext(Dispatchers.IO) { cacheResolved(resolvedBatch) }
            publishCurrent()
        }
    }

    /** Returns non-empty genres, empty list when no match, or null when rate-limited / unreachable. */
    private fun lookupItunesGenres(artist: String, trackTitle: String): List<String>? {
        fun query(url: String): Pair<Int, String>? = runCatching {
            val req = Request.Builder().url(url).header("Accept", "application/json").build()
            MyspotiRuntime.apiHttp.newCall(req).execute().use { res -> res.code to res.body.string() }
        }.getOrNull()

        fun norm(s: String): String = s.lowercase().replace(Regex("[^a-z0-9]+"), " ").trim()

        fun parseBestArtistGenre(body: String, targetArtist: String): List<String> = runCatching {
            val arr = JSONObject(body).optJSONArray("results") ?: return emptyList()
            val want = norm(targetArtist)
            var bestScore = -1
            var bestGenre = ""
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val g = obj.optString("primaryGenreName").trim()
                if (g.isBlank() || g.equals("Music", ignoreCase = true)) continue
                val got = norm(obj.optString("artistName"))
                val score = when {
                    got == want -> 3
                    got.startsWith("$want ") || got.endsWith(" $want") -> 2
                    want.length >= 4 && (want in got || got in want) -> 1
                    else -> -1
                }
                if (score > bestScore) {
                    bestScore = score
                    bestGenre = g
                }
            }
            if (bestScore >= 1 && bestGenre.isNotBlank()) listOf(bestGenre) else emptyList()
        }.getOrDefault(emptyList())

        fun parseBestSongGenre(body: String, targetArtist: String, targetTitle: String): List<String> = runCatching {
            val arr = JSONObject(body).optJSONArray("results") ?: return emptyList()
            val wantArtist = norm(targetArtist)
            val wantTitle = norm(targetTitle.substringBefore(" (").substringBefore(" - "))
            var bestScore = -1
            var bestGenre = ""
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val g = obj.optString("primaryGenreName").trim()
                if (g.isBlank() || g.equals("Music", ignoreCase = true)) continue
                val gotArtist = norm(obj.optString("artistName"))
                val gotTitle = norm(obj.optString("trackName").substringBefore(" (").substringBefore(" - "))
                val artistMatch = gotArtist == wantArtist || (wantArtist.length >= 4 && (wantArtist in gotArtist || gotArtist in wantArtist))
                val titleMatch = gotTitle == wantTitle || (wantTitle.length >= 4 && (wantTitle in gotTitle || gotTitle in wantTitle))
                val score = when {
                    gotArtist == wantArtist && gotTitle == wantTitle -> 4
                    artistMatch && titleMatch -> 3
                    gotArtist == wantArtist -> 2
                    else -> -1
                }
                if (score > bestScore) {
                    bestScore = score
                    bestGenre = g
                }
            }
            if (bestScore >= 2 && bestGenre.isNotBlank()) listOf(bestGenre) else emptyList()
        }.getOrDefault(emptyList())

        val qArtist = URLEncoder.encode(artist, "UTF-8")
        val (code1, body1) = query("https://itunes.apple.com/search?term=$qArtist&entity=musicArtist&limit=5") ?: return null
        if (code1 == 403 || code1 == 429 || code1 >= 500) return null
        val artistGenres = if (code1 == 200) parseBestArtistGenre(body1, artist) else emptyList()
        if (artistGenres.isNotEmpty()) return artistGenres

        if (trackTitle.isBlank()) return emptyList()
        val qTrack = URLEncoder.encode("$artist $trackTitle", "UTF-8")
        val (code2, body2) = query("https://itunes.apple.com/search?term=$qTrack&entity=song&limit=5") ?: return null
        if (code2 == 403 || code2 == 429 || code2 >= 500) return null
        return if (code2 == 200) parseBestSongGenre(body2, artist, trackTitle) else emptyList()
    }
}
