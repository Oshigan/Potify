package com.music.spotui.ui.screens

import android.content.Context
import android.content.Intent
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.myspoti.engine.R
import app.myspoti.host.android.MyspotiRuntime
import com.bumptech.glide.integration.compose.ExperimentalGlideComposeApi
import com.bumptech.glide.integration.compose.GlideImage
import com.bumptech.glide.integration.compose.placeholder
import com.music.spotui.di.SongPlayer
import com.music.spotui.ui.components.LookSheet
import com.music.spotui.ui.components.episodeClock
import com.music.spotui.ui.theme.AppAccent
import com.music.spotui.ui.theme.AppText
import com.music.spotui.ui.theme.tone
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.longOrNull
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs

/** Live read-along transcript and show/episode details for [PodcastPlayerScreen]. */
internal data class EpWordMark(val startMs: Long, val chars: Int)
internal data class EpTranscriptLine(
    val startMs: Long,
    val text: String,
    val isMusic: Boolean = false,
    val marks: List<EpWordMark> = emptyList(),
)
internal data class EpTranscript(val lines: List<EpTranscriptLine>, val wordSynced: Boolean) {
    fun activeIndex(posMs: Long): Int {
        if (lines.isEmpty()) return -1
        var lo = 0; var hi = lines.lastIndex; var best = -1
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            if (lines[mid].startMs <= posMs) { best = mid; lo = mid + 1 } else hi = mid - 1
        }
        return best
    }

    /** Returns character range [start, end) of the active spoken word inside line [index]. */
    fun activeWordRange(index: Int, posMs: Long): IntRange? {
        val line = lines.getOrNull(index) ?: return null
        if (line.text.isEmpty() || posMs < line.startMs) return null
        if (wordSynced && line.marks.isNotEmpty()) {
            var charPos = 0
            for (i in line.marks.indices) {
                val m = line.marks[i]
                val nextAt = line.marks.getOrNull(i + 1)?.startMs ?: Long.MAX_VALUE
                val endPos = (charPos + m.chars).coerceAtMost(line.text.length)
                if (posMs in m.startMs until nextAt) {
                    val range = trimWhitespaceRange(line.text, charPos, endPos)
                    if (range != null) return range
                }
                charPos = endPos
            }
            return null
        }
        val nextLineAt = lines.getOrNull(index + 1)?.startMs ?: (line.startMs + line.text.length * 60L)
        val span = (nextLineAt - line.startMs).coerceAtLeast(1L)
        val approx = ((line.text.length * (posMs - line.startMs)) / span).toInt().coerceIn(0, line.text.lastIndex)
        var s = approx
        while (s > 0 && !line.text[s - 1].isWhitespace()) s--
        var e = approx
        while (e < line.text.length && !line.text[e].isWhitespace()) e++
        return trimWhitespaceRange(line.text, s, e)
    }
}

private fun trimWhitespaceRange(text: String, start: Int, end: Int): IntRange? {
    var s = start.coerceIn(0, text.length)
    var e = end.coerceIn(s, text.length)
    while (s < e && text[s].isWhitespace()) s++
    while (e > s && text[e - 1].isWhitespace()) e--
    return if (s < e) s until e else null
}

/** A single word span mapped into a short [EpCaptionParagraph]. */
internal data class EpWordSpan(
    val startMs: Long,
    val endMs: Long,
    val range: IntRange,
)

/** Short readable paragraph shown one at a time during podcast playback. */
internal data class EpCaptionParagraph(
    val startMs: Long,
    val endMs: Long,
    val text: String,
    val wordSpans: List<EpWordSpan>,
    val isMusic: Boolean = false,
)

/**
 * Splits an episode transcript into short, flowing paragraphs (~4-6 wrapped lines) so playback
 * displays one digestible block at a time instead of an entire scrolling transcript wall.
 */
