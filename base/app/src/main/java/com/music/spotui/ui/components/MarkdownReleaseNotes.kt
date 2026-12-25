package com.music.spotui.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.music.spotui.ui.theme.AppAccent
import com.music.spotui.ui.theme.AppSans
import com.music.spotui.ui.theme.AppText
import com.music.spotui.ui.theme.tone

internal sealed class ReleaseNoteBlock {
    data class Heading(val level: Int, val text: String) : ReleaseNoteBlock()
    data class Bullet(val indent: Int, val marker: String, val text: String) : ReleaseNoteBlock()
    data class Paragraph(val text: String) : ReleaseNoteBlock()
    data object Divider : ReleaseNoteBlock()
}

internal data class InlineSpan(
    val text: String,
    val bold: Boolean = false,
    val italic: Boolean = false,
    val code: Boolean = false,
)

private val HEADING_RE = Regex("""^(?:#\s+|#{2,6}\s*)(.+?)\s*#*$""")
private val DIVIDER_RE = Regex("""^(?:-{2,}|\*{3,}|_{3,})$""")
private val UNORDERED_RE = Regex("""^(\s*)[-*+•]\s+(.*)$""")
private val ORDERED_RE = Regex("""^(\s*)(\d+[.)])\s+(.*)$""")
private val HTML_COMMENT_RE = Regex("""<!--.*?-->""", RegexOption.DOT_MATCHES_ALL)
private val LINK_RE = Regex("""\[([^\]]+)]\(([^)]+)\)""")

/** Parses GitHub-style Markdown release notes into clean display blocks with no raw syntax. */
internal fun parseReleaseNotes(raw: String): List<ReleaseNoteBlock> {
    if (raw.isBlank()) return emptyList()
    val cleaned = raw.replace(HTML_COMMENT_RE, "").replace("\r\n", "\n")
    val out = ArrayList<ReleaseNoteBlock>()
    val paragraph = ArrayList<String>()

    fun flushParagraph() {
        if (paragraph.isNotEmpty()) {
            out += ReleaseNoteBlock.Paragraph(paragraph.joinToString(" "))
            paragraph.clear()
        }
    }

    for (rawLine in cleaned.lineSequence()) {
        val trimmed = rawLine.trim()
        if (trimmed.isEmpty()) {
            flushParagraph()
            continue
        }
        if (DIVIDER_RE.matches(trimmed)) {
            flushParagraph()
            if (out.isNotEmpty() && out.last() !is ReleaseNoteBlock.Divider) {
                out += ReleaseNoteBlock.Divider
            }
            continue
        }
        HEADING_RE.matchEntire(trimmed)?.let { m ->
            flushParagraph()
            val hashes = trimmed.takeWhile { it == '#' }.length
            val title = m.groupValues[1].trim()
            if (title.isNotEmpty()) {
                out += ReleaseNoteBlock.Heading(level = hashes, text = title)
            }
            continue
        }
        UNORDERED_RE.matchEntire(rawLine)?.let { m ->
            flushParagraph()
            val spaces = m.groupValues[1].count { it == ' ' } + m.groupValues[1].count { it == '\t' } * 2
            val text = m.groupValues[2].trim()
            if (text.isNotEmpty()) {
                out += ReleaseNoteBlock.Bullet(indent = (spaces / 2).coerceAtMost(2), marker = "•", text = text)
            }
            continue
        }
        ORDERED_RE.matchEntire(rawLine)?.let { m ->
            flushParagraph()
            val spaces = m.groupValues[1].count { it == ' ' } + m.groupValues[1].count { it == '\t' } * 2
            val text = m.groupValues[3].trim()
            if (text.isNotEmpty()) {
                out += ReleaseNoteBlock.Bullet(indent = (spaces / 2).coerceAtMost(2), marker = m.groupValues[2], text = text)
            }
            continue
        }
        paragraph += trimmed
    }
    flushParagraph()
    while (out.lastOrNull() is ReleaseNoteBlock.Divider) out.removeAt(out.lastIndex)
    return out
}

/** Parses inline Markdown (`**bold**`, `__bold__`, `*italic*`, `` `code` ``, `[text](url)`). */
internal fun parseInlineMarkdown(raw: String): List<InlineSpan> {
    if (raw.isEmpty()) return emptyList()
    // Convert markdown links [label](url) to label cleanly first.
    val input = raw.replace(LINK_RE) { it.groupValues[1] }
    val spans = ArrayList<InlineSpan>()
    val buf = StringBuilder()
    var bold = false
    var italic = false
    var code = false

    fun flush() {
        if (buf.isNotEmpty()) {
            spans += InlineSpan(buf.toString(), bold = bold, italic = italic, code = code)
            buf.setLength(0)
        }
    }

    var i = 0
    while (i < input.length) {
        val ch = input[i]
        if (ch == '`') {
            val end = input.indexOf('`', i + 1)
            if (end > i) {
                flush()
                code = true
                buf.append(input, i + 1, end)
                flush()
                code = false
                i = end + 1
                continue
            }
        }
        if (!code && (input.startsWith("**", i) || input.startsWith("__", i))) {
            val delim = input.substring(i, i + 2)
            if (bold || input.indexOf(delim, i + 2) > i + 1) {
                flush()
                bold = !bold
                i += 2
                continue
            }
        }
        if (!code && ch == '*') {
            val isWordBoundary = (i == 0 || !input[i - 1].isLetterOrDigit()) && i + 1 < input.length && !input[i + 1].isWhitespace()
            if (italic || (isWordBoundary && input.indexOf('*', i + 1) > i)) {
                flush()
                italic = !italic
                i++
                continue
            }
        }
        buf.append(ch)
        i++
    }
    flush()
    return spans
}

