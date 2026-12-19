package com.fiik.EditFlows.color

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import android.graphics.Shader
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View

/**
 * Seletor HSV completo: quadrado de saturação/valor, barra de matiz e barra
 * de transparência. Não usa bibliotecas externas e funciona com toque único.
 */
class ColorPickerView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    var onColorChanged: ((Int) -> Unit)? = null

    private val density = resources.displayMetrics.density
    private val barHeight = 22f * density
    private val gap = 12f * density
    private val innerPadding = 4f * density
    private val corner = 8f * density
    private val selectorRadius = 7f * density

    private val svRect = RectF()
    private val hueRect = RectF()
    private val alphaRect = RectF()
    private val clipPath = Path()
    private val checkerPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val svPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val huePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val alphaPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val selectorPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2f * density
        color = Color.WHITE
    }
    private val selectorShadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 3f * density
        color = 0x66000000
    }
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1f * density
        color = 0x33FFFFFF
    }

    private var hue = 0f
    private var saturation = 0f
    private var value = 1f
    private var alpha = 255
    private var activeRegion = REGION_NONE

    init {
        isClickable = true
        isFocusable = true
        contentDescription = "Seletor de cor"
    }

    fun currentColor(): Int = Color.HSVToColor(alpha, floatArrayOf(hue, saturation, value))

    /** Define a cor exibida sem disparar [onColorChanged] (evita laços com o campo hex). */
    fun setColor(color: Int) {
        val hsv = FloatArray(3)
        Color.colorToHSV(color, hsv)
        hue = hsv[0]
        saturation = hsv[1]
        value = hsv[2]
        alpha = Color.alpha(color)
        updateShaders()
        invalidate()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        val available = (width - paddingLeft - paddingRight - innerPadding * 2f)
            .coerceAtLeast(1f)
        val desired = (
            innerPadding * 2f + available + gap * 2f + barHeight * 2f +
                paddingTop + paddingBottom
            ).toInt()
        setMeasuredDimension(
            resolveSize(width, widthMeasureSpec),
            resolveSize(desired, heightMeasureSpec)
        )
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        layoutRegions()
        updateShaders()
    }

    private fun layoutRegions() {
        val left = paddingLeft + innerPadding
        val top = paddingTop + innerPadding
        val right = width - paddingRight - innerPadding
        if (right <= left) return
        val square = right - left
        svRect.set(left, top, right, top + square)
        hueRect.set(left, svRect.bottom + gap, right, svRect.bottom + gap + barHeight)
        alphaRect.set(left, hueRect.bottom + gap, right, hueRect.bottom + gap + barHeight)
    }

    private fun updateShaders() {
        if (svRect.width() <= 0f) return
        val hueColor = Color.HSVToColor(floatArrayOf(hue, 1f, 1f))
        val saturationShader = LinearGradient(
            svRect.left, 0f, svRect.right, 0f,
            Color.WHITE, hueColor, Shader.TileMode.CLAMP
        )
        val valueShader = LinearGradient(
            0f, svRect.top, 0f, svRect.bottom,
            Color.TRANSPARENT, Color.BLACK, Shader.TileMode.CLAMP
        )
        svPaint.shader = android.graphics.ComposeShader(
            saturationShader,
            valueShader,
            PorterDuff.Mode.MULTIPLY
        )
        huePaint.shader = LinearGradient(
            hueRect.left, 0f, hueRect.right, 0f,
            intArrayOf(
                Color.RED, Color.YELLOW, Color.GREEN, Color.CYAN,
                Color.BLUE, Color.MAGENTA, Color.RED
            ),
            null,
            Shader.TileMode.CLAMP
        )
        val opaque = Color.HSVToColor(255, floatArrayOf(hue, saturation, value))
        val transparent = Color.HSVToColor(0, floatArrayOf(hue, saturation, value))
        alphaPaint.shader = LinearGradient(
            alphaRect.left, 0f, alphaRect.right, 0f,
            transparent, opaque, Shader.TileMode.CLAMP
        )
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (svRect.width() <= 0f) return

        drawRoundedRect(canvas, svRect) { canvas.drawRect(svRect, svPaint) }
        drawRoundedRect(canvas, hueRect) { canvas.drawRect(hueRect, huePaint) }
        drawChecker(canvas, alphaRect)
        drawRoundedRect(canvas, alphaRect) { canvas.drawRect(alphaRect, alphaPaint) }

        canvas.drawRoundRect(svRect, corner, corner, borderPaint)
        canvas.drawRoundRect(hueRect, corner, corner, borderPaint)
        canvas.drawRoundRect(alphaRect, corner, corner, borderPaint)

        val satX = svRect.left + saturation * svRect.width()
        val satY = svRect.top + (1f - value) * svRect.height()
        drawSelector(canvas, satX, satY)
        drawSelector(canvas, hueX(hue), hueRect.centerY())
        drawSelector(canvas, alphaX(alpha), alphaRect.centerY())
    }

    private inline fun drawRoundedRect(canvas: Canvas, rect: RectF, draw: () -> Unit) {
        clipPath.reset()
        clipPath.addRoundRect(rect, corner, corner, Path.Direction.CW)
        canvas.save()
        canvas.clipPath(clipPath)
        draw()
        canvas.restore()
    }

    private fun drawChecker(canvas: Canvas, rect: RectF) {
        canvas.save()
        clipPath.reset()
        clipPath.addRoundRect(rect, corner, corner, Path.Direction.CW)
        canvas.clipPath(clipPath)
        val cell = 6f * density
        var y = rect.top
        var row = 0
        while (y < rect.bottom) {
            var x = rect.left
            var column = 0
            while (x < rect.right) {
                checkerPaint.color = if ((row + column) % 2 == 0) 0xFFDDDDDD.toInt() else 0xFF888888.toInt()
                canvas.drawRect(x, y, x + cell, y + cell, checkerPaint)
                x += cell
                column++
            }
            y += cell
            row++
        }
        canvas.restore()
    }

    private fun drawSelector(canvas: Canvas, x: Float, y: Float) {
        canvas.drawCircle(x, y, selectorRadius, selectorShadowPaint)
        canvas.drawCircle(x, y, selectorRadius, selectorPaint)
    }

    private fun hueX(hueValue: Float): Float =
        hueRect.left + (hueValue / 360f).coerceIn(0f, 1f) * hueRect.width()

    private fun alphaX(alphaValue: Int): Float =
        alphaRect.left + (alphaValue / 255f) * alphaRect.width()

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                activeRegion = regionAt(event.x, event.y)
                if (activeRegion == REGION_NONE) return false
                parent?.requestDisallowInterceptTouchEvent(true)
                applyTouch(event.x, event.y)
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (activeRegion != REGION_NONE) {
                    applyTouch(event.x, event.y)
                    return true
                }
            }
            MotionEvent.ACTION_UP -> {
                if (activeRegion != REGION_NONE) {
                    applyTouch(event.x, event.y)
                    activeRegion = REGION_NONE
                    parent?.requestDisallowInterceptTouchEvent(false)
                    performClick()
                    return true
                }
            }
            MotionEvent.ACTION_CANCEL -> {
                activeRegion = REGION_NONE
                parent?.requestDisallowInterceptTouchEvent(false)
            }
        }
        return activeRegion != REGION_NONE
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }

    private fun regionAt(x: Float, y: Float): Int {
        val slop = 10f * density
        if (svRect.contains(x, y)) return REGION_SV
        if (x in hueRect.left..hueRect.right &&
            y >= hueRect.top - slop && y <= hueRect.bottom + slop
        ) {
            return REGION_HUE
        }
        if (x in alphaRect.left..alphaRect.right &&
            y >= alphaRect.top - slop && y <= alphaRect.bottom + slop
        ) {
            return REGION_ALPHA
        }
        return REGION_NONE
    }

    private fun applyTouch(x: Float, y: Float) {
        when (activeRegion) {
            REGION_SV -> {
                saturation = ((x - svRect.left) / svRect.width()).coerceIn(0f, 1f)
                value = (1f - (y - svRect.top) / svRect.height()).coerceIn(0f, 1f)
            }
            REGION_HUE -> {
                hue = ((x - hueRect.left) / hueRect.width()).coerceIn(0f, 1f) * 360f
            }
            REGION_ALPHA -> {
                alpha = (((x - alphaRect.left) / alphaRect.width()).coerceIn(0f, 1f) * 255f)
                    .toInt()
            }
            else -> return
        }
        updateShaders()
        invalidate()
        onColorChanged?.invoke(currentColor())
    }

    private companion object {
        const val REGION_NONE = 0
        const val REGION_SV = 1
        const val REGION_HUE = 2
        const val REGION_ALPHA = 3
    }
}
