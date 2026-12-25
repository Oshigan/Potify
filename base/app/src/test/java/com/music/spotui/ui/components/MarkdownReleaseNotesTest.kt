package com.music.spotui.ui.components

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MarkdownReleaseNotesTest {
    @Test fun parsesHeadingsBulletsDividersAndParagraphs() {
        val raw = """
            ## What's New
            --
            - **Fast playback**: Improved startup speed.
              - Nested *detail* with `code`
            ---
            See [Release notes](https://example.com) for more.
        """.trimIndent()
        val blocks = parseReleaseNotes(raw)
        assertEquals(6, blocks.size)
        assertEquals(ReleaseNoteBlock.Heading(2, "What's New"), blocks[0])
        assertEquals(ReleaseNoteBlock.Divider, blocks[1])
        assertEquals(ReleaseNoteBlock.Bullet(0, "•", "**Fast playback**: Improved startup speed."), blocks[2])
        assertEquals(ReleaseNoteBlock.Bullet(1, "•", "Nested *detail* with `code`"), blocks[3])
        assertEquals(ReleaseNoteBlock.Divider, blocks[4])
        assertEquals(ReleaseNoteBlock.Paragraph("See [Release notes](https://example.com) for more."), blocks[5])
    }

    @Test fun parsesInlineBoldItalicCodeAndLinksCleanly() {
        val spans = parseInlineMarkdown("**Bold** and *italic* with `flac` — [Repo](https://github.com/amorish/Potify)")
        val joined = spans.joinToString("") { it.text }
        assertEquals("Bold and italic with flac — Repo", joined)
        assertTrue(spans.any { it.text == "Bold" && it.bold })
        assertTrue(spans.any { it.text == "italic" && it.italic })
        assertTrue(spans.any { it.text == "flac" && it.code })
    }

    @Test fun stripsLeadingWhatsNewAndParsesCompactHeadings() {
        val raw = "### What's new\n\n##Features\n- **Clips**: Fast previews."
        val stripped = stripLeadingWhatsNewHeading(raw)
        assertEquals("##Features\n- **Clips**: Fast previews.", stripped)
        val blocks = parseReleaseNotes(stripped)
        assertEquals(ReleaseNoteBlock.Heading(2, "Features"), blocks[0])
        assertEquals(ReleaseNoteBlock.Bullet(0, "•", "**Clips**: Fast previews."), blocks[1])
    }
}
