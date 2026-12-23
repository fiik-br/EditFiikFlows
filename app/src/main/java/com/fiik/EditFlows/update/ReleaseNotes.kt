package com.fiik.EditFlows.update

/** Um bloco de texto das notas de release (Markdown simplificado). */
sealed class NoteBlock {
    data class Heading(val level: Int, val text: String) : NoteBlock()
    data class Bullet(val marker: String, val text: String) : NoteBlock()
    data class Paragraph(val text: String) : NoteBlock()
}

/** Trecho inline com estilo (negrito/código). */
data class InlineSegment(
    val text: String,
    val bold: Boolean = false,
    val code: Boolean = false
)

/**
 * Parser de Markdown simplificado para as notas das releases do GitHub.
 * Suporta títulos (#), listas (-, *, + e numeradas), parágrafos, **negrito**,
 * `código` e links [rótulo](url) (mostra só o rótulo).
 */
object ReleaseNotes {
    private val HEADING = Regex("^(#{1,6})\\s+(.*)$")
    private val BULLET = Regex("^([-*+])\\s+(.*)$")
    private val NUMBERED = Regex("^(\\d+)[.)]\\s+(.*)$")

    fun parse(markdown: String): List<NoteBlock> {
        val blocks = mutableListOf<NoteBlock>()
        val paragraph = StringBuilder()

        fun flushParagraph() {
            if (paragraph.isNotEmpty()) {
                blocks.add(NoteBlock.Paragraph(paragraph.toString().trim()))
                paragraph.clear()
            }
        }

        for (rawLine in markdown.replace("\r\n", "\n").replace('\r', '\n').split('\n')) {
            val line = rawLine.trim()
            if (line.isEmpty()) {
                flushParagraph()
                continue
            }
            if (line == "---" || line == "***" || line == "___") {
                flushParagraph()
                continue
            }
            val heading = HEADING.matchEntire(line)
            if (heading != null) {
                flushParagraph()
                val text = heading.groupValues[2].trim().trimEnd('#').trim()
                if (text.isNotEmpty()) {
                    blocks.add(NoteBlock.Heading(heading.groupValues[1].length, text))
                }
                continue
            }
            val bullet = BULLET.matchEntire(line)
            if (bullet != null) {
                flushParagraph()
                blocks.add(NoteBlock.Bullet("•", bullet.groupValues[2].trim()))
                continue
            }
            val numbered = NUMBERED.matchEntire(line)
            if (numbered != null) {
                flushParagraph()
                blocks.add(NoteBlock.Bullet(numbered.groupValues[1] + ".", numbered.groupValues[2].trim()))
                continue
            }
            if (paragraph.isNotEmpty()) paragraph.append(' ')
            paragraph.append(line)
        }
        flushParagraph()
        return blocks
    }

    fun parseInline(text: String): List<InlineSegment> {
        val out = mutableListOf<InlineSegment>()
        parseInlineInto(text, bold = false, out = out)
        return out
    }

    private fun parseInlineInto(text: String, bold: Boolean, out: MutableList<InlineSegment>) {
        val plain = StringBuilder()
        fun flush() {
            if (plain.isNotEmpty()) {
                out.add(InlineSegment(plain.toString(), bold = bold))
                plain.clear()
            }
        }
        var i = 0
        while (i < text.length) {
            val c = text[i]
            if (c == '`') {
                val end = text.indexOf('`', i + 1)
                if (end > i + 1) {
                    flush()
                    out.add(InlineSegment(text.substring(i + 1, end), bold = bold, code = true))
                    i = end + 1
                    continue
                }
            }
            if (c == '*' && i + 1 < text.length && text[i + 1] == '*') {
                val end = text.indexOf("**", i + 2)
                if (end > i + 2) {
                    flush()
                    parseInlineInto(text.substring(i + 2, end), bold = true, out = out)
                    i = end + 2
                    continue
                }
            }
            if (c == '[') {
                val closeLabel = text.indexOf(']', i + 1)
                if (closeLabel > i && closeLabel + 1 < text.length && text[closeLabel + 1] == '(') {
                    val closeUrl = text.indexOf(')', closeLabel + 2)
                    if (closeUrl > closeLabel) {
                        flush()
                        parseInlineInto(text.substring(i + 1, closeLabel), bold = bold, out = out)
                        i = closeUrl + 1
                        continue
                    }
                }
            }
            plain.append(c)
            i++
        }
        flush()
    }
}
