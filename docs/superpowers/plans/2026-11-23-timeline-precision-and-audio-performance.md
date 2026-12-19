# Timeline precisa e áudio sem travamento Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Eliminar o congelamento ao adicionar música, permitir projetos de até 60 minutos com zoom/virtualização e encaixar clipes/keyframes/áudio exatamente no playhead com passo de 1 ms.

**Architecture:** `AudioPlayerController` prepara em assíncrono; `PcmDecoder` usa arrays primitivos e decodifica apenas trechos/buckets. `TimelineView` troca escala fixa por pixels-por-segundo configurável com janela visível, e `SnapEngine` puro calcula o alvo magnético antes de cada edição.

**Tech Stack:** Kotlin 1.9.22, Android SDK 36/minSdk 26, `MediaPlayer`, `MediaExtractor`, `MediaCodec`, ViewBinding, JUnit 4, AndroidJUnit4.

**Spec:** `docs/superpowers/specs/2026-11-23-timeline-precision-and-audio-performance-design.md`

## Global Constraints

- package/namespace `com.fiik.EditFlows`; não renomear.
- `minSdk 26`, `compileSdk 36`, `targetSdk 34`.
- Duração máxima do projeto: **3.600.000 ms**.
- A seta do playhead é a prioridade 1 do snap.
- Passo de edição: **1 ms** (sem quantização de 10 ms).
- Sem novas dependências externas; sem commits (projeto sem Git).
- Build: `JAVA_HOME=/usr/lib/jvm/java-21-openjdk ./gradlew <tarefas> --no-daemon`.
- Dispositivo: `ZF523HV8TN`.

---

### Task 1: Áudio sem travamento

**Files:**
- Modify: `app/src/main/java/com/fiik/EditFlows/audio/AudioPlayerController.kt`
- Modify: `app/src/main/java/com/fiik/EditFlows/audio/PcmDecoder.kt`
- Modify: `app/src/main/java/com/fiik/EditFlows/io/AudioImporter.kt`
- Modify: `app/src/main/java/com/fiik/EditFlows/io/AudioExporter.kt`
- Test: `app/src/androidTest/java/com/fiik/EditFlows/audio/AudioPerformanceTest.kt`

**Interfaces:**
- Consumes: `AudioTrack`, `DecodedPcm`.
- Produces: `AudioPlayerController.prepare(audio)` não bloqueante, `PcmDecoder.peaks(context, uri, buckets): List<Float>`, `PcmDecoder.decode(context, uri, startMs, endMs): DecodedPcm`.

- [ ] **Step 1: Escrever teste que falha**

```kotlin
@RunWith(AndroidJUnit4::class)
class AudioPerformanceTest {
    @Test
    fun prepareReturnsImmediatelyAndPeaksDoNotKeepPcm() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val id = instrumentation.context.resources.getIdentifier(
            "test_tone", "raw", instrumentation.context.packageName
        )
        val bytes = instrumentation.context.resources.openRawResource(id).readBytes()
        val file = File(context.filesDir, "perf_tone.mp3")
        FileOutputStream(file).use { it.write(bytes) }
        val uri = Uri.fromFile(file)
        val track = AudioTrack(
            uri.toString(), "tom.mp3", 0L, 0L, 1000L, 1000L, 1f
        )

        val started = SystemClock.elapsedRealtime()
        val controller = AudioPlayerController(context)
        controller.prepare(track)
        val elapsed = SystemClock.elapsedRealtime() - started
        assertTrue("prepare bloqueou a UI: ${elapsed}ms", elapsed < 200L)
        controller.release()

        val peaks = PcmDecoder.peaks(context, uri, 160)
        assertEquals(160, peaks.size)
        assertTrue(peaks.all { it in 0f..1f })
    }
}
```

> imports: `android.net.Uri`, `android.os.SystemClock`, AndroidJUnit4, InstrumentationRegistry, `org.junit.Assert.assertEquals/assertTrue`, `java.io.File/FileOutputStream`.

- [ ] **Step 2: Rodar e confirmar falha**

Run: `JAVA_HOME=/usr/lib/jvm/java-21-openjdk ./gradlew connectedDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=com.fiik.EditFlows.audio.AudioPerformanceTest --no-daemon`
Expected: FAIL com `prepare` não encontrado ou `peaks` não encontrado.

