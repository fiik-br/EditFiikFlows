# Áudio na Timeline Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Permitir importar um MP3 para a timeline, posicioná-lo/recortá-lo com waveform e volume, ouvi-lo no preview e exportá-lo com som no MP4.

**Architecture:** `PcmDecoder` transforma o áudio em PCM; `Waveform` gera picos para desenho; `AudioTrack` guarda posição/recorte/volume no documento; `AudioPlayerController` sincroniza reprodução; `AudioExporter` converte o trecho para AAC e `VideoExporter` intercala os pacotes AAC com o vídeo no `MediaMuxer`.

**Tech Stack:** Kotlin 1.9.22, `MediaExtractor`, `MediaCodec` (AAC LC), `MediaPlayer`, `MediaMuxer`, JUnit 4, AndroidJUnit4.

**Spec:** `docs/superpowers/specs/2026-11-23-text-effects-and-audio-design.md`

## Global Constraints

- package/namespace `com.fiik.EditFlows`; não renomear.
- `minSdk 26`, `compileSdk 36`, `targetSdk 34`.
- Sem novas dependências externas; apenas APIs do Android.
- Uma trilha de áudio por projeto.
- Comando de build: `JAVA_HOME=/usr/lib/jvm/java-21-openjdk ./gradlew <tarefas> --no-daemon`.
- Dispositivo: `ZF523HV8TN` (moto e7, API 29).
- Não fazer commits.

---

### Task 1: Modelo de áudio, decoder PCM e waveform

**Files:**
- Create: `app/src/main/java/com/fiik/EditFlows/audio/AudioTrack.kt`
- Create: `app/src/main/java/com/fiik/EditFlows/audio/PcmDecoder.kt`
- Create: `app/src/main/java/com/fiik/EditFlows/audio/Waveform.kt`
- Modify: `app/src/main/java/com/fiik/EditFlows/model/EditorDocument.kt`
- Modify: `app/src/main/java/com/fiik/EditFlows/EditorViewModel.kt`
- Test: `app/src/test/java/com/fiik/EditFlows/audio/AudioMathTest.kt`
- Test: `app/src/androidTest/java/com/fiik/EditFlows/audio/PcmDecoderTest.kt`

**Interfaces:**
- Produces: `AudioTrack(uri, name, startMs, trimStartMs, usedDurationMs, sourceDurationMs, volume)`, `AudioTrack.clamp(start,end,duration): AudioTrack`, `PcmDecoder.decode(context, uri): DecodedPcm(samples, sampleRate, channels)`, `Waveform.peaks(samples, buckets): List<Float>`, `EditorDocument.audio`, `setAudio`, `updateAudio`, `clearAudio`.

- [ ] **Step 1: Escrever testes que falham**

```kotlin
package com.fiik.EditFlows.audio

import org.junit.Assert.assertEquals
import org.junit.Test

class AudioMathTest {
    @Test
    fun `clamp keeps trim and duration inside project`() {
        val track = AudioTrack(
            uri = "content://audio/1",
            name = "música.mp3",
            startMs = 9000L,
            trimStartMs = 5000L,
            usedDurationMs = 9000L,
            sourceDurationMs = 10000L,
            volume = 2f
        )
        val clamped = track.clamp(projectDurationMs = 5000L)

        assertEquals(4900L, clamped.startMs)
        assertEquals(5000L, clamped.trimStartMs)
        assertEquals(100L, clamped.usedDurationMs)
        assertEquals(1f, clamped.volume, 0f)
    }

    @Test
    fun `peaks normalize a full scale sine wave`() {
        val samples = ShortArray(8000) { i ->
            (30000.0 * kotlin.math.sin(2.0 * Math.PI * 440.0 * i / 8000.0)).toInt().toShort()
        }
        val peaks = Waveform.peaks(samples, 10)

        assertEquals(10, peaks.size)
        assertEquals(1f, peaks.maxOrNull()!!, 0.05f)
        assertEquals(true, peaks.all { it in 0f..1f })
    }
}
```

- [ ] **Step 2: Rodar testes e confirmar falha**

Run: `JAVA_HOME=/usr/lib/jvm/java-21-openjdk ./gradlew testDebugUnitTest --tests '*AudioMathTest' --no-daemon`
Expected: FAIL com classes não encontradas.

- [ ] **Step 3: Implementar `AudioTrack`**

```kotlin
package com.fiik.EditFlows.audio

data class AudioTrack(
    val uri: String,
    val name: String,
    val startMs: Long,
    val trimStartMs: Long,
    val usedDurationMs: Long,
    val sourceDurationMs: Long,
    val volume: Float
) {
    fun clamp(projectDurationMs: Long): AudioTrack {
        val safeProject = projectDurationMs.coerceAtLeast(MIN_CLIP_MS)
        val safeStart = startMs.coerceIn(0L, (safeProject - MIN_CLIP_MS).coerceAtLeast(0L))
        val safeTrim = trimStartMs.coerceIn(
            0L,
            (sourceDurationMs - MIN_CLIP_MS).coerceAtLeast(0L)
        )
        val available = (sourceDurationMs - safeTrim).coerceAtLeast(MIN_CLIP_MS)
        val room = (safeProject - safeStart).coerceAtLeast(MIN_CLIP_MS)
        return copy(
            startMs = safeStart,
            trimStartMs = safeTrim,
            usedDurationMs = usedDurationMs.coerceIn(MIN_CLIP_MS, minOf(available, room)),
            volume = volume.coerceIn(0f, 1f)
        )
    }

    companion object { const val MIN_CLIP_MS = 100L }
}
```

