package com.fiik.EditFlows.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import android.util.AttributeSet
import android.util.TypedValue
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import com.fiik.EditFlows.R
import com.fiik.EditFlows.model.TextLayer
import com.fiik.EditFlows.render.RasterLimitException
import com.fiik.EditFlows.render.TextRenderer
import kotlin.math.atan2
import kotlin.math.min

class EditorView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {
    var onLayerSelected: ((Long) -> Unit)? = null
    var onBlankTouched: (() -> Unit)? = null
    var onLayerEdited: ((Long, (TextLayer) -> TextLayer) -> Unit)? = null
    var onRenderError: (() -> Unit)? = null
    var onPixelSampled: ((Int) -> Unit)? = null

    /** Quando true, tocar no palco amostra o pixel do fundo e chama [onPixelSampled]. */
    var eyedropperActive = false

    /** Quando true, arrastar no palco pinta a máscara de seleção (não move camada). */
    var maskBrushActive = false

    /** Raio do pincel em coordenadas da IMAGEM. */
    var maskBrushRadiusPx = 40f

    /** true = remover da seleção; false = adicionar. */
    var maskErase = false

    /** Chamado ao iniciar um traço do pincel (para o desfazer). */
    var onMaskEditStarted: (() -> Unit)? = null

    /** Chamado no fim do traço do pincel (marcar dirty + persistir). */
    var onMaskEdited: (() -> Unit)? = null

