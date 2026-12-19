package com.fiik.EditFlows.audio

/** Intervalo conservado de uma faixa musical original. */
data class AudioSegment(
    val sourceStartMs: Long,
    val durationMs: Long
) {
    val sourceEndMs: Long get() = sourceStartMs + durationMs
}

/** Uma única trilha musical com segmentos conservados, posição e volume no projeto. */
data class AudioTrack(
    val uri: String,
    val name: String,
    val startMs: Long,
    val segments: List<AudioSegment>,
    val sourceDurationMs: Long,
    val volume: Float
) {
    val durationMs: Long get() = segments.sumOf { it.durationMs }

    fun clamp(projectDurationMs: Long): AudioTrack {
        val safeProject = projectDurationMs.coerceAtLeast(MIN_CLIP_MS)
        val clean = segments
            .filter { it.durationMs > 0L }
            .sortedBy { it.sourceStartMs }
            .map { segment ->
                val safeSourceStart = segment.sourceStartMs.coerceIn(
                    0L,
                    (sourceDurationMs - MIN_CLIP_MS).coerceAtLeast(0L)
                )
                segment.copy(
                    sourceStartMs = safeSourceStart,
                    durationMs = segment.durationMs.coerceAtMost(
                        (sourceDurationMs - safeSourceStart).coerceAtLeast(0L)
                    )
                )
            }
            .filter { it.durationMs > 0L }
        val total = clean.sumOf { it.durationMs }
        val safeStart = startMs.coerceIn(
            0L,
            (safeProject - MIN_CLIP_MS).coerceAtLeast(0L)
        )
        val room = (safeProject - safeStart).coerceAtLeast(0L)
        val fitted = fitDuration(clean, total.coerceAtMost(room))
        return copy(
            startMs = safeStart,
            segments = fitted,
            volume = volume.coerceIn(0f, 1f)
        )
    }

    fun segmentIndexAt(timelineOffsetMs: Long): Int {
        if (timelineOffsetMs < 0L) return -1
        var elapsed = 0L
        segments.forEachIndexed { index, segment ->
            val segmentEnd = elapsed + segment.durationMs
            if (timelineOffsetMs < segmentEnd) return index
            elapsed = segmentEnd
        }
        return -1
    }

    fun segmentTimelineStart(index: Int): Long {
        var elapsed = 0L
        repeat(index.coerceIn(0, segments.size)) { position ->
            elapsed += segments[position].durationMs
        }
        return elapsed
    }

    fun sourcePositionAt(timelineOffsetMs: Long): Long? {
        val index = segmentIndexAt(timelineOffsetMs)
        if (index < 0) return null
        val segment = segments[index]
        return segment.sourceStartMs + (timelineOffsetMs - segmentTimelineStart(index))
    }

    /** Remove um intervalo global da faixa e fecha o espaço entre segmentos. */
    fun removeRange(startMs: Long, endMs: Long): AudioTrack {
        if (endMs <= startMs) return this
        val localStart = (startMs - this.startMs).coerceAtLeast(0L)
        val localEnd = (endMs - this.startMs).coerceAtMost(durationMs)
        if (localEnd <= localStart) return this

        val kept = mutableListOf<AudioSegment>()
        var elapsed = 0L
        segments.forEach { segment ->
            val segmentStart = elapsed
            val segmentEnd = elapsed + segment.durationMs
            elapsed = segmentEnd
            val overlapStart = localStart.coerceIn(segmentStart, segmentEnd)
            val overlapEnd = localEnd.coerceIn(segmentStart, segmentEnd)
            if (overlapEnd <= overlapStart) {
                kept += segment
                return@forEach
            }
            val beforeDuration = overlapStart - segmentStart
            val afterDuration = segmentEnd - overlapEnd
            if (beforeDuration > 0L) {
                kept += AudioSegment(segment.sourceStartMs, beforeDuration)
            }
            if (afterDuration > 0L) {
                kept += AudioSegment(
                    segment.sourceStartMs + (overlapEnd - segmentStart),
                    afterDuration
                )
            }
        }
        return copy(segments = kept)
    }

    /** Recorta o início mantendo a borda direita fixa. */
    fun trimStartTo(newStartMs: Long): AudioTrack {
        var remaining = (newStartMs - startMs).coerceIn(0L, durationMs)
        if (remaining == 0L) return this
        val kept = mutableListOf<AudioSegment>()
        segments.forEach { segment ->
            when {
                remaining >= segment.durationMs -> {
                    remaining -= segment.durationMs
                }
                remaining > 0L -> {
                    kept += segment.copy(
                        sourceStartMs = segment.sourceStartMs + remaining,
                        durationMs = segment.durationMs - remaining
                    )
                    remaining = 0L
                }
                else -> kept += segment
            }
        }
        return copy(startMs = newStartMs, segments = kept)
    }

    /** Recorta o fim mantendo a borda esquerda fixa. */
    fun trimEndTo(newEndMs: Long): AudioTrack {
        val requestedDuration = (newEndMs - startMs).coerceAtLeast(0L)
        if (requestedDuration >= durationMs) return this
        return copy(segments = fitDuration(segments, requestedDuration))
    }

    fun moveTo(newStartMs: Long): AudioTrack = copy(startMs = newStartMs)

    private fun fitDuration(
        source: List<AudioSegment>,
        targetMs: Long
    ): List<AudioSegment> {
        val output = mutableListOf<AudioSegment>()
        var remaining = targetMs
        source.forEach { segment ->
            if (remaining <= 0L) return@forEach
            val duration = segment.durationMs.coerceAtMost(remaining)
            output += segment.copy(durationMs = duration)
            remaining -= duration
        }
        return output
    }

    companion object {
        const val MIN_CLIP_MS = 100L
    }
}