/** Formats plain text with inline Markdown spans, optionally bolding a short leading `Label:`. */
private fun buildReleaseAnnotatedString(
    raw: String,
    accentBold: Boolean = true,
): AnnotatedString = buildAnnotatedString {
    val spans = parseInlineMarkdown(raw)
    val plain = spans.joinToString("") { it.text }
    val hasExplicitBold = spans.any { it.bold }
    val leadColon = if (!hasExplicitBold && accentBold) plain.indexOf(": ").takeIf { it in 2..42 } ?: -1 else -1

    var cursor = 0
    for (s in spans) {
        val start = length
        append(s.text)
        val end = length
        if (s.bold || s.italic || s.code) {
            addStyle(
                SpanStyle(
                    color = if (s.bold || s.code) AppText else AppText.copy(alpha = 0.85f),
                    fontWeight = if (s.bold) FontWeight.SemiBold else FontWeight.Normal,
                    fontStyle = if (s.italic) FontStyle.Italic else FontStyle.Normal,
                    fontFamily = if (s.code) FontFamily.Monospace else AppSans,
                    background = if (s.code) AppText.copy(alpha = 0.08f) else androidx.compose.ui.graphics.Color.Transparent,
                ),
                start,
                end,
            )
        }
        cursor += s.text.length
    }
    if (leadColon > 0 && leadColon + 1 <= length) {
        addStyle(
            SpanStyle(color = AppText, fontWeight = FontWeight.SemiBold),
            0,
            leadColon + 1,
        )
    }
}

/** Removes a redundant leading "What's new" heading when the update screen already prints its own title. */
internal fun stripLeadingWhatsNewHeading(raw: String): String {
    val lines = raw.replace("\r\n", "\n").lines()
    val firstContentIdx = lines.indexOfFirst { it.isNotBlank() }
    if (firstContentIdx < 0) return ""
    val first = lines[firstContentIdx].trim()
    val heading = HEADING_RE.matchEntire(first)?.groupValues?.get(1)?.trim()
    val isWhatsNew = heading != null && (
        heading.equals("What's new", ignoreCase = true) ||
            heading.equals("What’s new", ignoreCase = true) ||
            heading.equals("Whats new", ignoreCase = true)
        )
    return if (isWhatsNew) lines.drop(firstContentIdx + 1).joinToString("\n").trim() else raw.trim()
}

@Composable
fun ReleaseNotesMarkdown(
    notes: String,
    modifier: Modifier = Modifier,
) {
    val blocks = remember(notes) { parseReleaseNotes(notes) }
    Column(modifier = modifier.fillMaxWidth()) {
        blocks.forEachIndexed { idx, block ->
            when (block) {
                is ReleaseNoteBlock.Heading -> {
                    val topPad = if (idx == 0) 0.dp else if (block.level <= 2) 16.dp else 12.dp
                    val size = when (block.level) {
                        1 -> 19.sp
                        2 -> 17.sp
                        else -> 15.sp
                    }
                    Text(
                        text = buildReleaseAnnotatedString(block.text, accentBold = false),
                        color = if (block.level <= 2) AppText else AppAccent,
                        fontFamily = AppSans,
                        fontWeight = FontWeight.Bold,
                        fontSize = size,
                        lineHeight = (size.value + 6f).sp,
                        modifier = Modifier.padding(top = topPad, bottom = 8.dp),
                    )
                }
                is ReleaseNoteBlock.Bullet -> {
                    val indentDp = (block.indent * 16).dp
                    Row(
                        verticalAlignment = Alignment.Top,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = indentDp, bottom = 9.dp),
                    ) {
                        Text(
                            text = if (block.indent > 0 && block.marker == "•") "◦" else block.marker,
                            color = AppAccent.copy(alpha = 0.9f),
                            fontFamily = AppSans,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 14.sp,
                            lineHeight = 20.sp,
                            modifier = Modifier.padding(start = 2.dp, end = 10.dp),
                        )
                        Text(
                            text = buildReleaseAnnotatedString(block.text),
                            color = AppText.copy(alpha = 0.80f),
                            fontFamily = AppSans,
                            fontSize = 14.sp,
                            lineHeight = 20.sp,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
                is ReleaseNoteBlock.Paragraph -> {
                    Text(
                        text = buildReleaseAnnotatedString(block.text),
                        color = AppText.copy(alpha = 0.80f),
                        fontFamily = AppSans,
                        fontSize = 14.sp,
                        lineHeight = 20.sp,
                        modifier = Modifier.padding(bottom = 10.dp),
                    )
                }
                ReleaseNoteBlock.Divider -> {
                    HorizontalDivider(
                        color = tone(0xFF2D2D2D),
                        thickness = 1.dp,
                        modifier = Modifier
                            .padding(vertical = 10.dp)
                            .clip(RoundedCornerShape(1.dp)),
                    )
                }
            }
        }
        Spacer(Modifier.height(4.dp))
    }
}