    private val renderer = TextRenderer(context)
    private val previewMatrix = Matrix()
    private val inversePreviewMatrix = Matrix()
    private val imageBounds = RectF()
    private val bitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF3A3A42.toInt()
        style = Paint.Style.STROKE
        strokeWidth = 1f
    }
    private val selectionPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF9F91FF.toInt()
        style = Paint.Style.STROKE
    }
    private val placeholderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFAAAAB2.toInt()
        textAlign = Paint.Align.CENTER
        textSize = TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_SP,
            16f,
            resources.displayMetrics
        )
    }
    private val brushAddPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val brushErasePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        xfermode = PorterDuffXfermode(PorterDuff.Mode.CLEAR)
    }
    private val overlayFillPaint = Paint().apply { color = 0x664CAF50.toInt() }
    private val overlayDstInPaint = Paint().apply {
        xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN)
    }
    private val foregroundPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

    private var background: Bitmap? = null
    private var layers: List<TextLayer> = emptyList()
    private var selectedId: Long? = null
    private var playheadMs = 0L
    private var previewScale = 1f
    private var activeLayerId: Long? = null
    private var dragging = false
    private var lastX = 0f
    private var lastY = 0f
    private var previousAngle: Float? = null
    private var renderErrorShown = false

    // Máscara de seleção + foreground "texto atrás do objeto".
    private var mask: Bitmap? = null
    private var maskEffectEnabled = false
    private var foregroundBitmap: Bitmap? = null
    private var foregroundStale = true
    private var foregroundEffect = false
    private var paintingMask = false
    private var lastImageX = 0f
    private var lastImageY = 0f

    private val scaleDetector = ScaleGestureDetector(
        context,
        object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScale(detector: ScaleGestureDetector): Boolean {
                val id = activeLayerId ?: return false
                onLayerEdited?.invoke(id) { it.copy(scale = it.scale * detector.scaleFactor) }
                return true
            }
        }
    )

    init {
        isClickable = true
        isFocusable = true
        contentDescription = context.getString(R.string.editor_content_description)
    }

    fun setContent(background: Bitmap?, layers: List<TextLayer>, selectedId: Long?) {
        val backgroundChanged = this.background !== background
        this.background = background
        this.layers = layers
        this.selectedId = selectedId
        if (activeLayerId !in layers.map { it.id }) activeLayerId = null
        if (backgroundChanged) foregroundStale = true
        invalidate()
    }

    /**
     * Recebe a máscara de seleção (pintada no lugar) e o flag do efeito
     * "texto atrás do objeto". Marca o foreground como sujo quando muda.
     */
    fun setMask(mask: Bitmap?, effectEnabled: Boolean) {
        val maskChanged = this.mask !== mask
        this.mask = mask
        this.maskEffectEnabled = effectEnabled
        if (maskChanged || effectEnabled != foregroundEffect) {
            foregroundStale = true
            foregroundEffect = effectEnabled
        }
        invalidate()
    }

    fun setPlayhead(timeMs: Long) {
        if (playheadMs != timeMs) {
            playheadMs = timeMs
            invalidate()
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        canvas.drawColor(0xFF0C0C0E.toInt())
        val bitmap = background
        if (bitmap == null || bitmap.isRecycled) {
            canvas.drawText(context.getString(R.string.empty_editor), width / 2f, height / 2f, placeholderPaint)
            return
        }

        updatePreviewMatrix(bitmap)
        canvas.save()
        canvas.concat(previewMatrix)
        canvas.clipRect(0f, 0f, bitmap.width.toFloat(), bitmap.height.toFloat())
        canvas.drawBitmap(bitmap, 0f, 0f, bitmapPaint)
        try {
            val frameLayers = renderer.layersAt(layers, playheadMs)
            renderer.drawVisible(canvas, frameLayers)
            if (maskBrushActive) {
                drawMaskOverlay(canvas)
            } else if (maskEffectEnabled) {
                ensureForeground()?.let { canvas.drawBitmap(it, 0f, 0f, foregroundPaint) }
            }
            drawSelection(canvas, frameLayers)
            renderErrorShown = false
        } catch (_: RasterLimitException) {
            notifyRenderError()
        } catch (_: OutOfMemoryError) {
            notifyRenderError()
        }
        canvas.restore()
        canvas.drawRect(imageBounds, borderPaint)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (maskBrushActive) {
            handleBrushTouch(event)
            return true
        }
        scaleDetector.onTouchEvent(event)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                if (eyedropperActive) {
                    sampleAt(event.x, event.y)?.let { onPixelSampled?.invoke(it) }
                    eyedropperActive = false
                }
                val id = hitAt(event.x, event.y)
                activeLayerId = id
                dragging = id != null
                lastX = event.x
                lastY = event.y
                previousAngle = null
                if (id != null) onLayerSelected?.invoke(id) else onBlankTouched?.invoke()
                parent?.requestDisallowInterceptTouchEvent(id != null)
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                if (event.pointerCount >= 2) {
                    dragging = false
                    previousAngle = pointerAngle(event)
                }
            }
            MotionEvent.ACTION_MOVE -> {
                val id = activeLayerId
                if (id != null && event.pointerCount >= 2) {
                    val currentAngle = pointerAngle(event)
                    previousAngle?.let { previous ->
                        val delta = GestureMath.angleDelta(previous, currentAngle)
                        if (delta != 0f) {
                            onLayerEdited?.invoke(id) { it.copy(rotationZ = it.rotationZ + delta) }
                        }
                    }
                    previousAngle = currentAngle
                } else if (id != null && dragging && !scaleDetector.isInProgress) {
                    val delta = floatArrayOf(event.x - lastX, event.y - lastY)
                    inversePreviewMatrix.mapVectors(delta)
                    onLayerEdited?.invoke(id) {
                        it.copy(xPx = it.xPx + delta[0], yPx = it.yPx + delta[1])
                    }
                    lastX = event.x
                    lastY = event.y
                }
            }
            MotionEvent.ACTION_POINTER_UP -> {
                if (event.pointerCount == 2 && activeLayerId != null) {
                    val remainingIndex = if (event.actionIndex == 0) 1 else 0
                    lastX = event.getX(remainingIndex)
                    lastY = event.getY(remainingIndex)
                    dragging = true
                } else {
                    dragging = false
                }
                previousAngle = null
            }
            MotionEvent.ACTION_UP -> {
                performClick()
                resetGesture()
            }
            MotionEvent.ACTION_CANCEL -> resetGesture()
        }
        return true
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }

    override fun onDetachedFromWindow() {
        renderer.close()
        foregroundBitmap?.takeIf { !it.isRecycled }?.recycle()
        foregroundBitmap = null
        super.onDetachedFromWindow()
    }

    private fun drawSelection(canvas: Canvas, frameLayers: List<TextLayer>) {
        val layer = frameLayers.firstOrNull { it.id == selectedId && it.visible } ?: return
        val geometry = renderer.geometry(layer)
        selectionPaint.strokeWidth = 2f / previewScale.coerceAtLeast(0.001f)
        canvas.save()
        canvas.concat(geometry.matrix)
        canvas.drawRect(geometry.localBounds, selectionPaint)
        canvas.restore()
    }

    /**
     * Amostra o pixel do fundo (bitmap interno) na posição da tela.
     * Pixels transparentes ganham alpha 255.
     */
    fun sampleAt(x: Float, y: Float): Int? {
        val bitmap = background ?: return null
        if (bitmap.isRecycled) return null
        updatePreviewMatrix(bitmap)
        val point = floatArrayOf(x, y)
        inversePreviewMatrix.mapPoints(point)
        if (point[0] !in 0f..bitmap.width.toFloat() || point[1] !in 0f..bitmap.height.toFloat()) {
            return null
        }
        val px = bitmap.getPixel(point[0].toInt(), point[1].toInt())
        return if (Color.alpha(px) == 0) {
            Color.argb(255, Color.red(px), Color.green(px), Color.blue(px))
        } else {
            px
        }
    }

    private fun handleBrushTouch(event: MotionEvent) {
        val bitmap = background ?: return
        updatePreviewMatrix(bitmap)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                paintingMask = true
                onMaskEditStarted?.invoke()
                val p = floatArrayOf(event.x, event.y)
                inversePreviewMatrix.mapPoints(p)
                lastImageX = p[0]
                lastImageY = p[1]
                paintMaskStroke(p[0], p[1], p[0], p[1])
                invalidate()
            }
            MotionEvent.ACTION_MOVE -> {
                if (!paintingMask) return
                val p = floatArrayOf(event.x, event.y)
                inversePreviewMatrix.mapPoints(p)
                paintMaskStroke(lastImageX, lastImageY, p[0], p[1])
                lastImageX = p[0]
                lastImageY = p[1]
                invalidate()
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (paintingMask) {
                    paintingMask = false
                    foregroundStale = true
                    onMaskEdited?.invoke()
                }
                parent?.requestDisallowInterceptTouchEvent(false)
                invalidate()
            }
        }
    }

    private fun paintMaskStroke(x0: Float, y0: Float, x1: Float, y1: Float) {
        val m = mask ?: return
        if (m.isRecycled) return
        val paint = if (maskErase) brushErasePaint else brushAddPaint
        paint.strokeWidth = (maskBrushRadiusPx * 2f).coerceAtLeast(1f)
        Canvas(m).drawLine(x0, y0, x1, y1, paint)
    }

    /** Tint verde translúcido sobre a região pintada (feedback de seleção). */
    private fun drawMaskOverlay(canvas: Canvas) {
        val m = mask ?: return
        if (m.isRecycled) return
        val save = canvas.saveLayer(0f, 0f, m.width.toFloat(), m.height.toFloat(), null)
        canvas.drawColor(overlayFillPaint.color)
        canvas.drawBitmap(m, 0f, 0f, overlayDstInPaint)
        canvas.restoreToCount(save)
    }

    /** Imagem recortada pela máscara (DST_IN), cachesada até a máscara mudar. */
    private fun ensureForeground(): Bitmap? {
        val bg = background ?: return null
        val m = mask ?: return null
        if (bg.isRecycled || m.isRecycled) return null
        val current = foregroundBitmap
        if (!foregroundStale && current != null && !current.isRecycled) return current
        if (m.width != bg.width || m.height != bg.height) return null
        current?.takeIf { !it.isRecycled }?.recycle()
        val fg = Bitmap.createBitmap(bg.width, bg.height, Bitmap.Config.ARGB_8888)
        val c = Canvas(fg)
        c.drawBitmap(bg, 0f, 0f, null)
        c.drawBitmap(m, 0f, 0f, overlayDstInPaint)
        foregroundBitmap = fg
        foregroundStale = false
        return fg
    }

    private fun hitAt(x: Float, y: Float): Long? {
        val bitmap = background ?: return null
        updatePreviewMatrix(bitmap)
        val point = floatArrayOf(x, y)
        inversePreviewMatrix.mapPoints(point)
        return renderer.hitTest(
            renderer.layersAt(layers, playheadMs),
            point[0],
            point[1]
        )
    }

    private fun updatePreviewMatrix(bitmap: Bitmap) {
        if (width == 0 || height == 0) return
        previewScale = min(width / bitmap.width.toFloat(), height / bitmap.height.toFloat())
        val left = (width - bitmap.width * previewScale) / 2f
        val top = (height - bitmap.height * previewScale) / 2f
        previewMatrix.reset()
        previewMatrix.setScale(previewScale, previewScale)
        previewMatrix.postTranslate(left, top)
        previewMatrix.invert(inversePreviewMatrix)
        imageBounds.set(left, top, left + bitmap.width * previewScale, top + bitmap.height * previewScale)
    }

    private fun pointerAngle(event: MotionEvent): Float {
        return Math.toDegrees(
            atan2(
                (event.getY(0) - event.getY(1)).toDouble(),
                (event.getX(0) - event.getX(1)).toDouble()
            )
        ).toFloat()
    }

    private fun notifyRenderError() {
        if (!renderErrorShown) {
            renderErrorShown = true
            onRenderError?.invoke()
        }
    }

    private fun resetGesture() {
        activeLayerId = null
        dragging = false
        previousAngle = null
        parent?.requestDisallowInterceptTouchEvent(false)
    }
}