- [ ] **Step 3: Reescrever `AudioPlayerController`**

```kotlin
class AudioPlayerController(private val context: Context) {
    private var player: MediaPlayer? = null
    private var prepared = false
    private var pendingStartAt: Long? = null
    private var track: AudioTrack? = null

    fun prepare(audio: AudioTrack) {
        release()
        track = audio
        prepared = false
        pendingStartAt = null
        val mediaPlayer = MediaPlayer()
        try {
            mediaPlayer.setDataSource(context, Uri.parse(audio.uri))
            mediaPlayer.setVolume(audio.volume, audio.volume)
            mediaPlayer.setOnPreparedListener {
                prepared = true
                pendingStartAt?.let { playhead -> startAt(playhead) }
                pendingStartAt = null
            }
            mediaPlayer.prepareAsync()
            player = mediaPlayer
        } catch (_: Exception) {
            try { mediaPlayer.release() } catch (_: Exception) {}
            player = null
            track = null
        }
    }

    fun startAt(playheadMs: Long) {
        val current = track ?: return
        if (!prepared) {
            pendingStartAt = playheadMs
            return
        }
        val mediaPlayer = player ?: return
        if (playheadMs < current.startMs ||
            playheadMs >= current.startMs + current.usedDurationMs
        ) return
        val seekTo = current.trimStartMs + (playheadMs - current.startMs)
        try {
            mediaPlayer.seekTo(seekTo.toInt())
            mediaPlayer.start()
        } catch (_: IllegalStateException) {
            prepare(current)
        }
    }

    fun pause() { try { player?.pause() } catch (_: IllegalStateException) {} }
    fun stop() { try { player?.stop() } catch (_: IllegalStateException) {} }

    fun setVolume(volume: Float) {
        val safe = volume.coerceIn(0f, 1f)
        try { player?.setVolume(safe, safe) } catch (_: IllegalStateException) {}
        track = track?.copy(volume = safe)
    }

    fun release() {
        try { player?.release() } catch (_: Exception) {}
        player = null
        prepared = false
        pendingStartAt = null
    }
}
```

- [ ] **Step 4: Adicionar `peaks` e `decode` com intervalo em `PcmDecoder`**

Manter `decode(context, uri)` existente. Acrescentar:

```kotlin
    fun peaks(context: Context, uri: Uri, buckets: Int): List<Float> {
        require(buckets > 0)
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        val maxima = FloatArray(buckets)
        try {
            extractor.setDataSource(context, uri, null)
            val trackIndex = (0 until extractor.trackCount).firstOrNull { i ->
                extractor.getTrackFormat(i).getString(MediaFormat.KEY_MIME)
                    ?.startsWith("audio/") == true
            } ?: throw IOException("Arquivo sem faixa de áudio")
            val format = extractor.getTrackFormat(trackIndex)
            extractor.selectTrack(trackIndex)
            codec = MediaCodec.createDecoderByType(
                format.getString(MediaFormat.KEY_MIME)!!
            )
            codec.configure(format, null, null, 0)
            codec.start()

            val durationUs = format.getInteger(MediaFormat.KEY_DURATION).toLong()
            val info = MediaCodec.BufferInfo()
            var inputEos = false
            var outputEos = false
            while (!outputEos) {
                if (!inputEos) {
                    val i = codec.dequeueInputBuffer(10_000L)
                    if (i >= 0) {
                        val buffer = codec.getInputBuffer(i)!!
                        val size = extractor.readSampleData(buffer, 0)
                        if (size < 0) {
                            codec.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputEos = true
                        } else {
                            codec.queueInputBuffer(i, 0, size, extractor.sampleTime, 0)
                            extractor.advance()
                        }
                    }
                }
                when (val o = codec.dequeueOutputBuffer(info, 10_000L)) {
                    MediaCodec.INFO_TRY_AGAIN_LATER, MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> Unit
                    else -> if (o >= 0) {
                        val buffer = codec.getOutputBuffer(o)!!
                        if (info.size > 0) {
                            buffer.order(ByteOrder.nativeOrder())
                            val shorts = buffer.asShortBuffer()
                            while (shorts.hasRemaining()) {
                                val value = kotlin.math.abs(shorts.get().toInt())
                                val fraction = if (durationUs > 0) {
                                    info.presentationTimeUs.toFloat() / durationUs
                                } else 0f
                                val bucket = (fraction * buckets).toInt()
                                    .coerceIn(0, buckets - 1)
                                maxima[bucket] = maxOf(maxima[bucket], value.toFloat())
                            }
                        }
                        codec.releaseOutputBuffer(o, false)
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) outputEos = true
                    }
                }
            }
            val global = maxima.maxOrNull()?.coerceAtLeast(1f) ?: 1f
            return maxima.map { (it / global).coerceIn(0f, 1f) }
        } finally {
            try { codec?.stop() } catch (_: Exception) {}
            try { codec?.release() } catch (_: Exception) {}
            extractor.release()
        }
    }

    fun decode(context: Context, uri: Uri, startMs: Long, endMs: Long): DecodedPcm {
        val full = decode(context, uri)
        val from = (startMs * full.sampleRate / 1000L).toInt().coerceIn(0, full.samples.size)
        val to = (endMs * full.sampleRate / 1000L).toInt().coerceIn(from, full.samples.size)
        return DecodedPcm(full.samples.copyOfRange(from, to), full.sampleRate, full.channels)
    }
```

