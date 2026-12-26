package com.fiik.EditFlows.model

import com.fiik.EditFlows.audio.AudioTrack
import com.fiik.EditFlows.effects.EffectType
import com.fiik.EditFlows.effects.TextEffect

class EditorDocument {
    private val mutableLayers = mutableListOf<TextLayer>()
    private var nextId = 1L

    var imageWidth: Int = 0
        private set
    var imageHeight: Int = 0
        private set
    var durationMs: Long = DEFAULT_DURATION_MS
        private set
    var audio: AudioTrack? = null
        private set
    var selectedId: Long? = null
        private set

    val layers: List<TextLayer> get() = mutableLayers.toList()
    val hasImage: Boolean get() = imageWidth > 0 && imageHeight > 0

    /**
     * Substitui a imagem de fundo. A duração escolhida pelo projeto e a áudio
     * preservam-se; apenas a geometria do projeto muda.
     */
    /**
     * restaura o documento de um projeto: dimensões, duração e camadas já
     * sanitizadas; seus keyframes/efeitos dentro dos novos limites também são.
     * Áudio e seleção só entram quando válidos.
     */
    fun restore(
        imageWidth: Int,
        imageHeight: Int,
        durationMs: Long,
        layers: List<TextLayer>,
        audio: AudioTrack?,
        selectedId: Long?
    ) {
        if (imageWidth > 0 && imageHeight > 0) {
            this.imageWidth = imageWidth
            this.imageHeight = imageHeight
        }
        if (durationMs >= 1L) {
            this.durationMs = durationMs.coerceIn(MIN_DURATION_MS, MAX_DURATION_MS)
        }
        this.audio = audio
        this.selectedId = if (layers.none { it.id == selectedId }) null else selectedId
        mutableLayers.clear()
        mutableLayers.addAll(layers.map { it.sanitized(this.imageWidth, this.imageHeight, this.durationMs) })
        nextId = layers.maxOfOrNull { it.id }?.plus(1L) ?: 1L
    }

    fun resetImage(width: Int, height: Int) {
        require(width > 0 && height > 0)
        imageWidth = width
        imageHeight = height
        mutableLayers.clear()
        selectedId = null
        nextId = 1L
    }

    /** Identificador que será usado pela próxima camada criada (para o histórico). */
    fun nextIdSnapshot(): Long = nextId

    /**
     * Restaura exatamente um estado guardado no histórico, preservando o
     * contador de IDs para não reutilizar identificadores de camadas passadas.
     */
    fun restoreHistory(
        layers: List<TextLayer>,
        durationMs: Long,
        audio: AudioTrack?,
        selectedId: Long?,
        nextId: Long
    ) {
        this.durationMs = durationMs.coerceIn(MIN_DURATION_MS, MAX_DURATION_MS)
        this.audio = audio
        this.selectedId = if (layers.none { it.id == selectedId }) null else selectedId
        mutableLayers.clear()
        mutableLayers.addAll(layers)
        val minimumNext = (layers.maxOfOrNull { it.id } ?: 0L) + 1L
        this.nextId = maxOf(nextId, minimumNext)
    }

    fun addLayer(text: String = "Texto", name: String? = null): TextLayer {
        check(hasImage) { "Import an image first" }
        val id = nextId++
        val layer = TextLayer.create(
            id = id,
            imageWidth = imageWidth,
            imageHeight = imageHeight,
            durationMs = durationMs,
            text = text,
            name = name ?: "Texto $id"
        )
        mutableLayers += layer
        selectedId = layer.id
        return layer
    }

    fun select(id: Long): Boolean {
        if (mutableLayers.none { it.id == id }) return false
        selectedId = id
        return true
    }

    fun clearSelection() {
        selectedId = null
    }

    fun selectedLayer(): TextLayer? = mutableLayers.firstOrNull { it.id == selectedId }

    fun layer(id: Long): TextLayer? = mutableLayers.firstOrNull { it.id == id }

    fun update(id: Long, transform: (TextLayer) -> TextLayer): TextLayer? {
        val index = mutableLayers.indexOfFirst { it.id == id }
        if (index < 0) return null
        val updated = transform(mutableLayers[index])
            .copy(id = id)
            .sanitized(imageWidth, imageHeight, durationMs)
        mutableLayers[index] = updated
        return updated
    }

    fun rename(id: Long, name: String): Boolean {
        val trimmed = name.trim()
        if (trimmed.isEmpty() || mutableLayers.none { it.id == id }) return false
        update(id) { it.copy(name = trimmed) }
        return true
    }

