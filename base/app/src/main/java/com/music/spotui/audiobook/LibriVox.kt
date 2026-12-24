package com.music.spotui.audiobook

import android.util.Log
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

data class LibriVoxAuthor(val first: String, val surname: String) {
    val name: String get() = listOf(first, surname).filter { it.isNotBlank() }.joinToString(" ")
}

data class LibriVoxChapter(
    val number: Int,
    val title: String,
    val url: String,
    val durationMs: Long,
    val readers: List<String>,
)

data class LibriVoxBook(
    val id: String,
    val title: String,
    val authors: List<LibriVoxAuthor>,
    val description: String,
    val language: String,
    val totalSeconds: Long,
    val archiveUrl: String,
    val pageUrl: String,
    val textUrl: String,
    val chapters: List<LibriVoxChapter> = emptyList(),
) {
    val archiveItem: String
        get() = LibriVox.archiveItem(archiveUrl)
            .ifBlank { chapters.firstNotNullOfOrNull { LibriVox.archiveItem(it.url).ifBlank { null } }.orEmpty() }

    val cover: String
        get() = archiveItem.takeIf { it.isNotBlank() }?.let { "https://archive.org/services/img/$it" }.orEmpty()

    val readers: List<String> get() = chapters.flatMap { it.readers }.distinct()

    val authorLine: String get() = authors.joinToString(", ") { it.name }
}

/** Public-domain volunteer-recorded audiobooks from LibriVox / Internet Archive (no account required). */
object LibriVox {
    private const val TAG = "LibriVox"
    private const val API = "https://librivox.org/api/feed/audiobooks/"
    private const val UA = "Potify audiobook player"
    private const val SUMMARY_FIELDS =
        "{id,title,description,language,totaltimesecs,authors,url_iarchive,url_zip_file,url_librivox,url_text_source}"

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .build()
    }

    class Unavailable(message: String) : Exception(message)

    fun searchTitle(titlePrefix: String): List<LibriVoxBook> =
        if (titlePrefix.isBlank()) emptyList() else query("title=" + encode("^$titlePrefix") + "&limit=40")

    fun searchAuthor(surname: String): List<LibriVoxBook> =
        if (surname.isBlank()) emptyList() else query("author=" + encode(surname) + "&limit=60")

    fun book(id: String): LibriVoxBook? {
        val url = "$API?id=${encode(id)}&format=json&extended=1"
        return get(url)?.let { parseBooks(it).firstOrNull() }
    }

    private fun query(params: String): List<LibriVoxBook> {
        val url = "$API?$params&format=json&fields=${encode(SUMMARY_FIELDS)}"
        return get(url)?.let(::parseBooks).orEmpty()
    }

    private fun get(url: String): String? {
        val req = Request.Builder().url(url).header("User-Agent", UA).build()
        return try {
            client.newCall(req).execute().use { res ->
                if (res.code == 404) null
                else if (!res.isSuccessful) throw Unavailable("LibriVox HTTP ${res.code}")
                else res.body.string()
            }
        } catch (e: java.io.IOException) {
            Log.w(TAG, "request failed: ${e.message}")
            throw Unavailable(e.message ?: "network error")
        }
    }

    internal fun uniqueNumbers(chapters: List<LibriVoxChapter>): List<LibriVoxChapter> {
        if (chapters.mapTo(HashSet()) { it.number }.size == chapters.size) return chapters
        return chapters.mapIndexed { i, ch -> ch.copy(number = i + 1) }
    }

    internal fun parseBooks(json: String): List<LibriVoxBook> {
        val root = runCatching { JSONObject(json) }.getOrNull() ?: return emptyList()
        val arr = root.optJSONArray("books") ?: return emptyList()
        return (0 until arr.length()).mapNotNull { i -> arr.optJSONObject(i)?.let(::parseBook) }
    }

    private fun parseBook(o: JSONObject): LibriVoxBook? {
        val id = o.optString("id").takeIf { it.isNotBlank() } ?: return null
        val title = o.optString("title").trim().takeIf { it.isNotBlank() } ?: return null
        val authors = o.optJSONArray("authors").objects().map {
            LibriVoxAuthor(it.optString("first_name").trim(), it.optString("last_name").trim())
        }
        val chapters = o.optJSONArray("sections").objects().mapNotNull { s ->
            val url = secure(s.optString("listen_url"))
            if (url.isBlank()) return@mapNotNull null
            LibriVoxChapter(
                number = s.optString("section_number").toIntOrNull() ?: 0,
                title = s.optString("title").trim().ifBlank { "Chapter" },
                url = url,
                durationMs = (s.optString("playtime").toLongOrNull() ?: 0L) * 1000L,
                readers = s.optJSONArray("readers").objects().mapNotNull {
                    it.optString("display_name").trim().takeIf { n -> n.isNotBlank() }
                },
            )
        }.sortedBy { it.number }.let(::uniqueNumbers)
        val archiveUrl = secure(o.optString("url_iarchive")).takeIf { archiveItem(it).isNotBlank() }
            ?: archiveItem(o.optString("url_zip_file")).takeIf { it.isNotBlank() }?.let { "https://archive.org/details/$it" }
            ?: ""
        return LibriVoxBook(
            id = id,
            title = title,
            authors = authors,
            description = plainText(o.optString("description")),
            language = o.optString("language").trim(),
            totalSeconds = o.optLong("totaltimesecs", 0L),
            archiveUrl = archiveUrl,
            pageUrl = secure(o.optString("url_librivox")),
            textUrl = secure(o.optString("url_text_source")),
            chapters = chapters,
        )
    }

    internal fun archiveItem(url: String): String {
        val path = url.trim().substringAfter("archive.org/", "")
        for (prefix in listOf("details/", "download/", "compress/")) {
            if (path.startsWith(prefix)) return path.removePrefix(prefix).substringBefore('/').substringBefore('?').trim()
        }
        return ""
    }

    internal fun secure(url: String): String {
        val trimmed = url.trim()
        if (trimmed.isBlank() || trimmed == "null") return ""
        return trimmed.replaceFirst(Regex("^http://"), "https://")
            .replaceFirst("https://www.archive.org/", "https://archive.org/")
    }

    internal fun plainText(html: String): String =
        html.replace(Regex("(?i)<br\\s*/?>|</p>"), "\n")
            .replace(Regex("<[^>]+>"), "")
            .replace("&amp;", "&").replace("&quot;", "\"")
            .replace("&#39;", "'").replace("&apos;", "'")
            .replace("&lt;", "<").replace("&gt;", ">").replace("&nbsp;", " ")
            .replace(Regex("[ \t]+"), " ")
            .replace(Regex("\n{3,}"), "\n\n")
            .trim()

    private fun encode(v: String): String = URLEncoder.encode(v, "UTF-8").replace("+", "%20")

    private fun JSONArray?.objects(): List<JSONObject> =
        if (this == null) emptyList() else (0 until length()).mapNotNull { optJSONObject(it) }
}