- [ ] **Step 4: Implementar `Waveform`**

```kotlin
package com.fiik.EditFlows.audio

import kotlin.math.abs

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
```

- [ ] **Step 5: Implementar `PcmDecoder`**

```kotlin
package com.fiik.EditFlows.audio

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder

data class DecodedPcm(
    val samples: ShortArray,
    val sampleRate: Int,
    val channels: Int
)

object PcmDecoder {
    fun decode(context: Context, uri: Uri): DecodedPcm {
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            extractor.setDataSource(context, uri, null)
            val trackIndex = (0 until extractor.trackCount).firstOrNull { index ->
                extractor.getTrackFormat(index)
                    .getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
            } ?: throw IOException("Arquivo sem faixa de áudio")
            val format = extractor.getTrackFormat(trackIndex)
            val mime = format.getString(MediaFormat.KEY_MIME)
                ?: throw IOException("MIME de áudio desconhecido")
            extractor.selectTrack(trackIndex)

            codec = MediaCodec.createDecoderByType(mime)
            codec.configure(format, null, null, 0)
            codec.start()

            val result = java.util.ArrayList<Short>()
            val info = MediaCodec.BufferInfo()
            var inputEos = false
            var outputEos = false
            var sampleRate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            var channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)

            while (!outputEos) {
                if (!inputEos) {
                    val inputIndex = codec.dequeueInputBuffer(10_000L)
                    if (inputIndex >= 0) {
                        val buffer = codec.getInputBuffer(inputIndex)
                            ?: throw IOException("Buffer de entrada indisponível")
                        val size = extractor.readSampleData(buffer, 0)
                        if (size < 0) {
                            codec.queueInputBuffer(
                                inputIndex, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM
                            )
                            inputEos = true
                        } else {
                            codec.queueInputBuffer(
                                inputIndex, 0, size, extractor.sampleTime, 0
                            )
                            extractor.advance()
                        }
                    }
                }
                when (val outputIndex = codec.dequeueOutputBuffer(info, 10_000L)) {
                    MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        val output = codec.outputFormat
                        sampleRate = output.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                        channels = output.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                    }
                    MediaCodec.INFO_TRY_AGAIN_LATER -> Unit
                    else -> if (outputIndex >= 0) {
                        val buffer = codec.getOutputBuffer(outputIndex)
                            ?: throw IOException("Buffer de saída indisponível")
                        if (info.size > 0) {
                            buffer.order(ByteOrder.nativeOrder())
                            val shorts = buffer.asShortBuffer()
                            val chunk = ShortArray(shorts.remaining())
                            shorts.get(chunk)
                            result.addAll(chunk.asIterable())
                        }
                        codec.releaseOutputBuffer(outputIndex, false)
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) {
                            outputEos = true
                        }
                    }
                }
            }
            return DecodedPcm(result.toShortArray(), sampleRate, channels)
        } finally {
            try {
                codec?.stop()
            } catch (_: Exception) {
            }
            try {
                codec?.release()
            } catch (_: Exception) {
            }
            extractor.release()
        }
    }
}
```

- [ ] **Step 6: Integrar no documento e no ViewModel**

Em `EditorDocument`:

```kotlin
    var audio: AudioTrack? = null
        private set

    fun setAudio(track: AudioTrack) {
        audio = track.clamp(durationMs)
    }

    fun updateAudio(transform: (AudioTrack) -> AudioTrack) {
        audio = audio?.let { transform(it).clamp(durationMs) }
    }

    fun clearAudio() {
        audio = null
    }
```

Dentro de `resetImage()` e `setDuration()`, acrescentar respectivamente `audio = null` e `audio = audio?.clamp(durationMs)`.

Em `EditorUiState`, adicionar `val audio: AudioTrack? = null`; em `publish()`, `audio = document.audio`.
No `EditorViewModel`, adicionar:

```kotlin
    fun setAudio(track: AudioTrack) { document.setAudio(track); publish() }
    fun updateAudio(transform: (AudioTrack) -> AudioTrack) { document.updateAudio(transform); publish() }
    fun clearAudio() { document.clearAudio(); publish() }
```

- [ ] **Step 7: Criar asset de áudio de teste**

Run: `ffmpeg -f lavfi -i "sine=frequency=440:duration=1" -q:a 9 -y app/src/androidTest/res/raw/test_tone.mp3`
Run: `ls -l app/src/androidTest/res/raw/test_tone.mp3`
Expected: arquivo MP3 de ~1 segundo criado. Se `ffmpeg` não existir, usar `sox -n -r 44100 -c 1 app/src/androidTest/res/raw/test_tone.wav synth 1 sine 440` e trocar `test_tone` nos testes para o WAV.