    fun duplicate(id: Long, copySuffix: String = " (cópia)"): TextLayer? {
        val index = mutableLayers.indexOfFirst { it.id == id }
        if (index < 0) return null
        val source = mutableLayers[index]
        val offsetX = imageWidth * 0.03f
        val offsetY = imageHeight * 0.03f
        val copy = source.copy(
            id = nextId++,
            name = source.name + copySuffix,
            xPx = source.xPx + offsetX,
            yPx = source.yPx + offsetY,
            keyframes = source.keyframes.map {
                it.copy(xPx = it.xPx + offsetX, yPx = it.yPx + offsetY)
            },
            effects = source.effects.toList()
        ).sanitized(imageWidth, imageHeight, durationMs)
        mutableLayers.add(index + 1, copy)
        selectedId = copy.id
        return copy
    }

    fun delete(id: Long): Boolean {
        val index = mutableLayers.indexOfFirst { it.id == id }
        if (index < 0) return false
        mutableLayers.removeAt(index)
        if (selectedId == id) {
            selectedId = when {
                mutableLayers.isEmpty() -> null
                index < mutableLayers.size -> mutableLayers[index].id
                else -> mutableLayers.last().id
            }
        }
        return true
    }

    fun move(id: Long, towardTop: Boolean): Boolean {
        val index = mutableLayers.indexOfFirst { it.id == id }
        if (index < 0) return false
        val destination = if (towardTop) index + 1 else index - 1
        if (destination !in mutableLayers.indices) return false
        val layer = mutableLayers.removeAt(index)
        mutableLayers.add(destination, layer)
        return true
    }

    fun setVisible(id: Long, visible: Boolean): Boolean {
        if (mutableLayers.none { it.id == id }) return false
        update(id) { it.copy(visible = visible) }
        return true
    }

    fun setDuration(newDurationMs: Long): Boolean {
        val clamped = newDurationMs.coerceIn(MIN_DURATION_MS, MAX_DURATION_MS)
        if (clamped == durationMs) return false
        durationMs = clamped
        audio = audio?.clamp(durationMs)
        mutableLayers.replaceAll { it.sanitized(imageWidth, imageHeight, durationMs) }
        return true
    }

    fun updateClip(id: Long, startMs: Long, endMs: Long): TextLayer? {
        if (layer(id) == null) return null
        val safeStart = startMs.coerceIn(0L, (durationMs - TextLayer.MIN_CLIP_MS).coerceAtLeast(0L))
        val safeEnd = endMs.coerceIn(
            (safeStart + TextLayer.MIN_CLIP_MS).coerceAtMost(durationMs),
            durationMs
        )
        return update(id) {
            it.copy(startTimeMs = safeStart, endTimeMs = safeEnd)
        }
    }

    /** Remove um intervalo e encaixa todo o conteúdo posterior para a esquerda. */
    fun rippleDelete(startMs: Long, endMs: Long): Boolean {
        val cutDuration = endMs - startMs
        if (cutDuration < AudioTrack.MIN_CLIP_MS) return false
        if (startMs < 0L || endMs > durationMs) return false
        if (durationMs - cutDuration < MIN_DURATION_MS) return false
        val track = audio ?: return false
        if (startMs < track.startMs || endMs > track.startMs + track.durationMs) return false

        val rebuilt = mutableLayers.flatMap { layer ->
            rippleLayer(layer, startMs, endMs, cutDuration)
        }
        mutableLayers.clear()
        mutableLayers.addAll(rebuilt)
        durationMs -= cutDuration
        audio = track.removeRange(startMs, endMs).clamp(durationMs)
        mutableLayers.replaceAll { it.sanitized(imageWidth, imageHeight, durationMs) }
        if (selectedId != null && mutableLayers.none { it.id == selectedId }) {
            selectedId = mutableLayers.firstOrNull()?.id
        }
        return true
    }

