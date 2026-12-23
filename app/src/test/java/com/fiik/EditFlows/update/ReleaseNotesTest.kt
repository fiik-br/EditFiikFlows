package com.fiik.EditFlows.update

import org.junit.Assert.assertEquals
import org.junit.Test

class ReleaseNotesTest {
    @Test
    fun `parse identifica titulos listas e paragrafos`() {
        val markdown = """
            ## Novidades

            - **Botão de atualização in-app**: na tela de projetos.
            - Baixa o APK e abre o instalador.

            Texto final.
        """.trimIndent()
        val blocks = ReleaseNotes.parse(markdown)
        assertEquals(4, blocks.size)
        assertEquals(NoteBlock.Heading(2, "Novidades"), blocks[0])
        assertEquals(NoteBlock.Bullet("•", "**Botão de atualização in-app**: na tela de projetos."), blocks[1])
        assertEquals(NoteBlock.Bullet("•", "Baixa o APK e abre o instalador."), blocks[2])
        assertEquals(NoteBlock.Paragraph("Texto final."), blocks[3])
    }

    @Test
    fun `parse suporta listas numeradas e outros marcadores`() {
        val blocks = ReleaseNotes.parse("1. Primeiro\n2) Segundo\n* Asterisco\n+ Mais\n")
        assertEquals(
            listOf(
                NoteBlock.Bullet("1.", "Primeiro"),
                NoteBlock.Bullet("2.", "Segundo"),
                NoteBlock.Bullet("•", "Asterisco"),
                NoteBlock.Bullet("•", "Mais")
            ),
            blocks
        )
    }

    @Test
    fun `parse junta linhas soltas em um paragrafo e ignora reguas`() {
        val blocks = ReleaseNotes.parse("linha um\nlinha dois\n\n---\n\noutro")
        assertEquals(
            listOf(NoteBlock.Paragraph("linha um linha dois"), NoteBlock.Paragraph("outro")),
            blocks
        )
    }

    @Test
    fun `parse reconhece niveis de titulo e remove cerquilhas finais`() {
        assertEquals(
            listOf(NoteBlock.Heading(1, "Título"), NoteBlock.Heading(3, "Sub")),
            ReleaseNotes.parse("# Título\n### Sub ###")
        )
    }

    @Test
    fun `parse retorna vazio para texto vazio`() {
        assertEquals(emptyList<NoteBlock>(), ReleaseNotes.parse("   \n\n  "))
    }

    @Test
    fun `parseInline separa negrito codigo e link`() {
        val segments = ReleaseNotes.parseInline("Veja **isso** e `código` em [GitHub](https://github.com)")
        assertEquals(
            listOf(
                InlineSegment("Veja "),
                InlineSegment("isso", bold = true),
                InlineSegment(" e "),
                InlineSegment("código", code = true),
                InlineSegment(" em "),
                InlineSegment("GitHub")
            ),
            segments
        )
    }

    @Test
    fun `parseInline mantem marcadores sem par como texto`() {
        val segments = ReleaseNotes.parseInline("2 * 3 = 6 e `solo")
        assertEquals(listOf(InlineSegment("2 * 3 = 6 e `solo")), segments)
    }

    @Test
    fun `parseInline suporta codigo dentro de negrito`() {
        val segments = ReleaseNotes.parseInline("**use `mask.png`**")
        assertEquals(
            listOf(
                InlineSegment("use ", bold = true),
                InlineSegment("mask.png", bold = true, code = true)
            ),
            segments
        )
    }
}