internal fun groupIntoParagraphs(
    transcript: EpTranscript,
    maxChars: Int = 135,
    maxWords: Int = 24,
): List<EpCaptionParagraph> {
    if (transcript.lines.isEmpty()) return emptyList()
    val result = ArrayList<EpCaptionParagraph>()

    val bufText = StringBuilder()
    val bufSpans = ArrayList<EpWordSpan>()
    var bufWords = 0
    var bufStart = 0L
    var bufEnd = 0L

    fun flush() {
        val text = bufText.toString().trim()
        if (text.isNotEmpty()) {
            result += EpCaptionParagraph(
                startMs = bufStart,
                endMs = bufEnd.coerceAtLeast(bufStart),
                text = text,
                wordSpans = bufSpans.toList(),
                isMusic = false,
            )
        }
        bufText.clear()
        bufSpans.clear()
        bufWords = 0
    }

    fun wordSpansOfLine(line: EpTranscriptLine, nextLineStart: Long): List<EpWordSpan> {
        val text = line.text
        if (text.isEmpty()) return emptyList()
        if (transcript.wordSynced && line.marks.isNotEmpty()) {
            val out = ArrayList<EpWordSpan>(line.marks.size)
            var charPos = 0
            for (i in line.marks.indices) {
                val m = line.marks[i]
                val endPos = (charPos + m.chars).coerceAtMost(text.length)
                val trimmed = trimWhitespaceRange(text, charPos, endPos)
                val endAt = line.marks.getOrNull(i + 1)?.startMs
                    ?: nextLineStart.takeIf { it > m.startMs }
                    ?: (m.startMs + 600L)
                if (trimmed != null) {
                    out += EpWordSpan(m.startMs, endAt.coerceAtLeast(m.startMs), trimmed)
                }
                charPos = endPos
            }
            if (out.isNotEmpty()) return out
        }
        val words = Regex("\\S+").findAll(text).toList()
        if (words.isEmpty()) return emptyList()
        val lineEnd = nextLineStart.takeIf { it > line.startMs } ?: (line.startMs + text.length * 60L)
        val totalSpan = (lineEnd - line.startMs).coerceAtLeast(words.size * 120L)
        return words.mapIndexed { idx, match ->
            val s = line.startMs + (totalSpan * idx) / words.size
            val e = line.startMs + (totalSpan * (idx + 1)) / words.size
            EpWordSpan(s, e.coerceAtLeast(s), match.range)
        }
    }

    for (i in transcript.lines.indices) {
        val line = transcript.lines[i]
        val nextStart = transcript.lines.getOrNull(i + 1)?.startMs ?: (line.startMs + line.text.length * 60L).coerceAtLeast(line.startMs + 1_500L)
        if (line.isMusic) {
            flush()
            result += EpCaptionParagraph(
                startMs = line.startMs,
                endMs = nextStart,
                text = "♪ ${line.text}",
                wordSpans = emptyList(),
                isMusic = true,
            )
            continue
        }
        val spans = wordSpansOfLine(line, nextStart)
        if (spans.isEmpty()) {
            val clean = line.text.trim()
            if (clean.isEmpty()) continue
            if (bufText.isNotEmpty() && (bufText.length + 1 + clean.length > maxChars)) flush()
            if (bufText.isEmpty()) bufStart = line.startMs else bufText.append(' ')
            bufText.append(clean)
            bufEnd = nextStart
            continue
        }
        // Append word-by-word so even a single very long sentence wraps into clean short paragraphs.
        for (w in spans) {
            val wordText = line.text.substring(w.range)
            if (wordText.isBlank()) continue
            val addedLen = if (bufText.isEmpty()) wordText.length else bufText.length + 1 + wordText.length
            val exceeds = bufText.isNotEmpty() && (addedLen > maxChars || bufWords >= maxWords)
            if (exceeds) flush()
            if (bufText.isEmpty()) bufStart = w.startMs else bufText.append(' ')
            val startIdx = bufText.length
            bufText.append(wordText)
            bufSpans += EpWordSpan(w.startMs, w.endMs, startIdx until bufText.length)
            bufWords++
            bufEnd = w.endMs.coerceAtLeast(w.startMs)
            // Break gracefully at sentence boundaries once the paragraph already has comfortable length.
            val endsSentence = wordText.endsWith('.') || wordText.endsWith('!') || wordText.endsWith('?')
            if (endsSentence && (bufText.length >= (maxChars * 0.6f).toInt() || bufWords >= (maxWords * 0.65f).toInt())) {
                flush()
            }
        }
    }
    flush()
    return result
}

internal fun activeParagraphIndex(paragraphs: List<EpCaptionParagraph>, posMs: Long): Int {
    if (paragraphs.isEmpty()) return -1
    var lo = 0; var hi = paragraphs.lastIndex; var best = 0
    while (lo <= hi) {
        val mid = (lo + hi) ushr 1
        if (paragraphs[mid].startMs <= posMs) { best = mid; lo = mid + 1 } else hi = mid - 1
    }
    return best
}