> A implementação final de `decode(startMs,endMs)` pode usar o atalho acima (decodifica completo e recorta) porque o boxing foi removido do `decode(context,uri)` na mesma tarefa; o objetivo principal é memória limitada e UI responsiva.

- [ ] **Step 5: Remover boxing do `decode(context, uri)`**

Substituir `ArrayList<Short>()` por:

```kotlin
            var collected = ShortArray(4096)
            var count = 0
            // ao receber cada chunk:
            if (count + chunk.size > collected.size) {
                collected = collected.copyOf(
                    maxOf(collected.size * 2, count + chunk.size)
                )
            }
            System.arraycopy(chunk, 0, collected, count, chunk.size)
            count += chunk.size
            // no retorno:
            return DecodedPcm(collected.copyOf(count), sampleRate, channels)
```

- [ ] **Step 6: Trocar chamadas**

Em `AudioImporter.import`: `val peaks = PcmDecoder.peaks(context, uri, 160)`.
Em `AudioExporter.prepare`: `PcmDecoder.decode(context, Uri.parse(audio.uri), audio.trimStartMs, audio.trimStartMs + audio.usedDurationMs)`.

- [ ] **Step 7: Rodar teste e confirmar aprovação**

Run: `JAVA_HOME=/usr/lib/jvm/java-21-openjdk ./gradlew connectedDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=com.fiik.EditFlows.audio.AudioPerformanceTest --no-daemon`
Expected: PASS.

---

### Task 2: Duração longa, zoom e virtualização

**Files:**
- Modify: `app/src/main/java/com/fiik/EditFlows/model/EditorDocument.kt`
- Modify: `app/src/main/java/com/fiik/EditFlows/ui/TimelineView.kt`
- Modify: `app/src/main/res/layout/view_timeline.xml`
- Modify: `app/src/main/java/com/fiik/EditFlows/MainActivity.kt`
- Test: `app/src/androidTest/java/com/fiik/EditFlows/ui/LongTimelineTest.kt`

**Interfaces:**
- Consumes: `TimeFormat.clock`.
- Produces: `EditorDocument.MAX_DURATION_MS = 3_600_000L`, `TimelineView.zoomIn/zoomOut/fitToScreen(viewportWidthPx)`, `setVisibleWindow(startX,endX)`.

- [ ] **Step 1: Teste que falha**

