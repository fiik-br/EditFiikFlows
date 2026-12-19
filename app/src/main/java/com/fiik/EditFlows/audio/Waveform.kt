package com.fiik.EditFlows.audio

import kotlin.math.abs

/** Picos normalizados para desenhar o waveform da faixa de áudio. */
object Waveform {
    fun peaks(samples: ShortArray, buckets: Int): List<Float> {
        if (samples.isEmpty() || buckets <= 0) return emptyList()
        val size = buckets.coerceAtMost(samples.size)
        val step = samples.size.toFloat() / size
        var globalMax = 1
        for (sample in samples) globalMax = maxOf(globalMax, abs(sample.toInt()))
        return (0 until size).map { index ->
            val from = (index * step).toInt()
            val to = ((index + 1) * step).toInt().coerceAtMost(samples.size)
            var localMax = 0
            for (i in from until to) localMax = maxOf(localMax, abs(samples[i].toInt()))
            localMax.toFloat() / globalMax.toFloat()
        }
    }
}