private fun rawWordIndex(spans: List<EpWordSpan>, posMs: Long): Int {
    if (spans.isEmpty()) return -1
    var lo = 0; var hi = spans.lastIndex; var best = -1
    while (lo <= hi) {
        val mid = (lo + hi) ushr 1
        if (spans[mid].startMs <= posMs) { best = mid; lo = mid + 1 } else hi = mid - 1
    }
    return best
}

/**
 * Forward-only active word selector: ignores tiny timestamp jitter or overlapping marks so the
 * highlight box never jumps backwards. Resets only after an explicit backwards seek (> 1.2 s).
 */
internal fun monotonicWordIndex(
    spans: List<EpWordSpan>,
    posMs: Long,
    lastIdx: Int,
    lastPosMs: Long,
): Int {
    val raw = rawWordIndex(spans, posMs)
    if (posMs + 1_200L < lastPosMs) return raw
    return if (lastIdx < 0) raw else maxOf(lastIdx, raw)
}

internal data class EpPlayerExtras(
    val episodeId: String,
    val title: String = "",
    val description: String = "",
    val releaseIso: String = "",
    val durationMs: Long = 0L,
    val showId: String = "",
    val showName: String = "",
    val showPublisher: String = "",
    val showCover: String = "",
    val showDescription: String = "",
    val transcript: EpTranscript? = null,
)

internal object PodcastExtrasLoader {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    private fun JsonElement?.obj(): JsonObject? = this as? JsonObject
    private fun JsonElement?.arr(): JsonArray? = this as? JsonArray
    private fun JsonObject.at(path: String): JsonElement? {
        var node: JsonElement? = this
        for (k in path.split('.')) node = (node as? JsonObject)?.get(k) ?: return null
        return node?.takeIf { it !is JsonNull }
    }
    private fun JsonObject.str(path: String): String? = (at(path) as? JsonPrimitive)?.takeIf { it.isString || it.longOrNull != null }?.content
    private fun JsonObject.long(path: String): Long? = (at(path) as? JsonPrimitive)?.let { it.longOrNull ?: it.doubleOrNull?.toLong() ?: it.content.toLongOrNull() }
    private fun JsonObject.list(path: String): List<JsonObject> = at(path).arr()?.mapNotNull { it.obj() }.orEmpty()

    private val cache = java.util.concurrent.ConcurrentHashMap<String, EpPlayerExtras>()

    suspend fun load(episodeUri: String, fallbackDurationMs: Long): EpPlayerExtras? = withContext(Dispatchers.IO) {
        if (!episodeUri.startsWith("spotify:episode:") && !episodeUri.startsWith("spotify:chapter:")) return@withContext null
        val epId = episodeUri.substringAfterLast(':')
        if (epId.isBlank()) return@withContext null
        cache[epId]?.let { return@withContext it }

        val result = coroutineScope {
            val epDef = async { runCatching { MyspotiRuntime.api.podcasts.episode(episodeUri) }.getOrNull() }
            val trDef = async {
                if (!episodeUri.startsWith("spotify:episode:")) null
                else runCatching {
                    val (code, body) = MyspotiRuntime.spotify.http.send(
                        "GET",
                        "https://spclient.wg.spotify.com/transcript-read-along/v2/episode/$epId?format=json&maxSentenceLength=100&excludeCC=false",
                    )
                    if (code in 200..299) parseTranscript(body) else null
                }.getOrNull()
            }

            val ep = epDef.await()
            val showUri = ep?.show?.uri.orEmpty()
            val show = if (showUri.startsWith("spotify:show:")) {
                runCatching { MyspotiRuntime.api.podcasts.show(showUri) }.getOrNull()
            } else null
            val dur = ep?.durationMs?.takeIf { it > 0L } ?: fallbackDurationMs

            EpPlayerExtras(
                episodeId = epId,
                title = ep?.name.orEmpty(),
                description = ep?.description.orEmpty(),
                releaseIso = ep?.releaseDate.orEmpty(),
                durationMs = dur,
                showId = showUri.substringAfterLast(':'),
                showName = show?.name?.ifBlank { ep?.show?.name.orEmpty() } ?: ep?.show?.name.orEmpty(),
                showPublisher = show?.publisher.orEmpty(),
                showCover = show?.images?.maxByOrNull { it.width ?: 0 }?.url ?: ep?.show?.images?.maxByOrNull { it.width ?: 0 }?.url.orEmpty(),
                showDescription = show?.description.orEmpty(),
                transcript = trDef.await(),
            )
        }
        cache[epId] = result
        result
    }