- [ ] **Step 8: Teste instrumentado do decoder**

```kotlin
@RunWith(AndroidJUnit4::class)
class PcmDecoderTest {
    @Test
    fun decodesShortMp3ToPcm() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val id = context.resources.getIdentifier("test_tone", "raw", context.packageName)
        val uri = Uri.parse("android.resource://${context.packageName}/$id")
        val pcm = PcmDecoder.decode(context, uri)

        assert(pcm.samples.isNotEmpty())
        assert(pcm.sampleRate > 0)
        assert(pcm.channels >= 1)
    }
}
```

- [ ] **Step 9: Rodar testes**

Run: `JAVA_HOME=/usr/lib/jvm/java-21-openjdk ./gradlew testDebugUnitTest connectedDebugAndroidTest --no-daemon`
Expected: BUILD SUCCESSFUL.

---

### Task 2: Reprodução sincronizada

**Files:**
- Create: `app/src/main/java/com/fiik/EditFlows/audio/AudioPlayerController.kt`

**Interfaces:**
- Consumes: `AudioTrack`, `EditorViewModel.currentPlayheadMs`.
- Produces: `prepare(track)`, `startAt(playheadMs)`, `pause()`, `stop()`, `release()`.

- [ ] **Step 1: Implementar controlador**

```kotlin
package com.fiik.EditFlows.audio

import android.content.Context
import android.media.MediaPlayer
import android.net.Uri
import kotlin.math.roundToInt

class AudioPlayerController(private val context: Context) {
    private var player: MediaPlayer? = null
    private var track: AudioTrack? = null

    fun prepare(audio: AudioTrack) {
        release()
        track = audio
        val mediaPlayer = MediaPlayer.create(context, Uri.parse(audio.uri))
        if (mediaPlayer == null) {
            track = null
            return
        }
        mediaPlayer.setVolume(audio.volume, audio.volume)
        player = mediaPlayer
    }

    fun startAt(playheadMs: Long) {
        val current = track ?: return
        val mediaPlayer = player ?: return
        if (playheadMs < current.startMs || playheadMs >= current.startMs + current.usedDurationMs) {
            return
        }
        val offsetInClip = playheadMs - current.startMs
        val seekTo = current.trimStartMs + offsetInClip
        try {
            mediaPlayer.seekTo(seekTo.roundToInt())
            mediaPlayer.start()
        } catch (_: IllegalStateException) {
            prepare(current)
        }
    }

    fun pause() {
        try {
            player?.pause()
        } catch (_: IllegalStateException) {
        }
    }

    fun setVolume(volume: Float) {
        val safe = volume.coerceIn(0f, 1f)
        player?.setVolume(safe, safe)
        track = track?.copy(volume = safe)
    }

    fun stop() {
        try {
            player?.stop()
        } catch (_: IllegalStateException) {
        }
    }

    fun release() {
        try {
            player?.release()
        } catch (_: Exception) {
        }
        player = null
    }
}
```

- [ ] **Step 2: Ligar na Activity**

Em `MainActivity`:

```kotlin
    private lateinit var audioPlayer: AudioPlayerController
```

`onCreate`: `audioPlayer = AudioPlayerController(this)`.
`startPlayback()`: `audioPlayer.startAt(viewModel.currentPlayheadMs)`.
`pausePlayback()`: `audioPlayer.pause()`.
`renderState()`: quando `state.audio` mudar, chamar `audioPlayer.prepare(state.audio)`; se null, `audioPlayer.release()`.
`onDestroy()`: `audioPlayer.release()`.

- [ ] **Step 3: Verificar compilação**

Run: `JAVA_HOME=/usr/lib/jvm/java-21-openjdk ./gradlew compileDebugKotlin --no-daemon`
Expected: BUILD SUCCESSFUL.

---

### Task 3: Faixa de áudio na timeline

**Files:**
- Modify: `app/src/main/java/com/fiik/EditFlows/ui/TimelineView.kt`
- Test: `app/src/androidTest/java/com/fiik/EditFlows/ui/AudioTimelineViewTest.kt`

**Interfaces:**
- Consumes: `AudioTrack`, `Waveform.peaks`.
- Produces: `TimelineView.setAudio(audio, peaks)`, `onAudioChanged: (Long, Long, Long) -> Unit`.

- [ ] **Step 1: Adicionar estado e callback**

Campos:

```kotlin
    var onAudioChanged: ((Long, Long, Long) -> Unit)? = null
    private var audio: AudioTrack? = null
    private var audioPeaks: List<Float> = emptyList()
    private val audioRowHeight = 38f * density

    fun setAudio(audio: AudioTrack?, peaks: List<Float>) {
        this.audio = audio
        audioPeaks = peaks
        requestLayout()
        invalidate()
    }
```

`onMeasure`: `val rowCount = layers.size.coerceAtLeast(1)`: alterar para somar `if (audio != null) audioRowHeight else 0f` em `desiredHeight`.

