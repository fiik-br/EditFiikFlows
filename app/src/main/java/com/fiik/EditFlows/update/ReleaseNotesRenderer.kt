package com.fiik.EditFlows.update

import android.content.Context
import android.graphics.Typeface
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.BackgroundColorSpan
import android.text.style.LeadingMarginSpan
import android.text.style.RelativeSizeSpan
import android.text.style.StyleSpan
import android.text.style.TypefaceSpan

/** Converte as notas de release em texto estilizado para o TextView do diálogo. */
object ReleaseNotesRenderer {
    fun render(context: Context, markdown: String): CharSequence {
        val blocks = ReleaseNotes.parse(markdown)
        if (blocks.isEmpty()) return ""
        val out = SpannableStringBuilder()
        val density = context.resources.displayMetrics.density
        val bulletIndent = (16 * density).toInt().coerceAtLeast(1)
        val codeBackground = 0x33888888

        blocks.forEachIndexed { index, block ->
            when (block) {
                is NoteBlock.Heading -> {
                    val start = out.length
                    appendInline(out, block.text, forceBold = true, codeBackground)
                    val end = out.length
                    val scale = when (block.level) {
                        1 -> 1.3f
                        2 -> 1.18f
                        else -> 1.08f
                    }
                    out.setSpan(RelativeSizeSpan(scale), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    out.setSpan(StyleSpan(Typeface.BOLD), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                }
                is NoteBlock.Bullet -> {
                    val start = out.length
                    out.append(block.marker).append(" ")
                    appendInline(out, block.text, forceBold = false, codeBackground)
                    val end = out.length
                    out.setSpan(
                        LeadingMarginSpan.Standard(0, bulletIndent),
                        start,
                        end,
                        Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
                    )
                }
                is NoteBlock.Paragraph -> {
                    appendInline(out, block.text, forceBold = false, codeBackground)
                }
            }
            if (index < blocks.lastIndex) {
                val next = blocks[index + 1]
                val tight = block is NoteBlock.Bullet && next is NoteBlock.Bullet
                out.append(if (tight) "\n" else "\n\n")
            }
        }
        return out
    }

    private fun appendInline(
        out: SpannableStringBuilder,
        text: String,
        forceBold: Boolean,
        codeBackground: Int
    ) {
        for (segment in ReleaseNotes.parseInline(text)) {
            val start = out.length
            out.append(segment.text)
            val end = out.length
            if (segment.bold || forceBold) {
                out.setSpan(StyleSpan(Typeface.BOLD), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
            if (segment.code) {
                out.setSpan(TypefaceSpan("monospace"), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                out.setSpan(BackgroundColorSpan(codeBackground), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
        }
    }
}
