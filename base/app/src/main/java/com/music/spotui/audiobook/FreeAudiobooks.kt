package com.music.spotui.audiobook

import android.content.Context
import android.net.Uri
import android.util.Log
import com.music.spotui.data.entity.HomeItem
import com.music.spotui.data.entity.HomeSection
import com.music.spotui.data.local.LocalTrack
import com.music.spotui.di.LocalPlayer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/**
 * Resolves genuinely free, playable public-domain audiobooks from LibriVox / Internet Archive:
 * - Provides curated Free Audiobooks Home shelves (shown when Settings -> Audiobooks = Free only).
 * - Matches any opened Spotify audiobook against LibriVox so public-domain titles actually play
 *   full chapters for free without a paid Audiobooks+ subscription.
 */
object FreeAudiobooks {
    const val LV_PREFIX = "lv:"
    private const val TAG = "FreeAudiobooks"
    private const val PREFS = "potify_free_audiobooks"
    private const val SHELVES_KEY = "classic_shelves_v1"
    private const val SHELVES_TTL_MS = 7L * 24 * 3_600_000L
    private const val MATCH_TTL_MS = 14L * 24 * 3_600_000L
    private const val MISS_TTL_MS = 3L * 24 * 3_600_000L

    private data class Classic(val title: String, val author: String)

    private val classicGroups = listOf(
        "Free classic audiobooks" to listOf(
            Classic("Pride and Prejudice", "Jane Austen"),
            Classic("Frankenstein", "Mary Shelley"),
            Classic("Dracula", "Bram Stoker"),
            Classic("The Great Gatsby", "F. Scott Fitzgerald"),
            Classic("Moby-Dick", "Herman Melville"),
            Classic("Jane Eyre", "Charlotte Bronte"),
        ),
        "Philosophy & mind" to listOf(
            Classic("Meditations", "Marcus Aurelius"),
            Classic("The Art of War", "Sun Tzu"),
            Classic("The Republic", "Plato"),
            Classic("Walden", "Henry David Thoreau"),
            Classic("Beyond Good and Evil", "Friedrich Nietzsche"),
            Classic("The Prince", "Niccolo Machiavelli"),
        ),
        "Mystery, sci-fi & adventure" to listOf(
            Classic("The Adventures of Sherlock Holmes", "Arthur Conan Doyle"),
            Classic("The Time Machine", "H. G. Wells"),
            Classic("The War of the Worlds", "H. G. Wells"),
            Classic("Alice's Adventures in Wonderland", "Lewis Carroll"),
            Classic("The Wonderful Wizard of Oz", "L. Frank Baum"),
            Classic("Twenty Thousand Leagues Under the Sea", "Jules Verne"),
        ),
    )

    private val memoryBooks = ConcurrentHashMap<String, LibriVoxBook>()

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    sealed class Match {
        data class Free(val book: LibriVoxBook, val others: List<LibriVoxBook>) : Match()
        data object NotFree : Match()
        data object Unavailable : Match()
    }

    /** Returns cached Home shelves of verified free LibriVox audiobooks, if fresh. */
    fun cachedShelves(context: Context): List<HomeSection>? {
        val raw = prefs(context).getString(SHELVES_KEY, null) ?: return null
        return runCatching {
            val root = JSONObject(raw)
            if (System.currentTimeMillis() - root.getLong("at") > SHELVES_TTL_MS) return null
            val arr = root.getJSONArray("shelves")
            (0 until arr.length()).map { i ->
                val obj = arr.getJSONObject(i)
                val items = obj.getJSONArray("items")
                val list = (0 until items.length()).map { j ->
                    val b = items.getJSONObject(j)
                    val id = b.getString("id")
                    val uri = "spotify:audiobook:$LV_PREFIX$id"
                    HomeItem.Show(
                        id = "$LV_PREFIX$id",
                        name = b.getString("title"),
                        imageUrl = b.optString("cover"),
                        subtitle = b.optString("author"),
                        isEpisode = false,
                        uri = uri,
                        description = b.optString("desc"),
                        durationMs = b.optLong("durMs", 0L),
                        isPaid = false,
                    )
                }
                HomeSection(
                    title = obj.getString("title"),
                    items = list,
                    sectionUri = "potify:free-audiobooks:$i",
                )
            }.filter { it.items.isNotEmpty() }
        }.getOrNull()
    }