`drawRows`: `val offset = if (audio == null) 0f else audioRowHeight`; usar `top = rulerHeight + offset + row * rowHeight`; o hint de camada usa `centerY = rulerHeight + offset + rowHeight/2 + 5f*density`.
`drawClips`: `val row = layers.size - 1 - index`; usar `top = rulerHeight + offset + row * rowHeight + clipInset`.
`layerAtRow(row)`: trocar para `layers.getOrNull(layers.size - 1 - (row - audioRowIndex))`, onde `audioRowIndex = if (audio == null) 0 else 1`.

- [ ] **Step 2: Desenhar faixa de áudio**

```kotlin
    private fun drawAudio(canvas: Canvas) {
        val track = audio ?: return
        val top = rulerHeight
        val bottom = top + audioRowHeight
        val audioPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF233B33.toInt() }
        canvas.drawRect(0f, top, width.toFloat(), bottom, audioPaint)

        val left = timeToPixel(track.startMs)
        val right = timeToPixel(track.startMs + track.usedDurationMs)
        val clipPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF2E7D5B.toInt() }
        canvas.drawRoundRect(RectF(left, top + 3f, right, bottom - 3f), 6f, 6f, clipPaint)

        val wavePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFA5F3C8.toInt() }
        val innerTop = top + 6f
        val innerHeight = audioRowHeight - 12f
        val count = audioPeaks.size.coerceAtLeast(1)
        val step = (right - left) / count
        audioPeaks.forEachIndexed { index, peak ->
            val x = left + index * step
            val half = (peak * innerHeight / 2f).coerceAtLeast(0.5f)
            canvas.drawLine(x, innerTop + innerHeight / 2f - half, x, innerTop + innerHeight / 2f + half, wavePaint)
        }

        val handlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFE8FFF2.toInt() }
        canvas.drawRect(left, top, left + 4f * density, bottom, handlePaint)
        canvas.drawRect(right - 4f * density, top, right, bottom, handlePaint)
    }
```

Chamar `drawAudio(canvas)` em `onDraw()` depois de `drawRows(canvas)`.

- [ ] **Step 3: Toque na faixa**

Adicionar `Mode.AUDIO_MOVE`, `Mode.AUDIO_TRIM_START`, `Mode.AUDIO_TRIM_END` e campos `audioStartMs`, `audioTrimMs`, `audioUsedMs`.

Em `handleDown`, antes do cálculo de `row`:

```kotlin
        val track = audio
        if (track != null && event.y in rulerHeight..(rulerHeight + audioRowHeight)) {
            val left = timeToPixel(track.startMs)
            val right = timeToPixel(track.startMs + track.usedDurationMs)
            if (event.x in left - 6f * density..right + 6f * density) {
                audioStartMs = track.startMs
                audioTrimMs = track.trimStartMs
                audioUsedMs = track.usedDurationMs
                val edge = 12f * density
                mode = when {
                    event.x <= left + edge -> Mode.AUDIO_TRIM_START
                    event.x >= right - edge -> Mode.AUDIO_TRIM_END
                    else -> Mode.AUDIO_MOVE
                }
                disallowIntercept(true)
                return true
            }
        }
```

Em `handleMove`, quando `moved`:

```kotlin
            Mode.AUDIO_MOVE -> {
                val delta = ((event.x - downX) / pxPerMs).roundToLong()
                val newStart = quantize(audioStartMs + delta)
                    .coerceIn(0L, (durationMs - audioUsedMs).coerceAtLeast(0L))
                onAudioChanged?.invoke(newStart, audioTrimMs, audioUsedMs)
            }
            Mode.AUDIO_TRIM_START -> {
                val newStart = quantize(pixelToTime(event.x))
                    .coerceIn(0L, (durationMs - audioUsedMs).coerceAtLeast(0L))
                val delta = newStart - audioStartMs
                val newTrim = (audioTrimMs + delta).coerceAtLeast(0L)
                onAudioChanged?.invoke(newStart, newTrim, audioUsedMs)
            }
            Mode.AUDIO_TRIM_END -> {
                val newEnd = quantize(pixelToTime(event.x))
                val newUsed = (newEnd - audioStartMs).coerceIn(
                    AudioTrack.MIN_CLIP_MS,
                    minOf(audioUsedMs + (audio.sourceDurationMs - audioTrimMs - audioUsedMs), durationMs - audioStartMs)
                )
                onAudioChanged?.invoke(audioStartMs, audioTrimMs, newUsed)
            }
```

- [ ] **Step 4: Teste instrumentado**