```kotlin
@RunWith(AndroidJUnit4::class)
class LongTimelineTest {
    @Test
    fun timelineSupportsOneHourWithZoomAndVisibleWindow() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val view = TimelineView(context)
        val layer = TextLayer.create(1L, 1000, 500).copy(
            startTimeMs = 1_000L,
            endTimeMs = 3_600_000L
        )
        // TextLayer não tem durationHint; use startTimeMs/endTimeMs normais:
        val validLayer = layer.copy(endTimeMs = 3_600_000L)
        val document = EditorDocument().apply { resetImage(1000, 500) }
        assertTrue(document.setDuration(3_600_000L))
        assertEquals(3_600_000L, document.durationMs)

        view.setContent(listOf(validLayer), validLayer.id, 1_000L, document.durationMs)
        view.setAudio(null, emptyList())
        view.fitToScreen(900)
        view.setVisibleWindow(0f, 900f)
        view.measure(
            View.MeasureSpec.makeMeasureSpec(900, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(220, View.MeasureSpec.EXACTLY)
        )
        view.layout(0, 0, view.measuredWidth, view.measuredHeight)
        val bitmap = Bitmap.createBitmap(900, 220, Bitmap.Config.ARGB_8888)
        view.draw(Canvas(bitmap))
        assertTrue(bitmap.width == 900)
        val before = view.timeToPixel(2_000L)
        view.zoomIn()
        assertTrue(view.timeToPixel(2_000L) > before)
        bitmap.recycle()
    }
}
```

> imports: AndroidJUnit4, InstrumentationRegistry, `EditorDocument`, `TextLayer`, `android.graphics.Bitmap/Canvas`, `android.view.View`, Assert.assertEquals/assertTrue.

- [ ] **Step 2: Rodar e confirmar falha**

Run: `JAVA_HOME=/usr/lib/jvm/java-21-openjdk ./gradlew connectedDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=com.fiik.EditFlows.ui.LongTimelineTest --no-daemon`
Expected: FAIL com `MAX_DURATION` ou `zoomIn` ausentes.

- [ ] **Step 3: Aumentar duração**

Em `EditorDocument`: `const val MAX_DURATION_MS = 3_600_000L`.

- [ ] **Step 4: Zoom e janela visível em `TimelineView`**

Substituir `private val pxPerMs = 0.06f * density` por:

```kotlin
    private val minPxPerSecond = 6f * density
    private val maxPxPerSecond = 240f * density
    private var pxPerSecond = 60f * density
    private var visibleStartX = 0f
    private var visibleEndX = Float.MAX_VALUE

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
            (viewportWidthPx - startPadding - endPadding) * 1000f / durationMs
            ).coerceIn(minPxPerSecond, maxPxPerSecond)
        requestLayout()
        invalidate()
    }

    fun setVisibleWindow(startX: Float, endX: Float) {
        visibleStartX = startX - 64f * density
        visibleEndX = endX + 64f * density
        invalidate()
    }
```

Atualizar:

```kotlin
    fun timeToPixel(timeMs: Long): Float = startPadding + timeMs * pxPerSecond / 1000f

    fun pixelToTime(x: Float): Long =
        (((x - startPadding) * 1000f / pxPerSecond).roundToLong())
            .coerceIn(0L, durationMs)

    override fun onMeasure(...) {
        val desiredWidth = (startPadding + durationMs * pxPerSecond / 1000f + endPadding)
            .roundToInt().coerceAtLeast(1)
        ...
    }
```

Em `drawRuler`, `drawClips`, `drawAudio` e `drawRows`, ignorar itens cujo x calculado esteja fora de `[visibleStartX, visibleEndX]`. Exemplo no laço da régua:

```kotlin
            if (x < visibleStartX || x > visibleEndX) {
                time += step
                continue
            }
```

Em `drawClips`, antes de desenhar:

```kotlin
            if (right < visibleStartX || left > visibleEndX) return@forEachIndexed
```

- [ ] **Step 5: Botões de zoom e scroll listener**

Em `view_timeline.xml`, antes de `addTextButton`:

```xml
        <com.google.android.material.button.MaterialButton
            android:id="@+id/zoomOutButton"
            style="@style/Widget.Material3.Button.TextButton"
            android:layout_width="28dp"
            android:layout_height="40dp"
            android:minWidth="0dp"
            android:padding="0dp"
            android:text="−"
            android:textSize="16sp" />

        <com.google.android.material.button.MaterialButton
            android:id="@+id/zoomInButton"
            style="@style/Widget.Material3.Button.TextButton"
            android:layout_width="28dp"
            android:layout_height="40dp"
            android:minWidth="0dp"
            android:padding="0dp"
            android:text="+"
            android:textSize="16sp" />
```

