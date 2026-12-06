package com.music.spotui.data.api

import android.util.Log
import com.music.spotui.data.DataSaver
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap

/**
 * Resolves looping animated album artwork URLs from Apple Music's catalog (`editorialVideo`),
 * following the editorial motion artwork model (`providing-animated-artwork-for-media-items`).
 *
 * Lookup pipeline:
 * 1. Search iTunes (`itunes.apple.com/search`) by album or track to get Apple's catalog album ID and storefront.
 * 2. Reuse a short-lived anonymous MusicKit developer JWT extracted from Apple's public web client bundle.
 * 3. Query `amp-api.music.apple.com/v1/catalog/{storefront}/albums/{id}?extend=editorialVideo` and select the square motion stream.
 */
object AppleAnimatedArtwork {
    private const val TAG = "AppleAnimatedArt"
    private const val UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
    private const val HIT_TTL_MS = 6 * 3_600_000L
    private const val MISS_TTL_MS = 30 * 60_000L
    private const val TOKEN_TTL_MS = 12 * 3_600_000L
    private const val MAX_CACHE = 128

    private data class Entry(val url: String?, val atMs: Long)

    private val cache = ConcurrentHashMap<String, Entry>()
    private val inFlight = ConcurrentHashMap<String, CompletableDeferred<String?>>()
    private val storefrontPattern = Regex("""https?://music\.apple\.com/([a-z]{2})/album/""", RegexOption.IGNORE_CASE)
    private val assetPattern = Regex("""(assets/index[^"'\\s<>]+\.js)""")
    private val jwtPattern = Regex("""(eyJh[A-Za-z0-9_-]{20,}\.[A-Za-z0-9_-]{10,}\.[A-Za-z0-9_-]{10,})""")
    private val EDITORIAL_KEYS = listOf(
        "motionSquareVideo1x1",
        "motionDetailSquare",
        "motionSquareVideo",
        "motionDetailTall",
    )

    @Volatile private var cachedJwt: String? = null
    @Volatile private var cachedJwtAt: Long = 0L
    private val tokenLock = Any()

    suspend fun resolve(title: String, artist: String, album: String): String? = withContext(Dispatchers.IO) {
        val primaryArtist = artist.substringBefore(",").trim()
        val key = "${LyricsApi.matchKey(primaryArtist)}|${LyricsApi.matchKey(album)}|${LyricsApi.matchKey(title)}"
        if (key == "||" || (primaryArtist.isBlank() && title.isBlank())) return@withContext null

        val now = System.currentTimeMillis()
        cache[key]?.let { entry ->
            val ttl = if (entry.url != null) HIT_TTL_MS else MISS_TTL_MS
            if (now - entry.atMs < ttl) return@withContext entry.url
        }

        val mine = CompletableDeferred<String?>()
        val existing = inFlight.putIfAbsent(key, mine)
        if (existing != null) return@withContext existing.await()

        try {
            val found = runCatching { fetchInternal(title.trim(), primaryArtist, album.trim()) }
                .onFailure { Log.d(TAG, "resolve failed: ${it.message}") }
                .getOrNull()
            pruneIfNeeded()
            cache[key] = Entry(found, System.currentTimeMillis())
            mine.complete(found)
            found
        } catch (t: Throwable) {
            mine.complete(null)
            null
        } finally {
            inFlight.remove(key, mine)
        }
    }

    private fun pruneIfNeeded() {
        if (cache.size < MAX_CACHE) return
        val oldest = cache.entries.sortedBy { it.value.atMs }.take(cache.size - MAX_CACHE + 16)
        oldest.forEach { cache.remove(it.key) }
    }

    private fun fetchInternal(title: String, artist: String, album: String): String? {
        val hit = searchAlbumOrTrack(title, artist, album) ?: return null
        val jwt = obtainJwt() ?: return null
        val (albumId, storefront) = hit
        val endpoint = "https://amp-api.music.apple.com/v1/catalog/$storefront/albums/$albumId?extend=editorialVideo"
        val json = httpGet(
            endpoint,
            timeoutMs = 5_000,
            headers = mapOf(
                "Authorization" to "Bearer $jwt",
                "Origin" to "https://music.apple.com",
                "Referer" to "https://music.apple.com/",
            ),
        ) ?: return null
        return parseEditorialVideoUrl(json)
    }