```kotlin
@Test
fun audioLaneTouchMovesTrack() {
    val context = InstrumentationRegistry.getInstrumentation().targetContext
    val view = TimelineView(context)
    val audio = AudioTrack("content://a", "a.mp3", 1000L, 0L, 3000L, 10000L, 1f)
    view.setAudio(audio, listOf(0.2f, 0.8f, 0.5f))
    view.setContent(emptyList(), null, 0L, 5000L)
    view.measure(
        View.MeasureSpec.makeMeasureSpec(900, View.MeasureSpec.EXACTLY),
        View.MeasureSpec.makeMeasureSpec(220, View.MeasureSpec.EXACTLY)
    )
    view.layout(0, 0, view.measuredWidth, view.measuredHeight)
    var result = -1L
    view.onAudioChanged = { start, _, _ -> result = start }
    val density = context.resources.displayMetrics.density
    val y = 28f * density + 19f * density
    val x = view.timeToPixel(2000L)
    view.onTouchEvent(MotionEvent.obtain(0, 0, MotionEvent.ACTION_DOWN, x, y, 0))
    view.onTouchEvent(MotionEvent.obtain(0, 20, MotionEvent.ACTION_MOVE, x + 50f, y, 0))
    view.onTouchEvent(MotionEvent.obtain(0, 40, MotionEvent.ACTION_UP, x + 50f, y, 0))
    assert(result > 1000L)
}
```

- [ ] **Step 5: Rodar testes**

Run: `JAVA_HOME=/usr/lib/jvm/java-21-openjdk ./gradlew connectedDebugAndroidTest --no-daemon`
Expected: PASS.

---

### Task 4: Conversão PCM → AAC

**Files:**
- Create: `app/src/main/java/com/fiik/EditFlows/io/AudioExporter.kt`
- Test: `app/src/test/java/com/fiik/EditFlows/io/AudioMixerTest.kt`

**Interfaces:**
- Consumes: `DecodedPcm`, `AudioTrack`, `Waveform.peaks`.
- Produces: `AudioPacket(data: ByteArray, presentationTimeUs: Long)`, `PreparedAudio(trackFormat: MediaFormat, packets: List<AudioPacket>)`, `AudioExporter.prepare(context, audio, projectDurationMs): PreparedAudio`, `AudioMixer.resampleAndMix`.

- [ ] **Step 1: Testes que falham**

```kotlin
class AudioMixerTest {
    @Test
    fun `resample duplicates mono to stereo and applies volume`() {
        val source = ShortArray(8000) { 1000 }
        val result = AudioMixer.resampleAndMix(source, 8000, 1, 44100, 2, 0.5f)
        assertEquals(44100 * 2, result.size)
        assertEquals(500, result[0].toInt())
        assertEquals(result[0], result[1])
    }

    @Test
    fun `resample scales time correctly`() {
        val source = ShortArray(8000) { if (it < 4000) 1000 else -1000 }
        val result = AudioMixer.resampleAndMix(source, 8000, 1, 44100, 2, 1f)
        assert(result[0] > 0)
        assert(result[22050 * 2] < 0)
    }
}
```

- [ ] **Step 2: Rodar e confirmar falha**

Run: `JAVA_HOME=/usr/lib/jvm/java-21-openjdk ./gradlew testDebugUnitTest --tests '*AudioMixerTest' --no-daemon`
Expected: FAIL.

- [ ] **Step 3: Implementar `AudioMixer`**

```kotlin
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
        val targetFrames = sourceFrames * targetSampleRate / sourceSampleRate
        val output = ShortArray(targetFrames * targetChannels)
        val ratio = sourceFrames.toFloat() / targetFrames.coerceAtLeast(1)
        for (frame in 0 until targetFrames) {
            val sourceFrame = (frame * ratio).toInt().coerceAtMost(sourceFrames - 1)
            var mono = 0
            for (channel in 0 until sourceChannels) {
                mono += source[sourceFrame * sourceChannels + channel].toInt()
            }
            mono /= sourceChannels
            val value = (mono * volume).toInt().coerceIn(-32768, 32767).toShort()
            for (channel in 0 until targetChannels) output[frame * targetChannels + channel] = value
        }
        return output
    }
}
```

- [ ] **Step 4: Implementar `AudioExporter`**

