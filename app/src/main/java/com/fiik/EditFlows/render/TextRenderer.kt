package com.fiik.EditFlows.render

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Camera
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import com.fiik.EditFlows.effects.EffectResolver
import com.fiik.EditFlows.model.LayerTextAlign
import com.fiik.EditFlows.model.TextLayer
import com.fiik.EditFlows.text.TypefaceProvider
import kotlin.math.ceil
import kotlin.math.roundToInt

data class LayerGeometry(val matrix: Matrix, val localBounds: RectF)

class RasterLimitException(message: String) : IllegalArgumentException(message)

class TextRenderer(context: Context) {
    private data class RasterKey(
        val text: String,
        val fontFamily: String,
        val textSizePx: Float,
        val color: Int,
        val alignment: LayerTextAlign,
        val bold: Boolean,
        val italic: Boolean,
        val outlineWidthPx: Float,
        val outlineColor: Int,
        val shadow: Boolean,
        val letterSpacingEm: Float
    )

    private data class RasterEntry(val key: RasterKey, val bitmap: Bitmap)

    private val typefaces = TypefaceProvider(context)
    private val cache = mutableMapOf<Long, RasterEntry>()
    private val camera = Camera()
    private val bitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

    fun layersAt(layers: List<TextLayer>, timeMs: Long): List<TextLayer> {
        return layers
            .filter { it.isActiveAt(timeMs) }
            .map { base ->
                val animated = base.resolveAt(timeMs)
                val frame = EffectResolver.resolve(
                    animated,
                    timeMs,
                    animated.perspectivePx.coerceAtLeast(1f)
                )
                animated.copy(
                    text = frame.text,
                    opacity = (animated.opacity * frame.opacityMultiplier).coerceIn(0f, 1f),
                    xPx = animated.xPx + frame.xOffsetPx,
                    yPx = animated.yPx + frame.yOffsetPx,
                    scale = (animated.scale * frame.scaleMultiplier).coerceIn(0.1f, 10f)
                )
            }
    }

    fun drawAtTime(canvas: Canvas, layers: List<TextLayer>, timeMs: Long) {
        drawVisible(canvas, layersAt(layers, timeMs))
    }

    fun drawVisible(canvas: Canvas, layers: List<TextLayer>) {
        pruneCache(layers.map { it.id }.toSet())
        layers.filter { it.visible }.forEach { layer ->
            val raster = rasterFor(layer)
            val geometry = geometry(layer, raster.bitmap)
            bitmapPaint.alpha = (layer.opacity * 255f).roundToInt().coerceIn(0, 255)
            canvas.save()
            canvas.concat(geometry.matrix)
            canvas.drawBitmap(raster.bitmap, 0f, 0f, bitmapPaint)
            canvas.restore()
        }
    }

    fun geometry(layer: TextLayer): LayerGeometry = geometry(layer, rasterFor(layer).bitmap)

    fun hitTest(layers: List<TextLayer>, x: Float, y: Float): Long? {
        layers.asReversed().forEach { layer ->
            if (!layer.visible) return@forEach
            val geometry = geometry(layer)
            val inverse = Matrix()
            if (!geometry.matrix.invert(inverse)) return@forEach
            val point = floatArrayOf(x, y)
            inverse.mapPoints(point)
            if (geometry.localBounds.contains(point[0], point[1])) return layer.id
        }
        return null
    }

    fun close() {
        cache.values.forEach { if (!it.bitmap.isRecycled) it.bitmap.recycle() }
        cache.clear()
    }

    private fun geometry(layer: TextLayer, bitmap: Bitmap): LayerGeometry {
        val matrix = Matrix()
        camera.save()
        camera.setLocation(0f, 0f, -layer.perspectivePx / 72f)
        camera.translate(0f, 0f, layer.depthPx)
        camera.rotateX(layer.rotationX)
        camera.rotateY(layer.rotationY)
        camera.rotateZ(layer.rotationZ)
        camera.getMatrix(matrix)
        camera.restore()
        matrix.preScale(layer.scale, layer.scale)
        matrix.preTranslate(-bitmap.width / 2f, -bitmap.height / 2f)
        matrix.postTranslate(layer.xPx, layer.yPx)
        return LayerGeometry(matrix, RectF(0f, 0f, bitmap.width.toFloat(), bitmap.height.toFloat()))
    }