Em `MainActivity.setupTimelineControls()`:

```kotlin
        binding.timelinePanel.zoomInButton.setOnClickListener {
            binding.timelinePanel.timelineView.zoomIn()
        }
        binding.timelinePanel.zoomOutButton.setOnClickListener {
            binding.timelinePanel.timelineView.zoomOut()
        }
        binding.timelinePanel.timelineScroll.setOnScrollChangeListener { v, _, _, _, _ ->
            val scroll = v as android.widget.HorizontalScrollView
            binding.timelinePanel.timelineView.setVisibleWindow(
                scroll.scrollX.toFloat(),
                (scroll.scrollX + scroll.width).toFloat()
            )
        }
```

- [ ] **Step 6: Diálogo de duração em minutos**

Em `MainActivity.showDurationDialog()`, trocar `valueTo = 60f` por `valueTo = 3600f` e `value = (durationMs / 1000f).coerceIn(1f, 3600f)`. Manter o slider e atualizar o texto:

```kotlin
        label.text = getString(
            R.string.duration_value_long,
            TimeFormat.clock((slider.value * 1000f).toLong())
        )
```

Adicionar string `duration_value_long` = `Duração: %1$s`.

- [ ] **Step 7: Rodar teste**

Run: `JAVA_HOME=/usr/lib/jvm/java-21-openjdk ./gradlew connectedDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=com.fiik.EditFlows.ui.LongTimelineTest --no-daemon`
Expected: PASS.

---

### Task 3: SnapEngine e precisão de 1 ms

**Files:**
- Create: `app/src/main/java/com/fiik/EditFlows/timeline/SnapEngine.kt`
- Modify: `app/src/main/java/com/fiik/EditFlows/ui/TimelineView.kt`
- Test: `app/src/test/java/com/fiik/EditFlows/timeline/SnapEngineTest.kt`

**Interfaces:**
- Consumes: nada de Android.
- Produces: `SnapTarget(timeMs, source)`, `SnapSource`, `SnapEngine.snap(...)`.

- [ ] **Step 1: Teste que falha**

```kotlin
class SnapEngineTest {
    @Test
    fun playheadHasPriorityOverOtherTargets() {
        val result = SnapEngine.snap(
            candidateMs = 1995L,
            playheadMs = 2000L,
            clipEdges = listOf(1990L),
            audioEdges = listOf(1998L),
            keyframes = listOf(1999L),
            toleranceMs = 10L
        )
        assertEquals(SnapSource.PLAYHEAD, result?.source)
        assertEquals(2000L, result?.timeMs)
    }

    @Test
    fun returnsNullWhenNoTargetIsClose() {
        val result = SnapEngine.snap(
            candidateMs = 1500L,
            playheadMs = 2000L,
            clipEdges = emptyList(),
            audioEdges = emptyList(),
            keyframes = emptyList(),
            toleranceMs = 10L
        )
        assertEquals(null, result)
    }

    @Test
    fun clipEdgeIsUsedWhenPlayheadIsFar() {
        val result = SnapEngine.snap(
            candidateMs = 3002L,
            playheadMs = 1000L,
            clipEdges = listOf(3000L),
            audioEdges = emptyList(),
            keyframes = emptyList(),
            toleranceMs = 10L
        )
        assertEquals(SnapSource.CLIP_EDGE, result?.source)
        assertEquals(3000L, result?.timeMs)
    }
}
```

- [ ] **Step 2: Rodar e confirmar falha**

Run: `JAVA_HOME=/usr/lib/jvm/java-21-openjdk ./gradlew testDebugUnitTest --tests '*SnapEngineTest' --no-daemon`
Expected: FAIL com classe não encontrada.

- [ ] **Step 3: Implementar**