    /** Resolves and caches curated free LibriVox audiobooks for Home. */
    suspend fun freeShelves(context: Context): List<HomeSection> = withContext(Dispatchers.IO) {
        cachedShelves(context)?.takeIf { it.isNotEmpty() }?.let { return@withContext it }
        val lang = AudiobookMatch.languageName(Locale.getDefault().toLanguageTag())
        val gate = Semaphore(4)
        val built = coroutineScope {
            classicGroups.map { (shelfTitle, classics) ->
                shelfTitle to classics.map { c ->
                    async {
                        gate.withPermit {
                            runCatching {
                                val candidates = LibriVox.searchTitle(AudiobookMatch.searchPrefix(c.title))
                                val best = AudiobookMatch.rank(c.title, listOf(c.author), candidates, lang).firstOrNull()
                                    ?: return@runCatching null
                                // Fetch archive item cover cleanly if summary lacked one.
                                val full = if (best.cover.isBlank()) LibriVox.book(best.id) ?: best else best
                                memoryBooks[full.id] = full
                                full
                            }.onFailure { Log.w(TAG, "resolve ${c.title}: ${it.message}") }.getOrNull()
                        }
                    }
                }
            }.map { (shelfTitle, jobs) -> shelfTitle to jobs.awaitAll().filterNotNull() }
        }.filter { it.second.isNotEmpty() }

        if (built.isNotEmpty()) {
            val out = JSONObject().put("at", System.currentTimeMillis()).put(
                "shelves",
                JSONArray().apply {
                    built.forEach { (title, list) ->
                        put(JSONObject().put("title", title).put("items", JSONArray().apply {
                            list.forEach { b ->
                                put(JSONObject()
                                    .put("id", b.id)
                                    .put("title", b.title)
                                    .put("author", b.authorLine)
                                    .put("cover", b.cover)
                                    .put("desc", b.description.take(240))
                                    .put("durMs", b.totalSeconds * 1000L))
                            }
                        }))
                    }
                },
            )
            prefs(context).edit().putString(SHELVES_KEY, out.toString()).apply()
        }

        built.mapIndexed { i, (shelfTitle, list) ->
            HomeSection(
                title = shelfTitle,
                sectionUri = "potify:free-audiobooks:$i",
                items = list.map { b ->
                    HomeItem.Show(
                        id = "$LV_PREFIX${b.id}",
                        name = b.title,
                        imageUrl = b.cover,
                        subtitle = b.authorLine,
                        isEpisode = false,
                        uri = "spotify:audiobook:$LV_PREFIX${b.id}",
                        description = b.description.take(240),
                        durationMs = b.totalSeconds * 1000L,
                        isPaid = false,
                    )
                },
            )
        }
    }

    /** Loads a LibriVox recording (with chapters) directly by recording id. */
    suspend fun loadBook(recordingId: String): LibriVoxBook? = withContext(Dispatchers.IO) {
        val clean = recordingId.removePrefix("spotify:audiobook:").removePrefix(LV_PREFIX).trim()
        if (clean.isBlank()) return@withContext null
        memoryBooks[clean]?.takeIf { it.chapters.isNotEmpty() }?.let { return@withContext it }
        runCatching { LibriVox.book(clean) }.getOrNull()?.also { memoryBooks[clean] = it }
    }

    /** Finds a free public-domain LibriVox recording matching [title] and [authors], if one exists. */
    suspend fun match(context: Context, title: String, authors: List<String>, cacheKey: String): Match =
        withContext(Dispatchers.IO) {
            if (title.isBlank()) return@withContext Match.NotFree
            val p = prefs(context)
            val key = "match:$cacheKey"
            val cached = p.getString(key, null)?.let { raw -> runCatching { JSONObject(raw) }.getOrNull() }
            if (cached != null) {
                val at = cached.optLong("at")
                val recId = cached.optString("recId")
                val ttl = if (recId.isNotBlank()) MATCH_TTL_MS else MISS_TTL_MS
                if (System.currentTimeMillis() - at < ttl) {
                    if (recId.isBlank()) return@withContext Match.NotFree
                    loadBook(recId)?.let { return@withContext Match.Free(it, emptyList()) }
                }
            }
            val lang = AudiobookMatch.languageName(Locale.getDefault().toLanguageTag())
            try {
                val byTitle = LibriVox.searchTitle(AudiobookMatch.searchPrefix(title))
                var ranked = AudiobookMatch.rank(title, authors, byTitle, lang)
                if (ranked.isEmpty() && authors.isNotEmpty()) {
                    val surname = authors.first().trim().substringAfterLast(' ')
                    if (surname.length >= 3) {
                        ranked = AudiobookMatch.rank(title, authors, LibriVox.searchAuthor(surname), lang)
                    }
                }
                val bestSummary = ranked.firstOrNull()
                if (bestSummary == null) {
                    p.edit().putString(key, JSONObject().put("at", System.currentTimeMillis()).put("recId", "").toString()).apply()
                    return@withContext Match.NotFree
                }
                val full = loadBook(bestSummary.id) ?: bestSummary
                p.edit().putString(key, JSONObject().put("at", System.currentTimeMillis()).put("recId", full.id).toString()).apply()
                Match.Free(full, ranked.drop(1).take(8))
            } catch (_: LibriVox.Unavailable) {
                Match.Unavailable
            }
        }

    /** Plays a free LibriVox audiobook starting at [chapterIndex] using Potify's LocalPlayer. */
    fun playChapters(book: LibriVoxBook, coverFallback: String, chapterIndex: Int) {
        if (book.chapters.isEmpty()) return
        val cover = book.cover.ifBlank { coverFallback }
        val list = book.chapters.map { ch ->
            LocalTrack(
                id = ("lv:${book.id}:${ch.number}").hashCode().toLong() and 0x7fffffffL,
                uri = Uri.parse(ch.url),
                title = ch.title.ifBlank { "Chapter ${ch.number}" },
                artist = book.authorLine.ifBlank { "LibriVox" },
                album = book.title,
                durationMs = ch.durationMs,
                artUri = Uri.parse(cover),
                speech = true,
                mimeType = "audio/mpeg",
            )
        }
        LocalPlayer.play(
            list = list,
            index = chapterIndex.coerceIn(0, list.lastIndex),
            shuffle = false,
            context = book.title,
            contextUri = "spotify:audiobook:$LV_PREFIX${book.id}",
        )
    }
}