```kotlin
package com.fiik.EditFlows.io

import android.content.Context
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import com.fiik.EditFlows.audio.AudioMixer
import com.fiik.EditFlows.audio.AudioTrack
import com.fiik.EditFlows.audio.DecodedPcm
import com.fiik.EditFlows.audio.PcmDecoder
import java.io.IOException

data class AudioPacket(val data: ByteArray, val presentationTimeUs: Long)
data class PreparedAudio(val trackFormat: MediaFormat, val packets: List<AudioPacket>)

object AudioExporter {
    private const val SAMPLE_RATE = 44100
    private const val CHANNELS = 2
    private const val FRAMES_PER_BUFFER = 1024
    private const val BIT_RATE = 128_000

    fun prepare(context: Context, audio: AudioTrack, projectDurationMs: Long): PreparedAudio {
        val decoded: DecodedPcm = PcmDecoder.decode(context, android.net.Uri.parse(audio.uri))
        val from = (audio.trimStartMs * decoded.sampleRate / 1000L)
            .toInt().coerceIn(0, decoded.samples.size)
        val count = (audio.usedDurationMs * decoded.sampleRate / 1000L)
            .toInt().coerceAtMost(decoded.samples.size - from).coerceAtLeast(0)
        val segment = decoded.samples.copyOfRange(from, from + count)
        val mixed = AudioMixer.resampleAndMix(
            segment, decoded.sampleRate, decoded.channels, SAMPLE_RATE, CHANNELS, audio.volume
        )

        val offsetFrames = (audio.startMs * SAMPLE_RATE / 1000L).toInt()
        val totalFrames = (projectDurationMs * SAMPLE_RATE / 1000L).toInt()
        val timeline = ShortArray(totalFrames * CHANNELS)
        val copyFrames = mixed.size / CHANNELS
        for (frame in 0 until copyFrames) {
            val target = (offsetFrames + frame) * CHANNELS
            if (target + CHANNELS <= timeline.size) {
                timeline[target] = mixed[frame * CHANNELS]
                timeline[target + 1] = mixed[frame * CHANNELS + 1]
            }
        }
        return encode(timeline)
    }

    private fun encode(pcm: ShortArray): PreparedAudio {
        val format = MediaFormat.createAudioFormat(
            MediaFormat.MIMETYPE_AUDIO_AAC, SAMPLE_RATE, CHANNELS
        ).apply {
            setInteger(MediaFormat.KEY_BIT_RATE, BIT_RATE)
            setInteger(
                MediaFormat.KEY_AAC_PROFILE,
                MediaCodecInfo.CodecCapabilities.AACObjectLC
            )
        }
        val codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
        val packets = mutableListOf<AudioPacket>()
        try {
            codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            codec.start()
            val info = MediaCodec.BufferInfo()
            var frameIndex = 0
            var inputEos = false
            var outputEos = false
            var trackFormat: MediaFormat? = null

            while (!outputEos) {
                if (!inputEos) {
                    val index = codec.dequeueInputBuffer(10_000L)
                    if (index >= 0) {
                        val input = codec.getInputBuffer(index)
                            ?: throw IOException("Buffer AAC indisponível")
                        input.clear()
                        val frames = FRAMES_PER_BUFFER.coerceAtMost(
                            pcm.size / CHANNELS - frameIndex * FRAMES_PER_BUFFER
                        )
                        if (frames <= 0) {
                            codec.queueInputBuffer(
                                index, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM
                            )
                            inputEos = true
                        } else {
                            val shorts = ShortArray(frames * CHANNELS)
                            System.arraycopy(
                                pcm,
                                frameIndex * FRAMES_PER_BUFFER * CHANNELS,
                                shorts,
                                0,
                                shorts.size
                            )
                            input.asShortBuffer().put(shorts)
                            val pts = frameIndex * FRAMES_PER_BUFFER * 1_000_000L / SAMPLE_RATE
                            codec.queueInputBuffer(index, 0, shorts.size * 2, pts, 0)
                            frameIndex++
                        }
                    }
                }
                when (val index = codec.dequeueOutputBuffer(info, 10_000L)) {
                    MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> trackFormat = codec.outputFormat
                    MediaCodec.INFO_TRY_AGAIN_LATER -> Unit
                    else -> if (index >= 0) {
                        val output = codec.getOutputBuffer(index)
                            ?: throw IOException("Saída AAC indisponível")
                        if (info.size > 0) {
                            val bytes = ByteArray(info.size)
                            output.position(info.offset)
                            output.get(bytes)
                            packets += AudioPacket(bytes, info.presentationTimeUs)
                        }
                        codec.releaseOutputBuffer(index, false)
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) {
                            outputEos = true
                        }
                    }
                }
            }
            return PreparedAudio(
                trackFormat ?: throw IOException("Formato AAC não informado"),
                packets
            )
        } finally {
            try {
                codec.stop()
            } catch (_: Exception) {
            }
            codec.release()
        }
    }
}
```

- [ ] **Step 5: Rodar testes**

Run: `JAVA_HOME=/usr/lib/jvm/java-21-openjdk ./gradlew testDebugUnitTest --no-daemon`
Expected: PASS (todos).

---

### Task 5: Mixagem no MP4

**Files:**
- Modify: `app/src/main/java/com/fiik/EditFlows/io/VideoExporter.kt`
- Modify: `app/src/main/java/com/fiik/EditFlows/EditorViewModel.kt`
- Test: `app/src/androidTest/java/com/fiik/EditFlows/io/VideoExporterAudioTest.kt`

**Interfaces:**
- Consumes: `PreparedAudio`, `AudioPacket`, `AudioExporter.prepare` e o asset `test_tone.mp3` da Task 1.
- Produces: `VideoExporter.export(..., audio: PreparedAudio? = null)` com faixa AAC.

- [ ] **Step 1: Intercalar áudio no muxer**

Em `VideoExporter.export()`, adicionar parâmetro `audio: PreparedAudio? = null`.
Depois de criar `outputMuxer`, antes de `muxer.start()`:

```kotlin
            val audioTrackIndex = audio?.let { outputMuxer.addTrack(it.trackFormat) } ?: -1
            val audioIterator = audio?.packets?.iterator()
            var nextAudio: AudioPacket? = audioIterator?.let {
                if (it.hasNext()) it.next() else null
            }
```