    internal fun parseTranscript(body: String): EpTranscript? {
        val root = runCatching { json.parseToJsonElement(body).obj() }.getOrNull() ?: return null
        val lines = ArrayList<EpTranscriptLine>()
        for (section in root.list("section")) {
            val start = section.long("startMs") ?: section.long("text.sentence.startMs") ?: 0L
            val sentence = section.at("text.sentence").obj()
            val music = section.str("musicClosedCaption.text")
            when {
                sentence != null -> {
                    val text = sentence.str("text").orEmpty().trim()
                    if (text.isEmpty()) continue
                    val marks = sentence.list("highlight").mapNotNull { h ->
                        val at = h.long("startMs") ?: return@mapNotNull null
                        EpWordMark(at, (h.long("numChars") ?: 0L).toInt().coerceAtLeast(0))
                    }
                    lines += EpTranscriptLine(sentence.long("startMs")?.takeIf { it > 0L } ?: start, text, false, marks)
                }
                !music.isNullOrBlank() -> lines += EpTranscriptLine(start, music.trim(), isMusic = true)
            }
        }
        if (lines.isEmpty()) return null
        lines.sortBy { it.startMs }
        val status = root.str("timeSyncedStatus").orEmpty()
        val wordSynced = status == "SYLLABLE_SYNCED" || status == "2" || lines.any { it.marks.isNotEmpty() }
        return EpTranscript(lines, wordSynced)
    }
}

/**
 * Focused short-paragraph podcast captions:
 * - Shows one short paragraph at a time with calm editorial transitions.
 * - Active word sits on a sharp square-corner highlighter box that strictly advances forward.
 * - All non-active words (upcoming & previously played) use a background-derived muted shade
 *   matching Potify's lyrics palette ([secondaryShade]).
 */
@Composable
internal fun LiveCaptionsView(
    transcript: EpTranscript,
    positionMs: Long,
    backgroundColor: Color,
    highlightColor: Color,
    modifier: Modifier = Modifier,
) {
    val paragraphs = remember(transcript) { groupIntoParagraphs(transcript) }
    if (paragraphs.isEmpty()) return
    val paraIdx = activeParagraphIndex(paragraphs, positionMs).coerceIn(0, paragraphs.lastIndex)
    val inactiveColor = remember(backgroundColor) { secondaryShade(backgroundColor, Color.White) }

    Box(
        contentAlignment = Alignment.CenterStart,
        modifier = modifier.padding(horizontal = 24.dp, vertical = 16.dp),
    ) {
        AnimatedContent(
            targetState = paraIdx,
            transitionSpec = {
                val forward = targetState >= initialState
                val enter = fadeIn(tween(220)) + slideInVertically(tween(260, easing = FastOutSlowInEasing)) {
                    if (forward) it / 12 else -it / 12
                }
                val exit = fadeOut(tween(150)) + slideOutVertically(tween(190, easing = FastOutSlowInEasing)) {
                    if (forward) -it / 12 else it / 12
                }
                enter togetherWith exit
            },
            label = "captionParagraph",
        ) { shownIdx ->
            val paragraph = paragraphs[shownIdx]
            val isCurrentPara = shownIdx == paraIdx
            CaptionParagraphText(
                paragraph = paragraph,
                positionMs = when {
                    isCurrentPara -> positionMs
                    shownIdx < paraIdx -> paragraph.endMs + 1L
                    else -> paragraph.startMs - 1L
                },
                inactiveColor = inactiveColor,
                highlightColor = highlightColor,
                onSeek = { targetMs -> SongPlayer.seekTo(targetMs) },
            )
        }
    }
}

private class CaptionWordProgress(var lastIdx: Int = -1, var lastPosMs: Long = Long.MIN_VALUE)