    private fun rippleLayer(
        layer: TextLayer,
        cutStart: Long,
        cutEnd: Long,
        cutDuration: Long
    ): List<TextLayer> {
        if (layer.startTimeMs >= cutEnd) {
            return listOf(
                layer.copy(
                    startTimeMs = layer.startTimeMs - cutDuration,
                    endTimeMs = layer.endTimeMs - cutDuration,
                    keyframes = layer.keyframes.map {
                        it.copy(timeMs = it.timeMs - cutDuration)
                    },
                    effects = layer.effects.map {
                        it.copy(startMs = it.startMs - cutDuration)
                    }
                )
            )
        }
        if (layer.endTimeMs <= cutStart) return listOf(layer)
        if (layer.startTimeMs >= cutStart && layer.endTimeMs <= cutEnd) return emptyList()

        val beforeEnd = minOf(layer.endTimeMs, cutStart)
        val afterStart = maxOf(layer.startTimeMs, cutEnd)
        val before = if (
            layer.startTimeMs < cutStart &&
            beforeEnd - layer.startTimeMs >= TextLayer.MIN_CLIP_MS
        ) {
            layer.copy(
                endTimeMs = beforeEnd,
                keyframes = layer.keyframes.filter { it.timeMs < cutStart },
                effects = layer.effects.mapNotNull { effect ->
                    val effectEnd = effect.startMs + effect.durationMs
                    when {
                        effect.startMs >= cutStart -> null
                        effectEnd <= cutStart -> effect
                        else -> {
                            val duration = cutStart - effect.startMs
                            if (duration >= TextLayer.MIN_EFFECT_MS) {
                                effect.copy(durationMs = duration)
                            } else {
                                null
                            }
                        }
                    }
                }
            )
        } else {
            null
        }

        val after = if (
            afterStart < layer.endTimeMs &&
            layer.endTimeMs - afterStart >= TextLayer.MIN_CLIP_MS
        ) {
            layer.copy(
                id = if (before == null) layer.id else nextId++,
                startTimeMs = afterStart - cutDuration,
                endTimeMs = layer.endTimeMs - cutDuration,
                keyframes = layer.keyframes.filter { it.timeMs >= cutEnd }.map {
                    it.copy(timeMs = it.timeMs - cutDuration)
                },
                effects = layer.effects.mapNotNull { effect ->
                    val effectEnd = effect.startMs + effect.durationMs
                    when {
                        effect.startMs >= cutEnd -> {
                            effect.copy(startMs = effect.startMs - cutDuration)
                        }
                        effectEnd > cutEnd -> {
                            val duration = effectEnd - cutEnd
                            if (duration >= TextLayer.MIN_EFFECT_MS) {
                                effect.copy(
                                    startMs = cutEnd - cutDuration,
                                    durationMs = duration
                                )
                            } else {
                                null
                            }
                        }
                        else -> null
                    }
                }
            )
        } else {
            null
        }
        return listOfNotNull(before, after)
    }

    fun addKeyframe(id: Long, timeMs: Long): TextLayer? {
        val layer = layer(id) ?: return null
        val time = timeMs.coerceIn(0L, durationMs)
        val resolved = layer.resolveAt(time)
        return update(id) { it.withKeyframe(time, resolved) }
    }

    fun hasKeyframe(id: Long, timeMs: Long): Boolean {
        return layer(id)?.keyframes?.any { it.timeMs == timeMs } == true
    }

    fun removeKeyframe(id: Long, timeMs: Long): Boolean {
        val layer = layer(id) ?: return false
        if (layer.keyframes.none { it.timeMs == timeMs }) return false
        update(id) { it.withoutKeyframe(timeMs) }
        return true
    }

    fun addEffect(id: Long, type: EffectType, startMs: Long, durationMs: Long): TextEffect? {
        val layer = layer(id) ?: return null
        val nextId = (layer.effects.maxOfOrNull { it.id } ?: 0L) + 1L
        val effect = TextEffect(nextId, type, startMs, durationMs)
        update(id) { it.copy(effects = it.effects + effect) }
        return effect
    }

    fun removeEffect(id: Long, effectId: Long): Boolean {
        val layer = layer(id) ?: return false
        if (layer.effects.none { it.id == effectId }) return false
        update(id) { it.copy(effects = it.effects.filterNot { e -> e.id == effectId }) }
        return true
    }

    fun updateEffect(id: Long, effectId: Long, transform: (TextEffect) -> TextEffect): Boolean {
        val layer = layer(id) ?: return false
        if (layer.effects.none { it.id == effectId }) return false
        update(id) {
            it.copy(effects = it.effects.map { e -> if (e.id == effectId) transform(e) else e })
        }
        return true
    }

    fun setAudio(track: AudioTrack) {
        val available = track.clamp(MAX_DURATION_MS)
        val requiredDuration = available.startMs + available.durationMs
        durationMs = durationMs
            .coerceAtLeast(requiredDuration)
            .coerceAtMost(MAX_DURATION_MS)
        audio = available.clamp(durationMs)
        mutableLayers.replaceAll { it.sanitized(imageWidth, imageHeight, durationMs) }
    }

    fun updateAudio(transform: (AudioTrack) -> AudioTrack) {
        audio = audio?.let { transform(it).clamp(durationMs) }
    }

    fun clearAudio() {
        audio = null
    }

    fun snapshot(): List<TextLayer> = mutableLayers.toList()

    companion object {
        const val DEFAULT_DURATION_MS = 10_000L
        const val MIN_DURATION_MS = 1000L
        const val MAX_DURATION_MS = 3_600_000L
    }
}