Passar para `MuxerWriter(encoder, outputMuxer, audioTrackIndex, audioIterator, nextAudio)`.
Na classe `MuxerWriter`, acrescentar campos e método:

```kotlin
        private fun writeAudioUntil(videoPtsUs: Long) {
            while (hasStarted && nextAudio != null && nextAudio!!.presentationTimeUs <= videoPtsUs) {
                val packet = nextAudio!!
                val buffer = ByteBuffer.wrap(packet.data)
                val info = MediaCodec.BufferInfo()
                info.set(0, packet.data.size, packet.presentationTimeUs, 0)
                muxer.writeSampleData(audioTrackIndex, buffer, info)
                nextAudio = if (audioIterator?.hasNext() == true) audioIterator!!.next() else null
            }
        }

        private fun flushAudio() {
            while (hasStarted && nextAudio != null) writeAudioUntil(Long.MAX_VALUE)
        }
```

Chamar `writeAudioUntil(bufferInfo.presentationTimeUs)` antes de `muxer.writeSampleData(...)` do vídeo e `flushAudio()` depois de `writer.drain(true)`.

- [ ] **Step 2: Preparar áudio no ViewModel**

Em `startVideoExport()`:

```kotlin
        val audio = document.audio
        executeIo {
            try {
                val preparedAudio = if (audio == null) null else {
                    AudioExporter.prepare(getApplication(), audio, duration)
                }
                val uri = VideoExporter(getApplication()).export(
                    background = background,
                    layers = layers,
                    durationMs = duration,
                    options = options,
                    preparedAudio,
                    onProgress = { progress ->
                        mutableVideoState.postValue(VideoExportState.Running(progress))
                    },
                    isCancelled = { videoCancel.get() || Thread.currentThread().isInterrupted }
                )
                // ...
            } catch (_: VideoExportCancelledException) { /* ... */ }
              catch (_: OutOfMemoryError) { /* MEMORY */ }
              catch (error: Exception) { /* AUDIO/ENCODER */ }
        }
```

Adicionar `AUDIO` ao enum `VideoExportFailure`.

- [ ] **Step 3: Teste instrumentado**

```kotlin
@Test
fun exportsMp4WithAudioTrack() {
    val context = InstrumentationRegistry.getInstrumentation().targetContext
    val background = Bitmap.createBitmap(640, 360, Bitmap.Config.ARGB_8888)
    Canvas(background).drawColor(Color.rgb(20, 40, 80))
    val layer = TextLayer.create(1L, 640, 360).copy(text = "Som", endTimeMs = 1000L)
    val audio = AudioTrack(
        uri = Uri.parse("android.resource://${context.packageName}/${
            context.resources.getIdentifier("test_tone", "raw", context.packageName)
        }").toString(),
        name = "tom.mp3",
        startMs = 0L,
        trimStartMs = 0L,
        usedDurationMs = 1000L,
        sourceDurationMs = 1000L,
        volume = 1f
    )
    val prepared = AudioExporter.prepare(context, audio, 1000L)
    val uri = VideoExporter(context).export(
        background, listOf(layer), 1000L,
        VideoExportOptions(640, 360, 24, 1_200_000),
        audio = prepared
    )
    try {
        val retriever = MediaMetadataRetriever()
        retriever.setDataSource(context, uri)
        val hasAudio = retriever.extractMetadata(
            MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO
        )
        assertEquals("yes", hasAudio)
        retriever.release()
    } finally {
        context.contentResolver.delete(uri, null, null)
        background.recycle()
    }
}
```

- [ ] **Step 4: Rodar testes**

Run: `JAVA_HOME=/usr/lib/jvm/java-21-openjdk ./gradlew testDebugUnitTest lintDebug assembleDebug connectedDebugAndroidTest --no-daemon`
Expected: BUILD SUCCESSFUL.

---

### Task 6: UI de música, volume e verificação final

**Files:**
- Modify: `app/src/main/java/com/fiik/EditFlows/MainActivity.kt`
- Modify: `app/src/main/res/menu/keyframe_actions.xml` (ou criar `music_actions.xml`)
- Modify: `app/src/main/res/values/strings.xml`
- Modify: `docs/manual-verification.md`
- Test: `app/src/androidTest/java/com/fiik/EditFlows/ui/MusicFlowTest.kt`

**Interfaces:**
- Consumes: `AudioImporter`, `AudioPlayerController`, `Waveform`, `TimelineView.setAudio`.
- Produces: botão ♪ com adicionar/volume/remover e trilha visível na timeline.

- [ ] **Step 1: Criar `AudioImporter`**