    private fun searchAlbumOrTrack(title: String, artist: String, album: String): Pair<String, String>? {
        if (album.isNotBlank() && artist.isNotBlank()) {
            val q = enc("$artist $album")
            httpGet("https://itunes.apple.com/search?term=$q&entity=album&limit=5", timeoutMs = 4_500)
                ?.let { parseItunesAlbumHit(it, title, artist, album) }
                ?.let { return it }
        }
        val songQ = enc(listOf(artist, title).filter { it.isNotBlank() }.joinToString(" "))
        val songBody = httpGet("https://itunes.apple.com/search?term=$songQ&entity=song&limit=5", timeoutMs = 4_500)
            ?: return null
        return parseItunesAlbumHit(songBody, title, artist, album)
    }

    private fun obtainJwt(): String? {
        val now = System.currentTimeMillis()
        cachedJwt?.let { if (now - cachedJwtAt < TOKEN_TTL_MS) return it }
        synchronized(tokenLock) {
            cachedJwt?.let { if (System.currentTimeMillis() - cachedJwtAt < TOKEN_TTL_MS) return it }
            val html = httpGet("https://music.apple.com/us/browse", timeoutMs = 5_000) ?: return null
            val asset = extractAppleAssetPath(html) ?: return null
            val assetUrl = if (asset.startsWith("http")) asset else "https://music.apple.com/${asset.trimStart('/')}"
            val js = httpGet(assetUrl, timeoutMs = 6_000) ?: return null
            val token = extractAppleJwt(js) ?: return null
            cachedJwt = token
            cachedJwtAt = System.currentTimeMillis()
            return token
        }
    }

    internal fun extractStorefront(viewUrl: String?): String =
        viewUrl?.let { storefrontPattern.find(it)?.groupValues?.getOrNull(1)?.lowercase() } ?: "us"

    internal fun extractAppleAssetPath(html: String): String? =
        assetPattern.find(html)?.groupValues?.getOrNull(1)

    internal fun extractAppleJwt(js: String): String? =
        jwtPattern.find(js)?.groupValues?.getOrNull(1)

    internal fun parseItunesAlbumHit(body: String, title: String, artist: String, album: String): Pair<String, String>? {
        val arr = runCatching { JSONObject(body).optJSONArray("results") }.getOrNull() ?: return null
        val wantArtist = LyricsApi.matchKey(artist)
        val wantAlbum = LyricsApi.matchKey(album)
        val wantTitle = LyricsApi.matchKey(title)
        for (i in 0 until arr.length()) {
            val item = arr.optJSONObject(i) ?: continue
            val candArtist = item.optString("artistName")
            if (wantArtist.isNotEmpty() && !LyricsMatch.sameArtist(candArtist, artist)) continue
            val candAlbum = LyricsApi.matchKey(item.optString("collectionName"))
            val candTrack = LyricsApi.matchKey(item.optString("trackName"))
            val titleMatch = wantTitle.isNotEmpty() && candTrack.isNotEmpty() &&
                (candTrack == wantTitle || candTrack.startsWith(wantTitle) || wantTitle.startsWith(candTrack))
            val albumMatch = wantAlbum.isNotEmpty() && candAlbum.isNotEmpty() &&
                (candAlbum == wantAlbum || candAlbum.startsWith(wantAlbum) || wantAlbum.startsWith(candAlbum))
            if (!titleMatch && !albumMatch) continue
            val albumId = item.optLong("collectionId", 0L).takeIf { it > 0L }?.toString() ?: continue
            val viewUrl = item.optString("collectionViewUrl").ifBlank { item.optString("trackViewUrl") }
            return albumId to extractStorefront(viewUrl)
        }
        return null
    }

    internal fun parseEditorialVideoUrl(body: String): String? {
        val data = runCatching { JSONObject(body).optJSONArray("data") }.getOrNull() ?: return null
        val editorial = data.optJSONObject(0)?.optJSONObject("attributes")?.optJSONObject("editorialVideo")
            ?: return null
        for (key in EDITORIAL_KEYS) {
            val video = editorial.optJSONObject(key)?.optString("video")?.trim().orEmpty()
            if (video.startsWith("https://") || video.startsWith("http://")) return video
        }
        return null
    }

    private fun enc(v: String) = URLEncoder.encode(v, "UTF-8")

    private fun httpGet(spec: String, timeoutMs: Int, headers: Map<String, String> = emptyMap()): String? = runCatching {
        DataSaver.check()
        val conn = (URL(spec).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = timeoutMs
            readTimeout = timeoutMs
            setRequestProperty("User-Agent", UA)
            setRequestProperty("Accept", "application/json, text/html;q=0.9, */*;q=0.8")
            headers.forEach { (k, v) -> setRequestProperty(k, v) }
        }
        try {
            if (conn.responseCode !in 200..299) return@runCatching null
            conn.inputStream.bufferedReader().use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }.getOrNull()
}