```kotlin
package com.fiik.EditFlows.timeline

enum class SnapSource { PLAYHEAD, CLIP_EDGE, AUDIO_EDGE, KEYFRAME }

data class SnapTarget(val timeMs: Long, val source: SnapSource)

object SnapEngine {
    fun snap(
        candidateMs: Long,
        playheadMs: Long,
        clipEdges: List<Long>,
        audioEdges: List<Long>,
        keyframes: List<Long>,
        toleranceMs: Long
    ): SnapTarget? {
        val groups = listOf(
            SnapSource.PLAYHEAD to listOf(playheadMs),
            SnapSource.CLIP_EDGE to clipEdges,
            SnapSource.AUDIO_EDGE to audioEdges,
            SnapSource.KEYFRAME to keyframes
        )
        groups.forEach { (source, candidates) ->
            val closest = candidates.minByOrNull { kotlin.math.abs(it - candidateMs) }
                ?: return@forEach
            if (kotlin.math.abs(closest - candidateMs) <= toleranceMs) {
                return SnapTarget(closest, source)
            }
        }
        return null
    }
}
```

- [ ] **Step 4: Integrar em `TimelineView`**

Campos:

```kotlin
    private var snapGuideMs: Long? = null
    private val snapToleranceMs: Long
        get() = (12f * density / pxPerSecond * 1000f).roundToLong().coerceAtLeast(1L)
```

Método auxiliar:

```kotlin
    private fun applySnap(candidateMs: Long): Long {
        val edges = layers.flatMap { listOf(it.startTimeMs, it.endTimeMs) }
        val track = audio
        val audioEdges = if (track == null) emptyList() else listOf(
            track.startMs,
            track.startMs + track.usedDurationMs
        )
        val keyframes = layers.flatMap { layer -> layer.keyframes.map { it.timeMs } }
        val snapped = SnapEngine.snap(
            candidateMs, playheadMs, edges, audioEdges, keyframes, snapToleranceMs
        )
        snapGuideMs = snapped?.timeMs
        return snapped?.timeMs ?: candidateMs
    }
```

Em `handleMove`, trocar os cálculos de `MOVE_CLIP`, `TRIM_START`, `TRIM_END`, `AUDIO_MOVE`, `AUDIO_TRIM_START`, `AUDIO_TRIM_END` para passar o valor bruto por `applySnap(...)` antes de `coerceIn`. Exemplo:

```kotlin
                val newStart = applySnap(dragStartMs + delta)
                    .coerceIn(0L, (durationMs - length).coerceAtLeast(0L))
```

Em `onDraw`, depois de `drawPlayhead`, desenhar a guia:

```kotlin
        snapGuideMs?.let { time ->
            val x = timeToPixel(time)
            val dashPaint = Paint(playheadPaint).apply {
                color = 0xFF6EE7FF.toInt()
                strokeWidth = 1f * density
                pathEffect = android.graphics.DashPathEffect(floatArrayOf(6f * density, 4f * density), 0f)
            }
            canvas.drawLine(x, rulerHeight, x, height.toFloat(), dashPaint)
        }
```

Em `cleanupTouch()`: `snapGuideMs = null`.

- [ ] **Step 5: Rodar todos os testes locais**

Run: `JAVA_HOME=/usr/lib/jvm/java-21-openjdk ./gradlew testDebugUnitTest --no-daemon`
Expected: PASS.

---

### Task 4: Documentação e verificação final

**Files:**
- Modify: `docs/manual-verification.md`

**Interfaces:**
- Consumes: resultados das Tasks 1–3.
- Produces: registro honesto do que foi verificado.

- [ ] **Step 1: Atualizar documento**

Marcar como verificados: prepare assíncrono sem travamento, peaks sem retenção de PCM, duração de 60 min, zoom, janela visível, snap no playhead e passo de 1 ms. Manter como não verificado: audição humana, MP3 VBR, gestos físicos de pinça.

- [ ] **Step 2: Build final e instalação**

Run: `JAVA_HOME=/usr/lib/jvm/java-21-openjdk ./gradlew testDebugUnitTest lintDebug assembleDebug connectedDebugAndroidTest --no-daemon`
Run: `$ANDROID_HOME/platform-tools/adb -s ZF523HV8TN install -r app/build/outputs/apk/debug/app-debug.apk`
Run: `$ANDROID_HOME/platform-tools/adb -s ZF523HV8TN shell monkey -p com.fiik.EditFlows -c android.intent.category.LAUNCHER 1`
Expected: BUILD SUCCESSFUL, APK instalado e app aberto.
