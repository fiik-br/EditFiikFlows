package com.fiik.EditFlows.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.os.Parcel
import android.os.Parcelable
import android.text.TextPaint
import android.text.TextUtils
import android.util.AttributeSet
import android.util.TypedValue
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import androidx.core.content.ContextCompat
import com.fiik.EditFlows.R
import com.fiik.EditFlows.audio.AudioTrack
import com.fiik.EditFlows.model.TextLayer
import com.fiik.EditFlows.timeline.SnapEngine
import com.fiik.EditFlows.timeline.TimeFormat
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/**
 * Timeline no estilo CapCut: régua de tempo, uma faixa por camada,
 * clipes arrastáveis/aparáveis, playhead e diamantes de keyframe.
 *
 * A view é colocada dentro de um HorizontalScrollView; o conteúdo cresce
 * conforme a duração do projeto. Toques em clipes e na régua controlam o
 * editor; toques em áreas vazias podem rolar a timeline.
 */
class TimelineView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    private val density = resources.displayMetrics.density
    private var expanded = false
    private val heightScale: Float get() = if (expanded) 1.35f else 1f

    var onSeek: ((Long) -> Unit)? = null
    var onLayerSelected: ((Long) -> Unit)? = null
    var onClipChanged: ((Long, Long, Long) -> Unit)? = null
    var onLayerActions: ((Long) -> Unit)? = null
    var onKeyframeRemove: ((Long, Long) -> Unit)? = null
    var onAudioChanged: ((AudioTrack) -> Unit)? = null
    var onAudioRangeSelected: ((Long, Long) -> Unit)? = null

    private var audio: AudioTrack? = null
    private var audioPeaks: List<Float> = emptyList()
    private var selectingAudio = false
    private var audioSelectionAnchorMs = 0L
    private var audioSelectionStartMs = 0L
    private var audioSelectionEndMs = 0L

    fun setAudio(newAudio: AudioTrack?, peaks: List<Float>) {
        val changed = newAudio?.uri != audio?.uri ||
            newAudio?.segments != audio?.segments ||
            peaks.size != audioPeaks.size
        audio = newAudio
        audioPeaks = peaks
        if (changed) requestLayout()
        invalidate()
    }

    fun beginAudioSelection() {
        if (audio == null) return
        selectingAudio = true
        audioSelectionStartMs = 0L
        audioSelectionEndMs = 0L
        invalidate()
    }

    fun clearAudioSelection() {
        selectingAudio = false
        audioSelectionStartMs = 0L
        audioSelectionEndMs = 0L
        invalidate()
    }

    fun zoomIn() {
        pxPerSecond = (pxPerSecond * 1.5f).coerceAtMost(maxPxPerSecond)
        requestLayout()
        invalidate()
    }

    fun zoomOut() {
        pxPerSecond = (pxPerSecond / 1.5f).coerceAtLeast(minPxPerSecond)
        requestLayout()
        invalidate()
    }

    fun fitToScreen(viewportWidthPx: Int) {
        if (viewportWidthPx <= 0) return
        pxPerSecond = (
            (viewportWidthPx - startPadding - endPadding) * 1000f / durationMs.coerceAtLeast(1L)
            )
            .coerceIn(minPxPerSecond, maxPxPerSecond)
        requestLayout()
        invalidate()
    }

    fun setVisibleWindow(startX: Float, endX: Float) {
        visibleStartX = startX - 64f * density
        visibleEndX = endX + 64f * density
        invalidate()
    }

    private val rulerHeight = 28f * density * heightScale
    private val rowHeight = 46f * density * heightScale
    private val clipInset = 22f * density
    private val startPadding = 12f * density
    private val endPadding = 16f * density
    private val tailPadding = 12f * density
    private val minPxPerSecond = 6f * density
    private val maxPxPerSecond = 240f * density
    private var pxPerSecond = 60f * density
    private var visibleStartX = 0f
    private var visibleEndX = Float.MAX_VALUE
    private val edgeZone = 22f * density
    private val diamondSize = 5f * density
    private val diamondTouch = 18f * density
    private val playheadTouchRadius = 24f * density
    private val audioRowHeight = 18f * density

    private val accentColor = ContextCompat.getColor(context, R.color.primary)
    private val surfaceColor = ContextCompat.getColor(context, R.color.surface)
    private val textPrimary = ContextCompat.getColor(context, R.color.text_primary)
    private val textSecondary = ContextCompat.getColor(context, R.color.text_secondary)
    private val playheadColor = 0xFFFF4D6D.toInt()
    private val keyframeColor = 0xFFFFD166.toInt()

    private val clipColors = intArrayOf(
        0xFF3A3466.toInt(),
        0xFF2E4A55.toInt(),
        0xFF553243.toInt(),
        0xFF4B4A2E.toInt(),
        0xFF334455.toInt()
    )

    private val rulerPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val tickPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0x55FFFFFF
        strokeWidth = 1f * density
    }
    private val rulerTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = textSecondary
        textSize = 10f * density
    }
    private val rowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val separatorPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0x14FFFFFF
        strokeWidth = 1f
    }
    private val clipPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val clipBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1f * density
        color = 0x22FFFFFF
    }
    private val selectedBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2f * density
        color = accentColor
    }
    private val namePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = textPrimary
        textSize = 12f * density
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }
    private val timePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xB3FFFFFF.toInt()
        textSize = 9f * density
    }
    private val playheadPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = playheadColor
        strokeWidth = 2f * density
    }
    private val playheadHandlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = playheadColor
    }
    private val keyframePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = keyframeColor
        style = Paint.Style.FILL
    }
    private val hintPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = textSecondary
        textAlign = Paint.Align.CENTER
        textSize = 12f * density
    }

    private var layers: List<TextLayer> = emptyList()
    private var selectedId: Long? = null
    private var playheadMs = 0L
    private var durationMs = 5000L

    private enum class Mode {
        NONE, SEEK, PLAYHEAD, MOVE_CLIP, TRIM_START, TRIM_END, KEYFRAME, TAP_EMPTY,
        AUDIO_MOVE, AUDIO_TRIM_START, AUDIO_TRIM_END, AUDIO_SELECT
    }

    private var mode = Mode.NONE
    private var activeLayerId: Long? = null
    private var downX = 0f
    private var downY = 0f
    private var moved = false
    private var longPressFired = false
    private var dragStartMs = 0L
    private var dragEndMs = 0L
    private var pendingKeyframeTime = 0L
    private var snapGuideMs: Long? = null
    private val snapToleranceMs: Long
        get() = (12f * density / pxPerSecond * 1000f).roundToLong().coerceAtLeast(1L)

    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private val longPressRunnable = Runnable {
        if (moved || mode == Mode.NONE) return@Runnable
        when (mode) {
            Mode.MOVE_CLIP -> {
                longPressFired = true
                performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                activeLayerId?.let { onLayerActions?.invoke(it) }
            }
            Mode.KEYFRAME -> {
                longPressFired = true
                performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                activeLayerId?.let { onKeyframeRemove?.invoke(it, pendingKeyframeTime) }
            }
            else -> Unit
        }
    }

    init {
        isClickable = true
        isFocusable = true
        contentDescription = "Linha do tempo"
        findViewById<android.view.View>(R.id.timelineExpandButton)
            ?.setOnClickListener { setExpanded(!expanded) }
    }

    fun setExpanded(value: Boolean) {
        if (expanded != value) {
            expanded = value
            requestLayout()
            invalidate()
        }
    }

    fun isExpanded(): Boolean = expanded

    fun saveExpandedState(): Parcelable? = onSaveInstanceState()

    fun restoreExpandedState(state: Parcelable?) = onRestoreInstanceState(state)

    override fun onSaveInstanceState(): Parcelable {
        return ExpandedState(super.onSaveInstanceState(), expanded)
    }

    override fun onRestoreInstanceState(state: Parcelable?) {
        if (state !is ExpandedState) {
            super.onRestoreInstanceState(state)
            return
        }
        super.onRestoreInstanceState(state.superState)
        setExpanded(state.expanded)
    }

    class ExpandedState : BaseSavedState {
        val expanded: Boolean

        constructor(superState: Parcelable?, expanded: Boolean) : super(superState) {
            this.expanded = expanded
        }

        private constructor(source: Parcel) : super(source) {
            expanded = source.readInt() != 0
        }

        override fun writeToParcel(out: Parcel, flags: Int) {
            super.writeToParcel(out, flags)
            out.writeInt(if (expanded) 1 else 0)
        }

        companion object {
            @JvmField
            val CREATOR: Parcelable.Creator<ExpandedState> =
                object : Parcelable.Creator<ExpandedState> {
                    override fun createFromParcel(source: Parcel): ExpandedState = ExpandedState(source)
                    override fun newArray(size: Int): Array<ExpandedState?> = arrayOfNulls(size)
                }
        }
    }

    fun setContent(
        newLayers: List<TextLayer>,
        newSelectedId: Long?,
        newPlayheadMs: Long,
        newDurationMs: Long
    ) {
        val layoutChanged = newDurationMs != durationMs || newLayers.size != layers.size
        layers = newLayers
        selectedId = newSelectedId
        playheadMs = newPlayheadMs.coerceIn(0L, newDurationMs.coerceAtLeast(1L))
        durationMs = newDurationMs.coerceAtLeast(1L)
        if (layoutChanged) requestLayout()
        invalidate()
    }

    fun setPlayhead(timeMs: Long) {
        val clamped = timeMs.coerceIn(0L, durationMs)
        if (clamped != playheadMs) {
            playheadMs = clamped
            invalidate()
        }
    }

    fun timeToPixel(timeMs: Long): Float = startPadding + timeMs * pxPerSecond / 1000f

    fun pixelToTime(x: Float): Long =
        ((x - startPadding) * 1000f / pxPerSecond).roundToLong().coerceIn(0L, durationMs)

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val desiredWidth = (
            startPadding + durationMs * pxPerSecond / 1000f + endPadding
            )
            .roundToInt().coerceAtLeast(1)
        val rowCount = layers.size.coerceAtLeast(1)
        val desiredHeight = (
            rulerHeight + audioOffset + rowCount * rowHeight + tailPadding
            )
            .roundToInt().coerceAtLeast(1)
        setMeasuredDimension(
            resolveSize(desiredWidth, widthMeasureSpec),
            resolveSize(desiredHeight, heightMeasureSpec)
        )
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        canvas.drawColor(surfaceColor)
        drawRows(canvas)
        drawAudio(canvas)
        drawAudioSelection(canvas)
        drawClips(canvas)
        drawRuler(canvas)
        drawPlayhead(canvas)
        drawSnapGuide(canvas)
    }

    private fun drawSnapGuide(canvas: Canvas) {
        val time = snapGuideMs ?: return
        val x = timeToPixel(time)
        val guidePaint = Paint(playheadPaint).apply {
            color = 0xFF6EE7FF.toInt()
            strokeWidth = 1f * density
            pathEffect = android.graphics.DashPathEffect(
                floatArrayOf(6f * density, 4f * density),
                0f
            )
        }
        canvas.drawLine(x, rulerHeight, x, height.toFloat(), guidePaint)
    }

    private val audioOffset: Float get() = if (audio == null) 0f else audioRowHeight

    private fun drawRows(canvas: Canvas) {
        val rowCount = layers.size.coerceAtLeast(1)
        for (row in 0 until rowCount) {
            val top = rulerHeight + audioOffset + row * rowHeight
            if (row % 2 == 0) {
                rowPaint.color = 0x08FFFFFF
                canvas.drawRect(0f, top, width.toFloat(), top + rowHeight, rowPaint)
            }
            canvas.drawLine(0f, top, width.toFloat(), top, separatorPaint)
        }
        if (layers.isEmpty()) {
            val centerY = rulerHeight + audioOffset + rowHeight / 2f + 5f * density
            canvas.drawText(
                context.getString(R.string.timeline_empty_hint),
                width / 2f,
                centerY,
                hintPaint
            )
        }
    }

    private fun drawClips(canvas: Canvas) {
        layers.forEachIndexed { index, layer ->
            val row = layers.size - 1 - index
            val top = rulerHeight + audioOffset + row * rowHeight + clipInset
            val bottom = rulerHeight + audioOffset + (row + 1) * rowHeight - clipInset
            val left = timeToPixel(layer.startTimeMs)
            val right = timeToPixel(layer.endTimeMs)
            if (right - left < 2f || right < visibleStartX || left > visibleEndX) {
                return@forEachIndexed
            }

            val selected = layer.id == selectedId
            val fillColor = clipColors[(layer.id % clipColors.size).toInt()]
            clipPaint.color = fillColor
            clipPaint.alpha = if (layer.visible) 255 else 110
            val rect = RectF(left, top, right, bottom)
            val radius = 8f * density
            canvas.drawRoundRect(rect, radius, radius, clipPaint)
            canvas.drawRoundRect(rect, radius, radius, clipBorderPaint)
            if (selected) {
                canvas.drawRoundRect(rect, radius, radius, selectedBorderPaint)
            }

            val label = if (layer.visible) layer.name else "◌ ${layer.name}"
            val available = right - left - 16f * density
            if (available > 12f * density) {
                val ellipsized = TextUtils.ellipsize(
                    label,
                    TextPaint(namePaint),
                    available,
                    TextUtils.TruncateAt.END
                )
                val nameAlpha = if (layer.visible) 255 else 150
                namePaint.alpha = nameAlpha
                canvas.drawText(
                    ellipsized, 0, ellipsized.length,
                    left + 8f * density,
                    top + 18f * density,
                    namePaint
                )
                namePaint.alpha = 255
            }
            if (right - left > 96f * density) {
                val range = "${TimeFormat.clock(layer.startTimeMs)} – ${TimeFormat.clock(layer.endTimeMs)}"
                timePaint.alpha = if (layer.visible) 255 else 120
                canvas.drawText(
                    range,
                    left + 8f * density,
                    top + 32f * density,
                    timePaint
                )
                timePaint.alpha = 255
            }
            drawKeyframes(canvas, layer, bottom)
            drawEffectMarkers(canvas, layer, top)
        }
    }

    private fun drawKeyframes(canvas: Canvas, layer: TextLayer, clipBottom: Float) {
        if (layer.keyframes.isEmpty()) return
        val centerY = clipBottom - 7f * density
        layer.keyframes.forEach { keyframe ->
            if (keyframe.timeMs < layer.startTimeMs || keyframe.timeMs > layer.endTimeMs) {
                return@forEach
            }
            val x = timeToPixel(keyframe.timeMs)
            val path = Path()
            path.moveTo(x, centerY - diamondSize)
            path.lineTo(x + diamondSize, centerY)
            path.lineTo(x, centerY + diamondSize)
            path.lineTo(x - diamondSize, centerY)
            path.close()
            canvas.drawPath(path, keyframePaint)
        }
    }

    private fun drawEffectMarkers(canvas: Canvas, layer: TextLayer, clipTop: Float) {
        if (layer.effects.isEmpty()) return
        val markerPaint = Paint(keyframePaint).apply {
            color = 0xFF6EE7FF.toInt()
            strokeWidth = 2f * density
            style = Paint.Style.FILL
        }
        val markerY = clipTop + 5f * density
        val radius = 3f * density
        layer.effects.filter { it.enabled }.forEach { effect ->
            val x = timeToPixel(effect.startMs)
            canvas.drawCircle(x, markerY, radius, markerPaint)
            val endX = timeToPixel(effect.startMs + effect.durationMs)
            canvas.drawLine(x, markerY, endX, markerY, markerPaint)
        }
    }

    private fun drawAudio(canvas: Canvas) {
        val track = audio ?: return
        val top = rulerHeight
        val bottom = top + audioRowHeight
        val backgroundPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF233B33.toInt() }
        canvas.drawRect(0f, top, width.toFloat(), bottom, backgroundPaint)

        val left = timeToPixel(track.startMs)
        val right = timeToPixel(track.startMs + track.durationMs)
        val clipPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF2E7D5B.toInt() }
        canvas.drawRoundRect(
            RectF(left, top + 3f, right, bottom - 3f),
            6f * density,
            6f * density,
            clipPaint
        )

        val innerTop = top + 6f * density
        val innerHeight = audioRowHeight - 12f * density
        if (right < visibleStartX || left > visibleEndX) return
        drawAudioSegments(canvas, track, left, right, innerTop, innerHeight)

        val handlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFE8FFF2.toInt() }
        val handleWidth = 4f * density
        canvas.drawRect(left, top, left + handleWidth, bottom, handlePaint)
        canvas.drawRect(right - handleWidth, top, right, bottom, handlePaint)
    }

    private fun drawAudioSelection(canvas: Canvas) {
        if (audioSelectionEndMs <= audioSelectionStartMs) return
        val left = timeToPixel(audioSelectionStartMs)
        val right = timeToPixel(audioSelectionEndMs)
        val top = rulerHeight
        val bottom = top + audioRowHeight
        val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x556EE7FF }
        val border = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFF6EE7FF.toInt()
            strokeWidth = 2f * density
        }
        canvas.drawRect(left, top, right, bottom, fill)
        canvas.drawLine(left, top, left, bottom, border)
        canvas.drawLine(right, top, right, bottom, border)
    }

    private fun drawAudioSegments(
        canvas: Canvas,
        track: AudioTrack,
        left: Float,
        right: Float,
        innerTop: Float,
        innerHeight: Float
    ) {
        val peakCount = audioPeaks.size
        if (peakCount == 0 || track.durationMs <= 0L) return
        val wavePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFA5F3C8.toInt() }
        val seamPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFE8FFF2.toInt() }
        var elapsedMs = 0L
        track.segments.forEachIndexed { index, segment ->
            val segmentLeft = left + (elapsedMs.toFloat() / track.durationMs) * (right - left)
            elapsedMs += segment.durationMs
            val segmentRight = left + (elapsedMs.toFloat() / track.durationMs) * (right - left)
            val sourceDuration = track.sourceDurationMs.coerceAtLeast(1L)
            val firstBucket = ((segment.sourceStartMs * peakCount) / sourceDuration)
                .toInt().coerceIn(0, peakCount - 1)
            val endBucket = ((segment.sourceEndMs * peakCount) / sourceDuration)
                .toInt().coerceIn(firstBucket + 1, peakCount)
            val bucketCount = (endBucket - firstBucket).coerceAtLeast(1)
            for (bucket in firstBucket until endBucket) {
                val localFraction = (bucket - firstBucket).toFloat() / bucketCount
                val x = segmentLeft + localFraction * (segmentRight - segmentLeft)
                val half = (audioPeaks[bucket] * innerHeight / 2f).coerceAtLeast(0.5f)
                canvas.drawLine(
                    x,
                    innerTop + innerHeight / 2f - half,
                    x,
                    innerTop + innerHeight / 2f + half,
                    wavePaint
                )
            }
            if (index < track.segments.lastIndex) {
                canvas.drawLine(
                    segmentRight,
                    innerTop,
                    segmentRight,
                    innerTop + innerHeight,
                    seamPaint
                )
            }
        }
    }

    private fun drawRuler(canvas: Canvas) {
        rulerPaint.color = surfaceColor
        canvas.drawRect(0f, 0f, width.toFloat(), rulerHeight, rulerPaint)
        canvas.drawLine(0f, rulerHeight, width.toFloat(), rulerHeight, separatorPaint)

        val step = rulerStepMs()
        val showTenths = step < 1000L
        var time = 0L
        while (time <= durationMs) {
            val x = timeToPixel(time)
            val middle = time + step / 2
            if (x in visibleStartX..visibleEndX) {
                canvas.drawLine(
                    x, rulerHeight - 8f * density,
                    x, rulerHeight,
                    tickPaint
                )
                canvas.drawText(
                    TimeFormat.rulerLabel(time, showTenths),
                    x + 3f * density,
                    rulerHeight - 11f * density,
                    rulerTextPaint
                )
            }
            if (middle <= durationMs) {
                val middleX = timeToPixel(middle)
                if (middleX in visibleStartX..visibleEndX) {
                    canvas.drawLine(
                        middleX, rulerHeight - 4f * density,
                        middleX, rulerHeight,
                        tickPaint
                    )
                }
            }
            time += step
        }
    }

    private fun rulerStepMs(): Long {
        val minSpacing = 54f * density
        val candidates = longArrayOf(
            100, 200, 250, 500, 1000, 2000, 5000,
            10_000, 15_000, 30_000, 60_000
        )
        return candidates.firstOrNull { it * pxPerSecond / 1000f >= minSpacing } ?: 60_000L
    }

    private fun drawPlayhead(canvas: Canvas) {
        val x = timeToPixel(playheadMs)
        canvas.drawLine(x, 0f, x, height.toFloat(), playheadPaint)
        val path = Path()
        path.moveTo(x - 6f * density, 0f)
        path.lineTo(x + 6f * density, 0f)
        path.lineTo(x, 9f * density)
        path.close()
        canvas.drawPath(path, playheadHandlePaint)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> return handleDown(event)
            MotionEvent.ACTION_MOVE -> handleMove(event)
            MotionEvent.ACTION_UP -> {
                handleUp(event)
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                cleanupTouch()
                return true
            }
        }
        return true
    }

    private fun handleDown(event: MotionEvent): Boolean {
        parent?.requestDisallowInterceptTouchEvent(false)
        downX = event.x
        downY = event.y
        moved = false
        longPressFired = false
        pendingKeyframeTime = 0L
        activeLayerId = null
        mode = Mode.NONE
        removeCallbacks(longPressRunnable)

        if (event.y <= rulerHeight) {
            val playheadX = timeToPixel(playheadMs)
            mode = if (abs(event.x - playheadX) <= playheadTouchRadius) Mode.PLAYHEAD else Mode.SEEK
            disallowIntercept(true)
            seekTo(event.x)
            invalidate()
            return true
        }

        val track = audio
        if (track != null && event.y in rulerHeight..(rulerHeight + audioRowHeight)) {
            val clipLeft = timeToPixel(track.startMs)
            val clipRight = timeToPixel(track.startMs + track.durationMs)
            if (selectingAudio) {
                mode = Mode.AUDIO_SELECT
                audioSelectionAnchorMs = pixelToTime(event.x).coerceIn(
                    track.startMs,
                    track.startMs + track.durationMs
                )
                audioSelectionStartMs = audioSelectionAnchorMs
                audioSelectionEndMs = audioSelectionAnchorMs
                disallowIntercept(true)
                invalidate()
                return true
            }
            if (event.x in clipLeft - 6f * density..clipRight + 6f * density) {
                val edge = 12f * density
                mode = when {
                    event.x <= clipLeft + edge -> Mode.AUDIO_TRIM_START
                    event.x >= clipRight - edge -> Mode.AUDIO_TRIM_END
                    else -> Mode.AUDIO_MOVE
                }
                disallowIntercept(true)
                invalidate()
                return true
            }
            mode = Mode.SEEK
            disallowIntercept(true)
            seekTo(event.x)
            return true
        }

        val row = ((event.y - rulerHeight - audioOffset) / rowHeight).toInt()
        val layer = layerAtRow(row)
        if (layer == null) {
            mode = Mode.TAP_EMPTY
            return true
        }
        val clipLeft = timeToPixel(layer.startTimeMs)
        val clipRight = timeToPixel(layer.endTimeMs)
        if (event.x < clipLeft - 4f * density || event.x > clipRight + 4f * density) {
            mode = Mode.TAP_EMPTY
            return true
        }

        val keyframe = keyframeAt(layer, event.x, event.y)
        if (keyframe != null) {
            mode = Mode.KEYFRAME
            activeLayerId = layer.id
            pendingKeyframeTime = keyframe
            onLayerSelected?.invoke(layer.id)
            seekToPixel(event.x)
            postDelayed(longPressRunnable, ViewConfiguration.getLongPressTimeout().toLong())
            disallowIntercept(true)
            invalidate()
            return true
        }

        activeLayerId = layer.id
        dragStartMs = layer.startTimeMs
        dragEndMs = layer.endTimeMs
        val widthPx = clipRight - clipLeft
        mode = when {
            event.x <= clipLeft + edgeZone && widthPx > edgeZone * 3f -> Mode.TRIM_START
            event.x >= clipRight - edgeZone && widthPx > edgeZone * 3f -> Mode.TRIM_END
            else -> Mode.MOVE_CLIP
        }
        onLayerSelected?.invoke(layer.id)
        postDelayed(longPressRunnable, ViewConfiguration.getLongPressTimeout().toLong())
        disallowIntercept(true)
        invalidate()
        return true
    }

    private fun handleMove(event: MotionEvent) {
        if (!moved && hypot(event.x - downX, event.y - downY) > touchSlop) {
            moved = true
            removeCallbacks(longPressRunnable)
        }
        when (mode) {
            Mode.SEEK, Mode.PLAYHEAD -> seekTo(event.x)
            Mode.MOVE_CLIP -> {
                if (!moved) return
                val layer = layerById(activeLayerId) ?: return
                val length = dragEndMs - dragStartMs
                val deltaMs = ((event.x - downX) * 1000f / pxPerSecond).roundToLong()
                val newStart = applySnap(dragStartMs + deltaMs)
                    .coerceIn(0L, (durationMs - length).coerceAtLeast(0L))
                onClipChanged?.invoke(layer.id, newStart, newStart + length)
            }
            Mode.TRIM_START -> {
                if (!moved) return
                val layer = layerById(activeLayerId) ?: return
                val newStart = applySnap(pixelToTime(event.x))
                    .coerceIn(0L, dragEndMs - TextLayer.MIN_CLIP_MS)
                onClipChanged?.invoke(layer.id, newStart, dragEndMs)
            }
            Mode.TRIM_END -> {
                if (!moved) return
                val layer = layerById(activeLayerId) ?: return
                val newEnd = applySnap(pixelToTime(event.x))
                    .coerceIn(dragStartMs + TextLayer.MIN_CLIP_MS, durationMs)
                onClipChanged?.invoke(layer.id, dragStartMs, newEnd)
            }
            Mode.AUDIO_MOVE -> {
                if (!moved) return
                val track = audio ?: return
                val delta = ((event.x - downX) * 1000f / pxPerSecond).roundToLong()
                val newStart = applySnap(track.startMs + delta)
                    .coerceIn(0L, (durationMs - track.durationMs).coerceAtLeast(0L))
                onAudioChanged?.invoke(track.moveTo(newStart))
            }
            Mode.AUDIO_TRIM_START -> {
                if (!moved) return
                val track = audio ?: return
                val newStart = applySnap(pixelToTime(event.x)).coerceIn(
                    track.startMs,
                    track.startMs + track.durationMs - AudioTrack.MIN_CLIP_MS
                )
                onAudioChanged?.invoke(track.trimStartTo(newStart))
            }
            Mode.AUDIO_TRIM_END -> {
                if (!moved) return
                val track = audio ?: return
                val newEnd = applySnap(pixelToTime(event.x)).coerceIn(
                    track.startMs + AudioTrack.MIN_CLIP_MS,
                    track.startMs + track.durationMs
                )
                onAudioChanged?.invoke(track.trimEndTo(newEnd))
            }
            Mode.AUDIO_SELECT -> {
                if (!moved) return
                val track = audio ?: return
                val current = applySnap(pixelToTime(event.x)).coerceIn(
                    track.startMs,
                    track.startMs + track.durationMs
                )
                audioSelectionStartMs = minOf(audioSelectionAnchorMs, current)
                audioSelectionEndMs = maxOf(audioSelectionAnchorMs, current)
                invalidate()
            }
            Mode.KEYFRAME, Mode.TAP_EMPTY, Mode.NONE -> Unit
        }
    }

    private fun handleUp(event: MotionEvent) {
        removeCallbacks(longPressRunnable)
        if (!longPressFired) {
            when (mode) {
                Mode.TAP_EMPTY -> if (!moved) seekTo(event.x)
                Mode.SEEK, Mode.PLAYHEAD -> seekTo(event.x)
                Mode.AUDIO_SELECT -> {
                    val start = minOf(audioSelectionStartMs, audioSelectionEndMs)
                    val end = maxOf(audioSelectionStartMs, audioSelectionEndMs)
                    if (end - start >= AudioTrack.MIN_CLIP_MS) {
                        onAudioRangeSelected?.invoke(start, end)
                    }
                    selectingAudio = false
                }
                else -> Unit
            }
        }
        cleanupTouch()
    }

    private fun cleanupTouch() {
        removeCallbacks(longPressRunnable)
        mode = Mode.NONE
        activeLayerId = null
        moved = false
        longPressFired = false
        snapGuideMs = null
        disallowIntercept(false)
        invalidate()
    }

    private fun seekTo(x: Float) {
        val time = pixelToTime(x)
        playheadMs = time
        onSeek?.invoke(time)
        invalidate()
    }

    private fun seekToPixel(x: Float) {
        val time = pixelToTime(x)
        playheadMs = time
        onSeek?.invoke(time)
    }

    private fun applySnap(candidateMs: Long): Long {
        val clipEdges = layers.flatMap { listOf(it.startTimeMs, it.endTimeMs) }
        val track = audio
        val audioEdges = if (track == null) {
            emptyList()
        } else {
            listOf(track.startMs, track.startMs + track.durationMs)
        }
        val keyframes = layers.flatMap { layer -> layer.keyframes.map { it.timeMs } }
        val snapped = SnapEngine.snap(
            candidateMs,
            playheadMs,
            clipEdges,
            audioEdges,
            keyframes,
            snapToleranceMs
        )
        snapGuideMs = snapped?.timeMs
        return snapped?.timeMs ?: candidateMs
    }

    private fun layerAtRow(row: Int): TextLayer? {
        if (row < 0 || layers.isEmpty()) return null
        val index = layers.size - 1 - row
        return layers.getOrNull(index)
    }

    private fun layerById(id: Long?): TextLayer? =
        if (id == null) null else layers.firstOrNull { it.id == id }

    private fun keyframeAt(layer: TextLayer, x: Float, y: Float): Long? {
        if (layer.keyframes.isEmpty()) return null
        val index = layers.indexOfFirst { it.id == layer.id }
        if (index < 0) return null
        val row = layers.size - 1 - index
        val clipBottom = rulerHeight + audioOffset + row * rowHeight + rowHeight - clipInset
        val diamondY = clipBottom - 7f * density
        if (abs(y - diamondY) > diamondTouch) return null
        return layer.keyframes
            .filter { it.timeMs in layer.startTimeMs..layer.endTimeMs }
            .firstOrNull { abs(timeToPixel(it.timeMs) - x) <= diamondTouch * 1.4f }
            ?.timeMs
    }

    private fun disallowIntercept(disallow: Boolean) {
        parent?.requestDisallowInterceptTouchEvent(disallow)
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }
}
