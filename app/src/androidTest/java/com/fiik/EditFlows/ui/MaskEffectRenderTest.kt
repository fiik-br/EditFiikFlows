package com.fiik.EditFlows.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.view.View
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.fiik.EditFlows.model.TextLayer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Valida o efeito "texto atrás do objeto": com a máscara cobrindo a imagem,
 * o foreground (imagem recortada) desenha por cima do texto, então o pixel
 * central volta a ser a cor do fundo. Sem o efeito, o texto aparece.
 */
@RunWith(AndroidJUnit4::class)
class MaskEffectRenderTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context get() = instrumentation.targetContext

    private fun layout(view: EditorView, size: Int) {
        view.measure(
            View.MeasureSpec.makeMeasureSpec(size, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(size, View.MeasureSpec.EXACTLY)
        )
        view.layout(0, 0, size, size)
    }

    private fun redBackground(): Bitmap {
        val bg = Bitmap.createBitmap(200, 200, Bitmap.Config.ARGB_8888)
        Canvas(bg).drawColor(Color.RED)
        return bg
    }

    private fun fullMask(): Bitmap {
        val mask = Bitmap.createBitmap(200, 200, Bitmap.Config.ARGB_8888)
        Canvas(mask).drawColor(Color.WHITE)
        return mask
    }

    private fun bigWhiteText(): TextLayer = TextLayer.create(1L, 200, 200).copy(
        text = "W",
        textSizePx = 320f,
        color = Color.WHITE
    )

    private fun render(view: EditorView): Bitmap {
        val bmp = Bitmap.createBitmap(200, 200, Bitmap.Config.ARGB_8888)
        view.draw(Canvas(bmp))
        return bmp
    }

    private fun hasWhitePixelInRow(bmp: Bitmap, row: Int): Boolean {
        for (x in 0 until bmp.width) {
            val px = bmp.getPixel(x, row)
            if (Color.red(px) > 200 && Color.green(px) > 200 && Color.blue(px) > 200) return true
        }
        return false
    }

    @Test
    fun fullMaskEffectOnDrawsSubjectOverText() {
        val bg = redBackground()
        val mask = fullMask()
        val layer = bigWhiteText()

        var centerOn = 0
        instrumentation.runOnMainSync {
            val view = EditorView(context)
            view.setContent(bg, listOf(layer), 1L)
            view.setMask(mask, true)
            layout(view, 200)
            centerOn = render(view).getPixel(100, 100)
        }
        // Máscara cheia + efeito ligado: o foreground vermelho cobre o texto no centro.
        assertEquals("objeto deveria cobrir o texto", Color.RED, centerOn)
    }

    @Test
    fun effectOffRendersTextOnTop() {
        val bg = redBackground()
        val layer = bigWhiteText()

        var whiteInCenterRow = false
        instrumentation.runOnMainSync {
            val view = EditorView(context)
            view.setContent(bg, listOf(layer), 1L)
            // Sem máscara/efeito: só o texto sobre o fundo.
            layout(view, 200)
            whiteInCenterRow = hasWhitePixelInRow(render(view), 100)
        }
        assertTrue("texto branco deveria aparecer na linha central", whiteInCenterRow)
    }

    @Test
    fun emptyMaskWithEffectOnLeavesTextVisible() {
        val bg = redBackground()
        val emptyMask = Bitmap.createBitmap(200, 200, Bitmap.Config.ARGB_8888)
        val layer = bigWhiteText()

        var whiteInCenterRow = false
        instrumentation.runOnMainSync {
            val view = EditorView(context)
            view.setContent(bg, listOf(layer), 1L)
            view.setMask(emptyMask, true) // máscara vazia → nada recorta
            layout(view, 200)
            whiteInCenterRow = hasWhitePixelInRow(render(view), 100)
        }
        assertTrue("com máscara vazia o texto deveria continuar visível", whiteInCenterRow)
    }
}