```kotlin
class AudioImporter(private val context: Context) {
    data class Result(val track: AudioTrack, val peaks: List<Float>)

    fun import(uri: Uri): Result {
        val retriever = MediaMetadataRetriever()
        val durationMs: Long
        val name: String
        try {
            retriever.setDataSource(context, uri)
            durationMs = retriever.extractMetadata(
                MediaMetadataRetriever.METADATA_KEY_DURATION
            )?.toLongOrNull() ?: 0L
            name = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)
                ?: "Música"
        } finally {
            retriever.release()
        }
        if (durationMs <= 0L) throw IOException("Áudio inválido")
        val decoded = PcmDecoder.decode(context, uri)
        val peaks = Waveform.peaks(decoded.samples, 160)
        val duration = AudioTrack.MIN_CLIP_MS.coerceAtMost(durationMs)
        val track = AudioTrack(
            uri = uri.toString(),
            name = name,
            startMs = 0L,
            trimStartMs = 0L,
            usedDurationMs = duration,
            sourceDurationMs = durationMs,
            volume = 1f
        )
        return Result(track, peaks)
    }
}
```

- [ ] **Step 2: Strings e menu**

```xml
    <string name="music">Música</string>
    <string name="add_music">Adicionar música</string>
    <string name="music_volume">Volume da música</string>
    <string name="remove_music">Remover música</string>
    <string name="audio_import_error">Não foi possível abrir esse áudio.</string>
    <string name="audio_export_error">Falha ao processar o áudio do vídeo.</string>
```

`app/src/main/res/menu/music_actions.xml` com os três itens acima.

- [ ] **Step 3: Botão ♪ no cabeçalho da timeline**

Em `view_timeline.xml`, antes de `addTextButton`:

```xml
        <com.google.android.material.button.MaterialButton
            android:id="@+id/musicButton"
            style="@style/Widget.Material3.Button.TextButton"
            android:layout_width="36dp"
            android:layout_height="40dp"
            android:contentDescription="@string/music"
            android:insetLeft="0dp"
            android:insetRight="0dp"
            android:insetTop="0dp"
            android:insetBottom="0dp"
            android:minWidth="0dp"
            android:padding="0dp"
            android:text="♪"
            android:textSize="18sp" />
```

Em `MainActivity`: registrar `pickAudio = registerForActivityResult(OpenDocument())`; no clique de `musicButton`, abrir `PopupMenu` com `music_actions.xml`; tratar itens: launch (`audio/*`), volume (diálogo com `Slider` 0–100 chamando `viewModel.updateAudio { it.copy(volume = value) }` e `audioPlayer.setVolume`), remover (`viewModel.clearAudio()`).

- [ ] **Step 4: Ligar áudio ao estado**

Em `renderState()`:

```kotlin
        binding.timelinePanel.timelineView.setAudio(
            state.audio,
            audioPeaks
        )
```

`audioPeaks` é campo da Activity atualizado quando a importação termina e limpo quando `state.audio == null`.
Em `importImage()`, manter `audioPeaks` (a troca de imagem limpa o áudio via `resetImage`, então também limpar o campo quando `state.audio == null`).

Em `renderVideoState()`, mapear `VideoExportFailure.AUDIO` para `R.string.audio_export_error`.

- [ ] **Step 5: Teste de UI e build final**

```kotlin
// imports: android.net.Uri, android.view.View, androidx.test.core.app.ActivityScenario,
// androidx.test.ext.junit.runners.AndroidJUnit4, androidx.test.platform.app.InstrumentationRegistry,
// androidx.test.uiautomator.By/UiDevice/Until, com.fiik.EditFlows.MainActivity, R,
// org.junit.Assert.assertTrue, org.junit.Test, org.junit.runner.RunWith
@RunWith(AndroidJUnit4::class)
class MusicFlowTest {
    @Test
    fun showsMusicMenu() {
    val instrumentation = InstrumentationRegistry.getInstrumentation()
    val device = UiDevice.getInstance(instrumentation)
    val scenario = ActivityScenario.launch(MainActivity::class.java)
    try {
        scenario.onActivity { activity ->
            val ctx = instrumentation.context
            val id = ctx.resources.getIdentifier("test_image", "raw", ctx.packageName)
            activity.importImage(Uri.parse("android.resource://${ctx.packageName}/$id"))
        }
        assertTrue(device.wait(
            Until.hasObject(By.res("com.fiik.EditFlows:id/addTextButton").enabled(true)),
            15000
        ))
        scenario.onActivity { activity ->
            activity.findViewById<View>(R.id.musicButton).performClick()
        }
        assertTrue(device.wait(Until.hasObject(By.text("Adicionar música")), 4000))
        assertTrue(device.wait(Until.hasObject(By.text("Volume da música")), 4000))
    } finally {
        scenario.close()
    }
}
```

Run: `JAVA_HOME=/usr/lib/jvm/java-21-openjdk ./gradlew testDebugUnitTest lintDebug assembleDebug connectedDebugAndroidTest --no-daemon`
Run: `$ANDROID_HOME/platform-tools/adb -s ZF523HV8TN install -r app/build/outputs/apk/debug/app-debug.apk`
Run: `$ANDROID_HOME/platform-tools/adb -s ZF523HV8TN shell monkey -p com.fiik.EditFlows -c android.intent.category.LAUNCHER 1`
Expected: BUILD SUCCESSFUL, APK instalado e app aberto.