    private fun rasterFor(layer: TextLayer): RasterEntry {
        val key = RasterKey(
            text = layer.text,
            fontFamily = layer.fontFamily,
            textSizePx = layer.textSizePx,
            color = layer.color,
            alignment = layer.alignment,
            bold = layer.bold,
            italic = layer.italic,
            outlineWidthPx = layer.outlineWidthPx,
            outlineColor = layer.outlineColor,
            shadow = layer.shadow,
            letterSpacingEm = layer.letterSpacingEm
        )
        cache[layer.id]?.let { if (it.key == key && !it.bitmap.isRecycled) return it }

        val bitmap = createTextBitmap(layer)
        val previous = cache.put(layer.id, RasterEntry(key, bitmap))
        if (previous != null && previous.bitmap !== bitmap && !previous.bitmap.isRecycled) {
            previous.bitmap.recycle()
        }
        return RasterEntry(key, bitmap)
    }

    private fun createTextBitmap(layer: TextLayer): Bitmap {
        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = layer.textSizePx
            color = layer.color
            letterSpacing = layer.letterSpacingEm
            typeface = typefaceFor(layer)
        }
        val text = layer.text.ifEmpty { " " }
        val contentWidth = text.split('\n').maxOf { line ->
            paint.measureText(line.ifEmpty { " " })
        }.coerceAtLeast(paint.textSize)
        val layoutWidth = ceil(contentWidth).toInt().coerceAtLeast(1).plus(1)
        val fillLayout = createLayout(text, paint, layoutWidth, layer.alignment)
        val shadowRadius = if (layer.shadow) layer.textSizePx * 0.08f else 0f
        val shadowOffset = if (layer.shadow) layer.textSizePx * 0.04f else 0f
        val padding = ceil(
            layer.outlineWidthPx + shadowRadius + shadowOffset + 4f
        ).toInt().coerceAtLeast(4)
        val width = (layoutWidth + padding * 2).coerceAtLeast(1)
        val height = (fillLayout.height + padding * 2).coerceAtLeast(1)
        val byteCount = width.toLong() * height.toLong() * 4L
        if (width > MAX_RASTER_SIDE || height > MAX_RASTER_SIDE || byteCount > MAX_RASTER_BYTES) {
            throw RasterLimitException("O texto excede o limite seguro de renderização")
        }
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)

        if (layer.outlineWidthPx > 0f) {
            val strokePaint = TextPaint(paint).apply {
                style = Paint.Style.STROKE
                strokeWidth = layer.outlineWidthPx
                strokeJoin = Paint.Join.ROUND
                strokeCap = Paint.Cap.ROUND
                color = layer.outlineColor
            }
            createLayout(text, strokePaint, layoutWidth, layer.alignment).apply {
                canvas.save()
                canvas.translate(padding.toFloat(), padding.toFloat())
                draw(canvas)
                canvas.restore()
            }
        }

        if (layer.shadow) {
            paint.setShadowLayer(shadowRadius, shadowOffset, shadowOffset, 0xC0000000.toInt())
        }
        canvas.save()
        canvas.translate(padding.toFloat(), padding.toFloat())
        fillLayout.draw(canvas)
        canvas.restore()
        return bitmap
    }

    private fun createLayout(
        text: String,
        paint: TextPaint,
        width: Int,
        alignment: LayerTextAlign
    ): StaticLayout {
        val androidAlignment = when (alignment) {
            LayerTextAlign.LEFT -> Layout.Alignment.ALIGN_NORMAL
            LayerTextAlign.CENTER -> Layout.Alignment.ALIGN_CENTER
            LayerTextAlign.RIGHT -> Layout.Alignment.ALIGN_OPPOSITE
        }
        return StaticLayout.Builder.obtain(text, 0, text.length, paint, width)
            .setAlignment(androidAlignment)
            .setIncludePad(false)
            .build()
    }

    private fun typefaceFor(layer: TextLayer): Typeface {
        return typefaces.typeface(layer.fontFamily, layer.bold, layer.italic)
    }

    private fun pruneCache(activeIds: Set<Long>) {
        val staleIds = cache.keys.filter { it !in activeIds }
        staleIds.forEach { id ->
            cache.remove(id)?.bitmap?.let { if (!it.isRecycled) it.recycle() }
        }
    }

    private companion object {
        const val MAX_RASTER_SIDE = 8192
        const val MAX_RASTER_BYTES = 64L * 1024L * 1024L
    }
}
