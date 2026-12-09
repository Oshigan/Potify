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
    POP(R.string.liked_genre_pop, "pop"),
    ROCK(R.string.liked_genre_rock, "rock", "punk", "grunge"),
    HIP_HOP(R.string.liked_genre_hip_hop, "hip hop", "hip-hop", "rap", "trap", "drill", "grime"),
    ELECTRONIC(R.string.liked_genre_electronic, "electronic", "electro", "edm", "house", "techno", "trance", "dubstep", "drum and bass", "dnb", "dance"),
    R_AND_B(R.string.liked_genre_r_and_b, "r&b", "rnb", "rhythm and blues", "soul", "funk"),
    INDIE(R.string.liked_genre_indie, "indie", "alternative"),
    ACOUSTIC(R.string.liked_genre_acoustic, "acoustic", "folk", "singer/songwriter", "singer-songwriter", "chill", "ambient", "lofi", "lo-fi", "romantic", "peaceful"),
    DESI(R.string.liked_genre_desi, "indian", "bollywood", "hindi", "punjabi", "desi", "filmi", "sufi", "tamil", "telugu", "bengali", "marathi"),
    METAL(R.string.liked_genre_metal, "metal"),
    JAZZ(R.string.liked_genre_jazz, "jazz", "blues"),
    CLASSICAL(R.string.liked_genre_classical, "classical", "orchestra", "opera", "instrumental"),
    LATIN(R.string.liked_genre_latin, "latin", "reggaeton", "salsa", "bachata", "urbano"),
    COUNTRY(R.string.liked_genre_country, "country", "bluegrass"),
    SOUNDTRACK(R.string.liked_genre_soundtrack, "soundtrack", "film score", "anime");

    companion object {
        fun fromNames(names: List<String>): Set<LikedGenre> = entries.filterTo(linkedSetOf()) { genre ->
            names.any { name -> genre.words.any { it in name.lowercase() } }
        }
    }
}

/**
 * Resolves and caches artist music types once per artist across Spotify `/v1/artists` and public
 * iTunes catalog fallback (when Spotify rate-limits or blocks Web API artist lookups).
 */
object LikedGenres {
    private const val PREFS = "liked_artist_genres_v2"
    private const val LEGACY_PREFS = "liked_artist_genres"
    private const val NAME_KEY_PREFIX = "name:"
    private const val MAX_ITUNES_LOOKUPS_PER_LOAD = 80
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
            val legacy = context.getSharedPreferences(LEGACY_PREFS, 0)
            val loaded = LinkedHashMap<String, List<String>>()
            for (key in allKeys) {
                val stored = prefs.getString(key, null) ?: legacy.getString(key, null) ?: continue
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

        fun parseGenres(body: String): List<String> = runCatching {
            val arr = JSONObject(body).optJSONArray("results") ?: return emptyList()
            val out = LinkedHashSet<String>()
            for (i in 0 until arr.length()) {
                val g = arr.optJSONObject(i)?.optString("primaryGenreName")?.trim().orEmpty()
                if (g.isNotBlank() && !g.equals("Music", ignoreCase = true)) out += g
            }
            out.toList()
        }.getOrDefault(emptyList())

        val qArtist = URLEncoder.encode(artist, "UTF-8")
        val (code1, body1) = query("https://itunes.apple.com/search?term=$qArtist&entity=musicArtist&limit=2") ?: return null
        if (code1 == 403 || code1 == 429 || code1 >= 500) return null
        val artistGenres = if (code1 == 200) parseGenres(body1) else emptyList()
        if (artistGenres.isNotEmpty()) return artistGenres

        if (trackTitle.isBlank()) return emptyList()
        val qTrack = URLEncoder.encode("$artist $trackTitle", "UTF-8")
        val (code2, body2) = query("https://itunes.apple.com/search?term=$qTrack&entity=song&limit=2") ?: return null
        if (code2 == 403 || code2 == 429 || code2 >= 500) return null
        return if (code2 == 200) parseGenres(body2) else emptyList()
    }
}