@Composable
private fun CaptionParagraphText(
    paragraph: EpCaptionParagraph,
    positionMs: Long,
    inactiveColor: Color,
    highlightColor: Color,
    onSeek: (Long) -> Unit,
) {
    val progress = remember(paragraph) { CaptionWordProgress() }
    val wordIdx = remember(paragraph, positionMs) {
        val next = monotonicWordIndex(paragraph.wordSpans, positionMs, progress.lastIdx, progress.lastPosMs)
        progress.lastIdx = next
        progress.lastPosMs = positionMs
        next
    }

    val activeSpan = paragraph.wordSpans.getOrNull(wordIdx)
    val density = LocalDensity.current
    val padX = with(density) { 4.dp.toPx() }
    val padY = with(density) { 2.dp.toPx() }

    var layoutResult by remember(paragraph.text) { mutableStateOf<TextLayoutResult?>(null) }
    val targetRect: Rect? = remember(layoutResult, activeSpan, padX, padY) {
        val res = layoutResult ?: return@remember null
        val span = activeSpan ?: return@remember null
        val r = span.range
        if (r.first < 0 || r.last >= paragraph.text.length) return@remember null
        val startLine = res.getLineForOffset(r.first)
        val endOffset = if (res.getLineForOffset(r.last) != startLine) {
            (res.getLineEnd(startLine, visibleEnd = true) - 1).coerceAtLeast(r.first)
        } else r.last
        val firstBox = runCatching { res.getBoundingBox(r.first) }.getOrNull() ?: return@remember null
        val lastBox = runCatching { res.getBoundingBox(endOffset) }.getOrNull() ?: firstBox
        val top = res.getLineTop(startLine) + padY
        val bottom = res.getLineBottom(startLine) - padY
        val left = minOf(firstBox.left, lastBox.left) - padX
        val right = maxOf(firstBox.right, lastBox.right) + padX
        if (right <= left || bottom <= top) null else Rect(left, top, right, bottom)
    }

    val animLeft = remember(paragraph) { Animatable(0f) }
    val animTop = remember(paragraph) { Animatable(0f) }
    val animRight = remember(paragraph) { Animatable(0f) }
    val animBottom = remember(paragraph) { Animatable(0f) }
    var hasBox by remember(paragraph) { mutableStateOf(false) }

    LaunchedEffect(targetRect) {
        val rect = targetRect ?: run {
            hasBox = false
            return@LaunchedEffect
        }
        val sameLineForward = hasBox &&
            abs(rect.top - animTop.value) < 6f &&
            rect.left >= animLeft.value - 2f
        if (sameLineForward) {
            val spec = tween<Float>(durationMillis = 120, easing = FastOutSlowInEasing)
            launch { animLeft.animateTo(rect.left, spec) }
            launch { animRight.animateTo(rect.right, spec) }
            launch { animTop.animateTo(rect.top, spec) }
            launch { animBottom.animateTo(rect.bottom, spec) }
        } else {
            // Line wrap or paragraph entry: snap to the new word's left edge and wipe forward cleanly.
            animLeft.snapTo(rect.left)
            animTop.snapTo(rect.top)
            animBottom.snapTo(rect.bottom)
            animRight.snapTo(rect.left)
            hasBox = true
            animRight.animateTo(rect.right, tween(durationMillis = 125, easing = FastOutSlowInEasing))
        }
    }

    val playedColor = remember(inactiveColor) { lerp(Color.White, inactiveColor, 0.28f) }
    val annotated = remember(paragraph.text, activeSpan, wordIdx, inactiveColor, playedColor) {
        buildAnnotatedString {
            append(paragraph.text)
            addStyle(SpanStyle(color = inactiveColor), 0, paragraph.text.length)
            if (activeSpan != null && activeSpan.range.first >= 0 && activeSpan.range.last < paragraph.text.length) {
                if (activeSpan.range.first > 0) {
                    addStyle(SpanStyle(color = playedColor), 0, activeSpan.range.first)
                }
                addStyle(SpanStyle(color = Color.White), activeSpan.range.first, activeSpan.range.last + 1)
            } else if (paragraph.wordSpans.isNotEmpty() && wordIdx >= paragraph.wordSpans.lastIndex && positionMs > paragraph.endMs) {
                addStyle(SpanStyle(color = playedColor), 0, paragraph.text.length)
            } else if (paragraph.isMusic && positionMs >= paragraph.startMs) {
                addStyle(SpanStyle(color = if (positionMs <= paragraph.endMs) Color.White else playedColor), 0, paragraph.text.length)
            }
        }
    }

    Text(
        text = annotated,
        fontSize = 27.sp,
        lineHeight = 37.sp,
        fontWeight = FontWeight.Bold,
        fontStyle = if (paragraph.isMusic) FontStyle.Italic else FontStyle.Normal,
        onTextLayout = { layoutResult = it },
        modifier = Modifier
            .fillMaxWidth()
            .pointerInput(paragraph) {
                detectTapGestures { offset ->
                    val res = layoutResult ?: return@detectTapGestures
                    val charOffset = res.getOffsetForPosition(offset)
                    val hit = paragraph.wordSpans.firstOrNull { charOffset in it.range }
                    val target = hit?.startMs ?: paragraph.startMs
                    progress.lastIdx = paragraph.wordSpans.indexOfFirst { it.startMs >= target }
                    progress.lastPosMs = target
                    onSeek(target)
                }
            }
            .drawWithContent {
                if (hasBox && animRight.value > animLeft.value && animBottom.value > animTop.value) {
                    drawRect(
                        color = highlightColor,
                        topLeft = Offset(animLeft.value, animTop.value),
                        size = Size(animRight.value - animLeft.value, animBottom.value - animTop.value),
                    )
                }
                drawContent()
            },
    )
}

