package com.fiik.EditFlows.audio

/** Converte PCM para 44,1 kHz estéreo aplicando volume linear. */
object AudioMixer {
    fun resampleAndMix(
        source: ShortArray,
        sourceSampleRate: Int,
        sourceChannels: Int,
        targetSampleRate: Int = 44100,
        targetChannels: Int = 2,
        volume: Float = 1f
    ): ShortArray {
        require(sourceSampleRate > 0 && sourceChannels > 0)
        require(targetSampleRate > 0 && targetChannels > 0)
        val sourceFrames = source.size / sourceChannels
        if (sourceFrames == 0) return ShortArray(0)
        val targetFrames = sourceFrames * targetSampleRate / sourceSampleRate
        if (targetFrames <= 0) return ShortArray(0)

        val output = ShortArray(targetFrames * targetChannels)
        val ratio = sourceFrames.toFloat() / targetFrames
        for (frame in 0 until targetFrames) {
            val sourceFrame = (frame * ratio).toInt().coerceAtMost(sourceFrames - 1)
            var mono = 0
            for (channel in 0 until sourceChannels) {
                mono += source[sourceFrame * sourceChannels + channel].toInt()
            }
            mono /= sourceChannels
            val value = (mono * volume).toInt().coerceIn(-32768, 32767).toShort()
            for (channel in 0 until targetChannels) {
                output[frame * targetChannels + channel] = value
            }
        }
        return output
    }
}