/** Episode Share Sheet with Full episode and Plays from M:SS tabs. */
@OptIn(ExperimentalGlideComposeApi::class, ExperimentalMaterial3Api::class)
@Composable
internal fun EpisodeShareSheet(
    context: Context,
    episodeUri: String,
    title: String,
    showName: String,
    coverUrl: String,
    durationMs: Long,
    positionMs: Long,
    tintColor: Color,
    onDismiss: () -> Unit,
) {
    var tab by remember { mutableIntStateOf(0) }
    val id = episodeUri.substringAfterLast(':')
    val fromLabel = episodeClock(positionMs)
    val tabs = listOf(
        stringResource(R.string.episode_share_full),
        stringResource(R.string.episode_share_from_now, fromLabel),
    )

    val shareFooter = when (tab) {
        1 -> "Episode · Plays from $fromLabel"
        else -> "Episode · ${((durationMs + 30_000L) / 60_000L).coerceAtLeast(1L)} min"
    }
    val shareLink = when (tab) {
        1 -> "https://open.spotify.com/episode/$id?t=${positionMs / 1000L}"
        else -> "https://open.spotify.com/episode/$id"
    }

    LookSheet(onDismissRequest = onDismiss, containerColor = tone(0xFF1F1F1F)) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(tintColor.copy(alpha = 0.92f))
                    .padding(18.dp),
            ) {
                Column {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        GlideImage(
                            model = coverUrl,
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            failure = placeholder(R.drawable.placeholder),
                            modifier = Modifier.size(64.dp).clip(RoundedCornerShape(8.dp)),
                        )
                        Column(Modifier.padding(start = 14.dp).weight(1f)) {
                            Text(
                                title,
                                color = Color.White,
                                fontSize = 15.5.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                showName,
                                color = Color.White.copy(alpha = 0.78f),
                                fontSize = 13.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(top = 2.dp),
                            )
                        }
                    }
                    Spacer(Modifier.height(18.dp))
                    Row(
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("Potify", color = Color.White.copy(alpha = 0.9f), fontSize = 12.5.sp, fontWeight = FontWeight.Bold)
                        Text(shareFooter, color = Color.White.copy(alpha = 0.8f), fontSize = 12.sp)
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(50))
                    .background(tone(0xFF2D2D2D))
                    .padding(3.dp),
            ) {
                tabs.forEachIndexed { i, label ->
                    val on = tab == i
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(50))
                            .background(if (on) Color.White else Color.Transparent)
                            .clickable { tab = i }
                            .padding(vertical = 8.dp, horizontal = 6.dp),
                    ) {
                        Text(
                            label,
                            color = if (on) Color.Black else AppText.copy(alpha = 0.8f),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
            Spacer(Modifier.height(18.dp))
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(50))
                    .background(AppAccent)
                    .clickable {
                        val send = Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            putExtra(Intent.EXTRA_TEXT, "$title — $showName\n$shareLink")
                        }
                        runCatching { context.startActivity(Intent.createChooser(send, context.getString(R.string.a11y_share))) }
                        onDismiss()
                    }
                    .padding(vertical = 13.dp),
            ) {
                Text(stringResource(R.string.a11y_share), color = Color.Black, fontSize = 14.5.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}

internal fun formatEpisodeReleaseDate(iso: String): String {
    if (iso.isBlank()) return ""
    return runCatching {
        val d = Instant.parse(iso).atZone(ZoneId.systemDefault()).toLocalDate()
        d.format(DateTimeFormatter.ofPattern("d MMM yyyy", Locale.getDefault()))
    }.getOrElse {
        runCatching {
            val d = java.time.LocalDate.parse(iso.take(10))
            d.format(DateTimeFormatter.ofPattern("d MMM yyyy", Locale.getDefault()))
        }.getOrDefault("")
    }
}
