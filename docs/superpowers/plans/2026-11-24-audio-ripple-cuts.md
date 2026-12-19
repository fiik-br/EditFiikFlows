# Cortes de Música e Ripple da Timeline Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Permitir vários cortes não destrutivos na música, selecionando o intervalo por arrasto no waveform e encaixando toda a timeline para a esquerda.

**Architecture:** `AudioTrack` passa a guardar segmentos conservados do MP3 original. Um ripple no `EditorDocument` remove o intervalo da faixa e reescreve textos, keyframes, efeitos, duração e playhead; a timeline usa coordenadas globais para mapear a seleção aos segmentos. Preview e exportação percorrem os mesmos segmentos, garantindo paridade entre som e MP4.

**Tech Stack:** Kotlin 1.9.22, Android SDK 36, minSdk 26, targetSdk 34, XML/ViewBinding, `MediaPlayer`, `MediaExtractor`, `MediaCodec`, `MediaMuxer`, JUnit 4, AndroidJUnit4.

**Spec:** `docs/superpowers/specs/2026-11-24-audio-ripple-cuts-design.md`

> **Status de execução (2026-11-24):** implementação concluída e validada no moto e7. Resultados reais em `docs/manual-verification.md`: 58 testes locais, 24 instrumentados, lint sem falhas, APK instalado e `MainActivity` resumida. As caixas abaixo registram o plano original e foram mantidas como checklist de referência, não como estado de execução.

## Global Constraints

- Package/namespace: `com.fiik.EditFlows`; não renomear.
- `minSdk 26`, `compileSdk 36`, `targetSdk 34`; Kotlin/JVM 17.
- Duração máxima do projeto: **3.600.000 ms (60 minutos)**.
- Corte mínimo: **100 ms**; duração mínima do projeto: **1.000 ms**.
- A seta do playhead é a prioridade 1 do `SnapEngine`.
- O MP3 original deve permanecer intacto.
- Sem novas dependências; sem WebView; sem serviços pagos.
- Projeto não é Git: **não executar commit, merge, worktree ou comandos Git destrutivos**.
- Build: `JAVA_HOME=/usr/lib/jvm/java-21-openjdk ./gradlew <tarefas> --no-daemon`.
- Dispositivo: `ZF523HV8TN` (moto e7, Android 10/API 29).

---

### Task 1: Modelo de segmentos de áudio e matemática pura

**Files:**
- Modify: `app/src/main/java/com/fiik/EditFlows/audio/AudioTrack.kt`
- Modify: `app/src/test/java/com/fiik/EditFlows/audio/AudioMathTest.kt`

**Interfaces:**
- Consumes: `sourceDurationMs`, coordenada global de timeline.
- Produces:
  - `data class AudioSegment(sourceStartMs: Long, durationMs: Long)`
  - `AudioTrack.durationMs: Long`
  - `AudioTrack.segmentIndexAt(timelineOffsetMs: Long): Int`
  - `AudioTrack.segmentTimelineStart(index: Int): Long`
  - `AudioTrack.sourcePositionAt(timelineOffsetMs: Long): Long?`
  - `AudioTrack.removeRange(startMs: Long, endMs: Long): AudioTrack`
  - `AudioTrack.trimStartTo(newStartMs: Long): AudioTrack`
  - `AudioTrack.trimEndTo(newEndMs: Long): AudioTrack`
  - `AudioTrack.moveTo(newStartMs: Long): AudioTrack`

- [ ] **Step 1: Escrever testes que falham**

Substituir o teste de clamp antigo por testes do novo modelo:

```kotlin
@Test
fun `middle cut keeps source ranges on both sides`() {
    val track = AudioTrack(
        uri = "content://audio/1",
        name = "música.mp3",
        startMs = 0L,
        segments = listOf(AudioSegment(0L, 10_000L)),
        sourceDurationMs = 10_000L,
        volume = 1f
    )

    val cut = track.removeRange(3_000L, 6_000L)

    assertEquals(
        listOf(AudioSegment(0L, 3_000L), AudioSegment(6_000L, 4_000L)),
        cut.segments
    )
    assertEquals(7_000L, cut.durationMs)
}

@Test
fun `source position maps compressed timeline to original file`() {
    val track = AudioTrack(
        "content://audio/1", "música.mp3", 1_000L,
        listOf(AudioSegment(0L, 3_000L), AudioSegment(6_000L, 4_000L)),
        10_000L, 1f
    )

    assertEquals(0L, track.sourcePositionAt(0L))
    assertEquals(2_000L, track.sourcePositionAt(2_000L))
    assertEquals(6_000L, track.sourcePositionAt(3_000L))
    assertEquals(8_000L, track.sourcePositionAt(5_000L))
    assertEquals(null, track.sourcePositionAt(7_000L))
}

@Test
fun `clamp trims tail to fit project and normalizes volume`() {
    val track = AudioTrack(
        "content://audio/1", "música.mp3", 9_000L,
        listOf(AudioSegment(0L, 10_000L)), 10_000L, 2f
    )

    val clamped = track.clamp(5_000L)

    assertEquals(4_900L, clamped.startMs)
    assertEquals(listOf(AudioSegment(0L, 100L)), clamped.segments)
    assertEquals(1f, clamped.volume, 0f)
}

@Test
fun `trim start can cross segment boundary and preserves right edge`() {
    val track = AudioTrack(
        "content://audio/1", "música.mp3", 0L,
        listOf(AudioSegment(0L, 2_000L), AudioSegment(5_000L, 2_000L)),
        10_000L, 1f
    )

    val trimmed = track.trimStartTo(3_000L)

    assertEquals(3_000L, trimmed.startMs)
    assertEquals(listOf(AudioSegment(5_000L, 2_000L)), trimmed.segments)
    assertEquals(7_000L, trimmed.startMs + trimmed.durationMs)
}
```

- [ ] **Step 2: Executar e confirmar a falha esperada**

Run:

```bash
JAVA_HOME=/usr/lib/jvm/java-21-openjdk ./gradlew testDebugUnitTest --tests '*AudioMathTest' --no-daemon
```

Expected: FAIL por `AudioSegment` inexistente e pelos campos antigos ainda presentes.

- [ ] **Step 3: Implementar `AudioSegment` e `AudioTrack`**

```kotlin
package com.fiik.EditFlows.audio

data class AudioSegment(
    val sourceStartMs: Long,
    val durationMs: Long
) {
    val sourceEndMs: Long get() = sourceStartMs + durationMs
}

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
        return copy(startMs = safeStart, segments = fitted, volume = volume.coerceIn(0f, 1f))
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

    fun trimEndTo(newEndMs: Long): AudioTrack {
        val requestedDuration = (newEndMs - startMs).coerceAtLeast(0L)
        if (requestedDuration >= durationMs) return this
        return copy(segments = fitDuration(segments, requestedDuration))
    }

    fun moveTo(newStartMs: Long): AudioTrack = copy(startMs = newStartMs)

    private fun fitDuration(source: List<AudioSegment>, targetMs: Long): List<AudioSegment> {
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
```

- [ ] **Step 4: Executar os testes e confirmar aprovação**

Run:

```bash
JAVA_HOME=/usr/lib/jvm/java-21-openjdk ./gradlew testDebugUnitTest --tests '*AudioMathTest' --no-daemon
```

Expected: PASS.

---

### Task 2: Ripple do documento e divisão de textos

**Files:**
- Modify: `app/src/main/java/com/fiik/EditFlows/model/EditorDocument.kt`
- Create: `app/src/test/java/com/fiik/EditFlows/model/EditorDocumentRippleTest.kt`

**Interfaces:**
- Consumes: `AudioTrack.removeRange`, `TextLayer`, `TextEffect`.
- Produces: `EditorDocument.rippleDelete(startMs: Long, endMs: Long): Boolean`.

- [ ] **Step 1: Escrever testes que falham**

```kotlin
package com.fiik.EditFlows.model

import com.fiik.EditFlows.audio.AudioSegment
import com.fiik.EditFlows.audio.AudioTrack
import com.fiik.EditFlows.effects.EffectType
import com.fiik.EditFlows.effects.TextEffect
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EditorDocumentRippleTest {
    private fun document(): EditorDocument = EditorDocument().apply { resetImage(1000, 500) }

    private fun documentWithAudio(): EditorDocument = document().apply {
        setAudio(
            AudioTrack(
                "content://audio/1", "música", 0L,
                listOf(AudioSegment(0L, 10_000L)), 10_000L, 1f
            )
        )
    }

    @Test
    fun `ripple shifts later layer and removes audio range`() {
        val doc = documentWithAudio()
        val layer = doc.addLayer()
        doc.update(layer.id) {
            it.copy(startTimeMs = 5_000L, endTimeMs = 8_000L)
        }

        assertTrue(doc.rippleDelete(2_000L, 4_000L))

        assertEquals(8_000L, doc.durationMs)
        assertEquals(3_000L, doc.layer(layer.id)?.startTimeMs)
        assertEquals(6_000L, doc.layer(layer.id)?.endTimeMs)
        assertEquals(
            listOf(AudioSegment(0L, 2_000L), AudioSegment(4_000L, 6_000L)),
            doc.audio?.segments
        )
    }

    @Test
    fun `ripple splits crossing layer and shifts its keyframes`() {
        val doc = documentWithAudio()
        val original = doc.addLayer()
        doc.update(original.id) {
            it.copy(
                startTimeMs = 1_000L,
                endTimeMs = 9_000L,
                keyframes = listOf(
                    LayerKeyframe(500L, 1f, 1f, 1f, 0f, 0f, 0f, 0f, 1f),
                    LayerKeyframe(3_000L, 2f, 2f, 1f, 0f, 0f, 0f, 0f, 1f),
                    LayerKeyframe(7_000L, 3f, 3f, 1f, 0f, 0f, 0f, 0f, 1f)
                )
            )
        }

        assertTrue(doc.rippleDelete(2_000L, 4_000L))

        val layers = doc.layers.sortedBy { it.startTimeMs }
        assertEquals(2, layers.size)
        assertEquals(original.id, layers[0].id)
        assertEquals(1_000L, layers[0].startTimeMs)
        assertEquals(2_000L, layers[0].endTimeMs)
        assertEquals(1, layers[0].keyframes.size)
        assertEquals(2_000L, layers[1].startTimeMs)
        assertEquals(7_000L, layers[1].endTimeMs)
        assertEquals(5_000L, layers[1].keyframes.single().timeMs)
    }

    @Test
    fun `ripple removes layer fully inside cut`() {
        val doc = documentWithAudio()
        val layer = doc.addLayer()
        doc.update(layer.id) {
            it.copy(startTimeMs = 2_500L, endTimeMs = 3_500L)
        }

        assertTrue(doc.rippleDelete(2_000L, 4_000L))

        assertTrue(doc.layers.isEmpty())
    }

    @Test
    fun `crossing effect is clipped and recreated on later part`() {
        val doc = documentWithAudio()
        val layer = doc.addLayer()
        doc.update(layer.id) {
            it.copy(
                startTimeMs = 1_000L,
                endTimeMs = 9_000L,
                effects = listOf(TextEffect(1L, EffectType.FADE_IN, 1_500L, 3_000L))
            )
        }

        assertTrue(doc.rippleDelete(2_000L, 4_000L))

        val layers = doc.layers.sortedBy { it.startTimeMs }
        assertEquals(500L, layers[0].effects.single().durationMs)
        assertEquals(2_000L, layers[1].effects.single().startMs)
        assertEquals(500L, layers[1].effects.single().durationMs)
    }

    @Test
    fun `invalid ripple does not modify document`() {
        val doc = documentWithAudio()
        val before = doc.durationMs
        assertFalse(doc.rippleDelete(500L, 500L))
        assertFalse(doc.rippleDelete(0L, before))
        assertEquals(before, doc.durationMs)
    }
}
```

- [ ] **Step 2: Executar e confirmar a falha esperada**

Run:

```bash
JAVA_HOME=/usr/lib/jvm/java-21-openjdk ./gradlew testDebugUnitTest --tests '*EditorDocumentRippleTest' --no-daemon
```

Expected: FAIL por `rippleDelete` inexistente.

- [ ] **Step 3: Implementar `rippleDelete` no `EditorDocument`**

Adicionar o método público e helpers privados no mesmo arquivo:

```kotlin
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
```

- [ ] **Step 4: Executar os testes e confirmar aprovação**

Run:

```bash
JAVA_HOME=/usr/lib/jvm/java-21-openjdk ./gradlew testDebugUnitTest --tests '*EditorDocumentRippleTest' --no-daemon
```

Expected: PASS.

---

### Task 3: Importação longa, ViewModel e integração do ripple

**Files:**
- Modify: `app/src/main/java/com/fiik/EditFlows/io/AudioImporter.kt`
- Modify: `app/src/main/java/com/fiik/EditFlows/model/EditorDocument.kt`
- Modify: `app/src/main/java/com/fiik/EditFlows/EditorViewModel.kt`
- Modify: `app/src/main/java/com/fiik/EditFlows/MainActivity.kt`
- Modify: `app/src/androidTest/java/com/fiik/EditFlows/audio/AudioPerformanceTest.kt`
- Modify: `app/src/androidTest/java/com/fiik/EditFlows/audio/AudioPlayerControllerTest.kt`
- Modify: `app/src/androidTest/java/com/fiik/EditFlows/io/VideoExporterAudioTest.kt`
- Test: `app/src/test/java/com/fiik/EditFlows/model/EditorDocumentRippleTest.kt`

**Interfaces:**
- Consumes: `AudioTrack.segments`, `EditorDocument.rippleDelete`.
- Produces:
  - `EditorDocument.setAudio(track)` expande a timeline.
  - `EditorViewModel.rippleDelete(startMs, endMs): Boolean` ajusta o playhead.

- [ ] **Step 1: Atualizar os testes existentes para o novo construtor**

Nos testes instrumentados, substituir:

```kotlin
trimStartMs = 0L,
usedDurationMs = 1000L,
```

por:

```kotlin
segments = listOf(AudioSegment(0L, 1000L)),
```

e adicionar `import com.fiik.EditFlows.audio.AudioSegment` quando necessário.

- [ ] **Step 2: Escrever o teste que falha para expansão da timeline**

Adicionar em `EditorDocumentRippleTest`:

```kotlin
@Test
fun `adding longer audio expands project duration`() {
    val doc = document()
    val track = AudioTrack(
        "content://audio/1", "música", 0L,
        listOf(AudioSegment(0L, 180_000L)), 180_000L, 1f
    )

    doc.setAudio(track)

    assertEquals(180_000L, doc.durationMs)
    assertEquals(180_000L, doc.audio?.durationMs)
}
```

Run:

```bash
JAVA_HOME=/usr/lib/jvm/java-21-openjdk ./gradlew testDebugUnitTest --tests '*EditorDocumentRippleTest' --no-daemon
```

Expected: FAIL porque `setAudio` ainda limita a faixa à duração anterior.

- [ ] **Step 3: Fazer `AudioImporter` criar o segmento completo**

Em `AudioImporter.import`:

```kotlin
val track = AudioTrack(
    uri = uri.toString(),
    name = title,
    startMs = 0L,
    segments = listOf(AudioSegment(0L, durationMs)),
    sourceDurationMs = durationMs,
    volume = 1f
)
```

- [ ] **Step 4: Expandir a duração em `EditorDocument.setAudio`**

```kotlin
fun setAudio(track: AudioTrack) {
    val available = track.clamp(MAX_DURATION_MS)
    val requiredDuration = available.startMs + available.durationMs
    durationMs = durationMs.coerceAtLeast(requiredDuration).coerceAtMost(MAX_DURATION_MS)
    audio = available.clamp(durationMs)
    mutableLayers.replaceAll { it.sanitized(imageWidth, imageHeight, durationMs) }
}
```

- [ ] **Step 5: Ajustar o playhead no ViewModel**

Adicionar:

```kotlin
fun rippleDelete(startMs: Long, endMs: Long): Boolean {
    if (!document.rippleDelete(startMs, endMs)) return false
    val cutDuration = endMs - startMs
    playheadMs = when {
        playheadMs >= endMs -> playheadMs - cutDuration
        playheadMs > startMs -> startMs
        else -> playheadMs
    }.coerceIn(0L, document.durationMs)
    publish()
    return true
}
```

- [ ] **Step 6: Atualizar chamadas de `AudioTrack` em `MainActivity`**

O callback da timeline passa a transportar a faixa inteira:

```kotlin
binding.timelinePanel.timelineView.onAudioChanged = { track ->
    viewModel.updateAudio { track }
}
```

- [ ] **Step 7: Executar testes unitários e de compilação**

Run:

```bash
JAVA_HOME=/usr/lib/jvm/java-21-openjdk ./gradlew testDebugUnitTest compileDebugAndroidTestKotlin --no-daemon
```

Expected: PASS/compilação concluída.

---

### Task 4: Seleção por arrasto, desenho do waveform e confirmação

**Files:**
- Modify: `app/src/main/java/com/fiik/EditFlows/ui/TimelineView.kt`
- Modify: `app/src/main/java/com/fiik/EditFlows/MainActivity.kt`
- Modify: `app/src/main/res/menu/music_actions.xml`
- Modify: `app/src/main/res/values/strings.xml`
- Modify: `app/src/androidTest/java/com/fiik/EditFlows/ui/AudioTimelineViewTest.kt`

**Interfaces:**
- Consumes: `AudioTrack.durationMs`, `AudioTrack.segments`, `SnapEngine`.
- Produces:
  - `TimelineView.beginAudioSelection()`
  - `TimelineView.clearAudioSelection()`
  - `TimelineView.onAudioRangeSelected: ((Long, Long) -> Unit)?`
  - `TimelineView.onAudioChanged: ((AudioTrack) -> Unit)?`

- [ ] **Step 1: Escrever o teste instrumentado que falha**

Adicionar em `AudioTimelineViewTest`:

```kotlin
@Test
fun selectionModeReportsDraggedAudioRange() {
    val context = InstrumentationRegistry.getInstrumentation().targetContext
    val view = TimelineView(context)
    val audio = AudioTrack(
        "content://a", "a.mp3", 0L,
        listOf(AudioSegment(0L, 5_000L)), 5_000L, 1f
    )
    view.setAudio(audio, listOf(0.2f, 0.8f, 0.5f))
    view.setContent(emptyList(), null, 0L, 5_000L)
    view.measure(
        View.MeasureSpec.makeMeasureSpec(900, View.MeasureSpec.EXACTLY),
        View.MeasureSpec.makeMeasureSpec(220, View.MeasureSpec.EXACTLY)
    )
    view.layout(0, 0, view.measuredWidth, view.measuredHeight)

    var selectedStart = -1L
    var selectedEnd = -1L
    view.onAudioRangeSelected = { start, end ->
        selectedStart = start
        selectedEnd = end
    }
    view.beginAudioSelection()
    val density = context.resources.displayMetrics.density
    val y = 28f * density + 19f * density
    val startX = view.timeToPixel(1_000L)
    val endX = view.timeToPixel(2_500L)
    view.onTouchEvent(MotionEvent.obtain(0, 0, MotionEvent.ACTION_DOWN, startX, y, 0))
    view.onTouchEvent(MotionEvent.obtain(0, 20, MotionEvent.ACTION_MOVE, endX, y, 0))
    view.onTouchEvent(MotionEvent.obtain(0, 40, MotionEvent.ACTION_UP, endX, y, 0))

    assertEquals(1_000L, selectedStart)
    assertEquals(2_500L, selectedEnd)
}
```

- [ ] **Step 2: Executar e confirmar a falha esperada**

Run:

```bash
JAVA_HOME=/usr/lib/jvm/java-21-openjdk ./gradlew connectedDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=com.fiik.EditFlows.ui.AudioTimelineViewTest --no-daemon
```

Expected: FAIL por `beginAudioSelection`/`onAudioRangeSelected` inexistentes.

- [ ] **Step 3: Implementar o modo de seleção na `TimelineView`**

Adicionar ao callback e estado:

```kotlin
var onAudioRangeSelected: ((Long, Long) -> Unit)? = null
private var selectingAudio = false
private var audioSelectionAnchorMs = 0L
private var audioSelectionStartMs = 0L
private var audioSelectionEndMs = 0L
```

Adicionar:

```kotlin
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
```

Adicionar `AUDIO_SELECT` ao enum `Mode`. No bloco da faixa de áudio em `handleDown`, antes dos modos de mover/aparar:

```kotlin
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
```

Adicionar o caso em `handleMove`:

```kotlin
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
```

Adicionar o caso em `handleUp`:

```kotlin
Mode.AUDIO_SELECT -> {
    val start = minOf(audioSelectionStartMs, audioSelectionEndMs)
    val end = maxOf(audioSelectionStartMs, audioSelectionEndMs)
    if (end - start >= AudioTrack.MIN_CLIP_MS) {
        onAudioRangeSelected?.invoke(start, end)
    }
    selectingAudio = false
}
```

- [ ] **Step 4: Desenhar a seleção**

Em `onDraw`, depois de `drawAudio`, desenhar:

```kotlin
private fun drawAudioSelection(canvas: Canvas) {
    if (audioSelectionEndMs <= audioSelectionStartMs) return
    val left = timeToPixel(audioSelectionStartMs)
    val right = timeToPixel(audioSelectionEndMs)
    val top = rulerHeight
    val bottom = top + audioRowHeight
    val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0x556EE7FF
    }
    val border = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF6EE7FF.toInt()
        strokeWidth = 2f * density
    }
    canvas.drawRect(left, top, right, bottom, fill)
    canvas.drawLine(left, top, left, bottom, border)
    canvas.drawLine(right, top, right, bottom, border)
}
```

- [ ] **Step 5: Desenhar os segmentos do waveform**

Substituir o desenho de picos contíguos por uma chamada:

```kotlin
drawAudioSegments(canvas, track, left, right, innerTop, innerHeight)
```

Adicionar o helper:

```kotlin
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
```

- [ ] **Step 6: Adaptar mover e aparar a faixa ao novo modelo**

No `TimelineView`, substituir os callbacks antigos:

```kotlin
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
    val newStart = applySnap(pixelToTime(event.x))
        .coerceIn(track.startMs, track.startMs + track.durationMs - AudioTrack.MIN_CLIP_MS)
    onAudioChanged?.invoke(track.trimStartTo(newStart))
}
Mode.AUDIO_TRIM_END -> {
    if (!moved) return
    val track = audio ?: return
    val newEnd = applySnap(pixelToTime(event.x))
        .coerceIn(track.startMs + AudioTrack.MIN_CLIP_MS, track.startMs + track.durationMs)
    onAudioChanged?.invoke(track.trimEndTo(newEnd))
}
```

Remover os campos `audioTrimMs` e `audioUsedMs`. A borda esquerda mantém a borda direita fixa; a borda direita encurta a faixa.

- [ ] **Step 7: Adicionar a ação de menu e o diálogo de confirmação**

Em `music_actions.xml`:

```xml
<item
    android:id="@+id/actionCutAudio"
    android:title="@string/cut_audio" />
```

Em `strings.xml`:

```xml
<string name="cut_audio">Cortar trecho</string>
<string name="cut_audio_hint">Arraste sobre a música para selecionar o trecho.</string>
<string name="cut_audio_title">Cortar trecho da música?</string>
<string name="cut_audio_summary">%1$s – %2$s (%3$s). Todo o conteúdo depois do corte será encaixado para a esquerda.</string>
<string name="cut_audio_confirm">Cortar e encaixar</string>
<string name="cut_audio_invalid">Selecione pelo menos 100 ms.</string>
```

No `PopupMenu`, habilitar `actionCutAudio` apenas quando houver áudio. A ação chama `timelineView.beginAudioSelection()` e exibe o Snackbar com `cut_audio_hint`.

`onAudioRangeSelected` abre `AlertDialog`:

```kotlin
private fun confirmAudioCut(startMs: Long, endMs: Long) {
    if (endMs - startMs < AudioTrack.MIN_CLIP_MS) {
        Snackbar.make(binding.root, R.string.cut_audio_invalid, Snackbar.LENGTH_SHORT).show()
        return
    }
    AlertDialog.Builder(this)
        .setTitle(R.string.cut_audio_title)
        .setMessage(
            getString(
                R.string.cut_audio_summary,
                TimeFormat.clock(startMs),
                TimeFormat.clock(endMs),
                TimeFormat.clock(endMs - startMs)
            )
        )
        .setNegativeButton(R.string.cancel, null)
        .setPositiveButton(R.string.cut_audio_confirm) { _, _ ->
            pausePlayback()
            if (!viewModel.rippleDelete(startMs, endMs)) {
                Snackbar.make(binding.root, R.string.cut_audio_invalid, Snackbar.LENGTH_SHORT).show()
            }
        }
        .show()
}
```

- [ ] **Step 8: Executar o teste instrumentado**

Run:

```bash
JAVA_HOME=/usr/lib/jvm/java-21-openjdk ./gradlew connectedDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=com.fiik.EditFlows.ui.AudioTimelineViewTest --no-daemon
```

Expected: PASS.

---

### Task 5: Reprodução segmentada no preview

**Files:**
- Modify: `app/src/main/java/com/fiik/EditFlows/audio/AudioPlayerController.kt`
- Modify: `app/src/main/java/com/fiik/EditFlows/MainActivity.kt`
- Modify: `app/src/androidTest/java/com/fiik/EditFlows/audio/AudioPlayerControllerTest.kt`

**Interfaces:**
- Consumes: `AudioTrack.segments`, `AudioTrack.sourcePositionAt`.
- Produces: reprodução contínua pelos segmentos, sem alterar a API pública existente.

- [ ] **Step 1: Escrever teste instrumentado que falha**

Adicionar ao `AudioPlayerControllerTest`:

```kotlin
@Test
fun preparedControllerAcceptsTrackWithTwoSegments() {
    val instrumentation = InstrumentationRegistry.getInstrumentation()
    val context = instrumentation.targetContext
    val id = instrumentation.context.resources.getIdentifier(
        "test_tone", "raw", instrumentation.context.packageName
    )
    val file = File(context.filesDir, "segmented_tone.mp3")
    FileOutputStream(file).use {
        it.write(instrumentation.context.resources.openRawResource(id).readBytes())
    }
    val track = AudioTrack(
        Uri.fromFile(file).toString(), "tom.mp3", 0L,
        listOf(AudioSegment(0L, 500L), AudioSegment(500L, 500L)),
        1_000L, 1f
    )

    val controller = AudioPlayerController(context)
    controller.prepare(track)
    controller.startAt(600L)
    SystemClock.sleep(100L)
    controller.pause()
    controller.release()
    assertTrue(true)
}
```

- [ ] **Step 2: Executar e confirmar a falha esperada**

Run:

```bash
JAVA_HOME=/usr/lib/jvm/java-21-openjdk ./gradlew connectedDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=com.fiik.EditFlows.audio.AudioPlayerControllerTest --no-daemon
```

Expected: FAIL por construtor/antiga chamada `trimStartMs`.

- [ ] **Step 3: Implementar a troca de segmentos no `AudioPlayerController`**

Substituir a implementação por uma classe com um único `MediaPlayer` e troca agendada entre segmentos:

```kotlin
package com.fiik.EditFlows.audio

import android.content.Context
import android.media.MediaPlayer
import android.net.Uri
import android.os.Handler
import android.os.Looper

class AudioPlayerController(private val context: Context) {
    private val handler = Handler(Looper.getMainLooper())
    private val advanceRunnable = Runnable { advanceToNextSegment() }
    private var player: MediaPlayer? = null
    private var prepared = false
    private var pendingStartAt: Long? = null
    private var track: AudioTrack? = null
    private var currentSegmentIndex = -1

    var onError: (() -> Unit)? = null

    fun prepare(audio: AudioTrack) {
        release()
        track = audio
        val mediaPlayer = MediaPlayer()
        try {
            mediaPlayer.setDataSource(context, Uri.parse(audio.uri))
            mediaPlayer.setVolume(audio.volume, audio.volume)
            mediaPlayer.setOnPreparedListener {
                prepared = true
                pendingStartAt?.let { startAt(it) }
                pendingStartAt = null
            }
            mediaPlayer.setOnErrorListener { _, _, _ ->
                onError?.invoke()
                true
            }
            mediaPlayer.prepareAsync()
            player = mediaPlayer
        } catch (_: Exception) {
            try {
                mediaPlayer.release()
            } catch (_: Exception) {
            }
            player = null
            track = null
            onError?.invoke()
        }
    }

    fun startAt(playheadMs: Long) {
        val current = track ?: return
        val offset = playheadMs - current.startMs
        if (offset < 0L || offset >= current.durationMs) {
            pause()
            return
        }
        if (!prepared) {
            pendingStartAt = playheadMs
            return
        }
        val index = current.segmentIndexAt(offset)
        val sourcePosition = current.sourcePositionAt(offset) ?: return
        currentSegmentIndex = index
        val segmentStart = current.segmentTimelineStart(index)
        handler.removeCallbacks(advanceRunnable)
        try {
            player?.seekTo(sourcePosition.toInt())
            player?.start()
        } catch (_: IllegalStateException) {
            onError?.invoke()
            return
        }
        val remainingMs = current.segments[index].durationMs - (offset - segmentStart)
        handler.postDelayed(advanceRunnable, remainingMs.coerceAtLeast(0L))
    }

    private fun advanceToNextSegment() {
        val current = track ?: return
        val next = currentSegmentIndex + 1
        if (next >= current.segments.size) {
            pause()
            return
        }
        startAt(current.startMs + current.segmentTimelineStart(next))
    }

    fun pause() {
        handler.removeCallbacks(advanceRunnable)
        try {
            player?.pause()
        } catch (_: IllegalStateException) {
        }
    }

    fun stop() {
        handler.removeCallbacks(advanceRunnable)
        try {
            player?.stop()
        } catch (_: IllegalStateException) {
        }
    }

    fun setVolume(volume: Float) {
        val safe = volume.coerceIn(0f, 1f)
        try {
            player?.setVolume(safe, safe)
        } catch (_: IllegalStateException) {
        }
        track = track?.copy(volume = safe)
    }

    fun release() {
        handler.removeCallbacks(advanceRunnable)
        try {
            player?.release()
        } catch (_: Exception) {
        }
        player = null
        prepared = false
        pendingStartAt = null
        track = null
        currentSegmentIndex = -1
    }
}
```

- [ ] **Step 4: Sincronizar seeks durante o playback**

No callback de seek da `MainActivity`:

```kotlin
binding.timelinePanel.timelineView.onSeek = { time ->
    viewModel.setPlayhead(time)
    if (playing) audioPlayer.startAt(time)
}
```

Adicionar no `MainActivity`:

```kotlin
private var displayedAudioUri: String? = null
private var displayedAudioStart: Long? = null
private var displayedAudioSegments: List<AudioSegment>? = null
```

After criar o controller, registrar o erro sem bloquear a edição:

```kotlin
audioPlayer.onError = {
    Snackbar.make(binding.root, R.string.audio_playback_error, Snackbar.LENGTH_SHORT).show()
}
```

Adicionar a string:

```xml
<string name="audio_playback_error">Não foi possível reproduzir a música neste trecho.</string>
```

No `renderState`, repreparar somente quando URI, segmentos ou início mudarem:

```kotlin
val playbackChanged = audio == null ||
    displayedAudioUri != audio.uri ||
    displayedAudioStart != audio.startMs ||
    displayedAudioSegments != audio.segments
if (playbackChanged) {
    displayedAudioUri = audio?.uri
    displayedAudioStart = audio?.startMs
    displayedAudioSegments = audio?.segments
    if (audio != null) audioPlayer.prepare(audio) else audioPlayer.release()
}
```

- [ ] **Step 5: Executar os testes instrumentados de áudio**

Run:

```bash
JAVA_HOME=/usr/lib/jvm/java-21-openjdk ./gradlew connectedDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=com.fiik.EditFlows.audio.AudioPlayerControllerTest --no-daemon
```

Expected: PASS.

---

### Task 6: Decodificação por intervalo e exportação AAC segmentada

**Files:**
- Modify: `app/src/main/java/com/fiik/EditFlows/audio/PcmDecoder.kt`
- Modify: `app/src/main/java/com/fiik/EditFlows/io/AudioExporter.kt`
- Modify: `app/src/androidTest/java/com/fiik/EditFlows/io/VideoExporterAudioTest.kt`
- Create: `app/src/androidTest/java/com/fiik/EditFlows/audio/PcmDecoderRangeTest.kt`

**Interfaces:**
- Consumes: `AudioTrack.segments`.
- Produces: `PcmDecoder.decode(context, uri, startMs, endMs)` que devolve somente o intervalo; `AudioExporter.prepare` com áudio segmentado.

- [ ] **Step 1: Escrever teste instrumentado que falha**

Criar `PcmDecoderRangeTest`:

```kotlin
@RunWith(AndroidJUnit4::class)
class PcmDecoderRangeTest {
    @Test
    fun rangeDecodeDoesNotApplyTrimTwice() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val id = instrumentation.context.resources.getIdentifier(
            "test_tone", "raw", instrumentation.context.packageName
        )
        val file = File(context.filesDir, "range_tone.mp3")
        FileOutputStream(file).use {
            it.write(instrumentation.context.resources.openRawResource(id).readBytes())
        }
        val uri = Uri.fromFile(file)

        val decoded = PcmDecoder.decode(context, uri, 200L, 600L)

        assertTrue(decoded.samples.isNotEmpty())
        val expectedFrames = decoded.sampleRate / 5
        assertTrue(
            "Frames: ${decoded.samples.size / decoded.channels}, expected near $expectedFrames",
            kotlin.math.abs(decoded.samples.size / decoded.channels - expectedFrames) < 100
        )
    }
}
```

- [ ] **Step 2: Executar e confirmar a falha esperada**

Run:

```bash
JAVA_HOME=/usr/lib/jvm/java-21-openjdk ./gradlew connectedDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=com.fiik.EditFlows.audio.PcmDecoderRangeTest --no-daemon
```

Expected: FAIL porque a implementação atual decodifica o arquivo inteiro e só depois recorta.

- [ ] **Step 3: Implementar a decodificação por faixa em `PcmDecoder`**

Reunir os laços de decode em um helper interno:

```kotlin
fun decode(context: Context, uri: Uri): DecodedPcm =
    decodeInternal(context, uri, 0L, Long.MAX_VALUE / 1000L)

fun decode(context: Context, uri: Uri, startMs: Long, endMs: Long): DecodedPcm {
    require(endMs > startMs)
    return decodeInternal(context, uri, startMs, endMs)
}

private fun decodeInternal(
    context: Context,
    uri: Uri,
    startMs: Long,
    endMs: Long
): DecodedPcm {
    val extractor = MediaExtractor()
    var codec: MediaCodec? = null
    try {
        val (trackIndex, format, mime) = selectAudioTrack(extractor, context, uri)
        extractor.selectTrack(trackIndex)
        val startUs = startMs * 1000L
        val limitedEnd = endMs < Long.MAX_VALUE / 1000L
        val endUs = endMs * 1000L
        if (startUs > 0L) {
            extractor.seekTo(startUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
        }

        codec = MediaCodec.createDecoderByType(mime)
        codec.configure(format, null, null, 0)
        codec.start()

        var collected = ShortArray(4096)
        var count = 0
        var sampleRate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
        var channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
        val info = MediaCodec.BufferInfo()
        var inputEos = false
        var outputEos = false

        while (!outputEos) {
            if (!inputEos) {
                val inputIndex = codec.dequeueInputBuffer(10_000L)
                if (inputIndex >= 0) {
                    val input = codec.getInputBuffer(inputIndex)
                        ?: throw IOException("Buffer de entrada indisponível")
                    val size = extractor.readSampleData(input, 0)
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
                    val presentationUs = info.presentationTimeUs
                    if (info.size > 0) {
                        buffer.position(info.offset)
                        buffer.limit(info.offset + info.size)
                        buffer.order(ByteOrder.nativeOrder())
                        val shorts = buffer.asShortBuffer()
                        val basePosition = shorts.position()
                        val totalFrames = shorts.remaining() / channels
                        var firstFrame = 0
                        var frameCount = totalFrames
                        if (presentationUs < startUs) {
                            firstFrame = (
                                (startUs - presentationUs) * sampleRate / 1_000_000L
                                ).toInt().coerceIn(0, totalFrames)
                        }
                        if (limitedEnd && presentationUs < endUs) {
                            val framesBeforeEnd = (
                                (endUs - presentationUs) * sampleRate / 1_000_000L
                                ).toInt().coerceAtLeast(0)
                            frameCount = frameCount.coerceAtMost(framesBeforeEnd)
                        } else if (limitedEnd && presentationUs >= endUs) {
                            frameCount = 0
                        }
                        val sampleCount = (frameCount - firstFrame)
                            .coerceAtLeast(0) * channels
                        if (sampleCount > 0) {
                            shorts.position(basePosition + firstFrame * channels)
                            val chunk = ShortArray(sampleCount)
                            shorts.get(chunk)
                            if (count + chunk.size > collected.size) {
                                collected = collected.copyOf(
                                    maxOf(collected.size * 2, count + chunk.size)
                                )
                            }
                            System.arraycopy(chunk, 0, collected, count, chunk.size)
                            count += chunk.size
                        }
                    }
                    codec.releaseOutputBuffer(outputIndex, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) {
                        outputEos = true
                    }
                    if (limitedEnd && presentationUs >= endUs) {
                        outputEos = true
                    }
                }
            }
        }
        return DecodedPcm(collected.copyOf(count), sampleRate, channels)
    } finally {
        release(codec, extractor)
    }
}
```

- [ ] **Step 4: Reescrever a montagem do áudio em `AudioExporter.prepare`**

```kotlin
val timelineFrames = (projectDurationMs * SAMPLE_RATE / 1000L).toInt()
val timeline = ShortArray(timelineFrames * CHANNELS)
var elapsedTrackMs = 0L

audio.segments.forEach { segment ->
    val decoded = PcmDecoder.decode(
        context,
        Uri.parse(audio.uri),
        segment.sourceStartMs,
        segment.sourceEndMs
    )
    val mixed = AudioMixer.resampleAndMix(
        decoded.samples,
        decoded.sampleRate,
        decoded.channels,
        SAMPLE_RATE,
        CHANNELS,
        audio.volume
    )
    val offsetFrames = ((audio.startMs + elapsedTrackMs) * SAMPLE_RATE / 1000L).toInt()
    val availableFrames = mixed.size / CHANNELS
    for (frame in 0 until availableFrames) {
        val target = (offsetFrames + frame) * CHANNELS
        if (target + CHANNELS <= timeline.size) {
            timeline[target] = mixed[frame * CHANNELS]
            timeline[target + 1] = mixed[frame * CHANNELS + 1]
        }
    }
    elapsedTrackMs += segment.durationMs
}
return encode(timeline)
```

Remover completamente o segundo recorte por `trimStartMs`.

- [ ] **Step 5: Atualizar o teste de exportação segmentada**

No `VideoExporterAudioTest`, usar dois segmentos que totalizem 1.000 ms:

```kotlin
val audio = AudioTrack(
    uri = Uri.fromFile(audioFile).toString(),
    name = "tom.mp3",
    startMs = 0L,
    segments = listOf(AudioSegment(0L, 500L), AudioSegment(500L, 500L)),
    sourceDurationMs = 1_000L,
    volume = 1f
)
```

- [ ] **Step 6: Executar os testes de PCM e exportação**

Run:

```bash
JAVA_HOME=/usr/lib/jvm/java-21-openjdk ./gradlew connectedDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=com.fiik.EditFlows.audio.PcmDecoderRangeTest --no-daemon
```

Run:

```bash
JAVA_HOME=/usr/lib/jvm/java-21-openjdk ./gradlew connectedDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=com.fiik.EditFlows.io.VideoExporterAudioTest --no-daemon
```

Expected: PASS em ambos.

---

### Task 7: Atualização dos testes antigos e integração completa

**Files:**
- Modify: `app/src/test/java/com/fiik/EditFlows/audio/AudioMathTest.kt`
- Modify: `app/src/androidTest/java/com/fiik/EditFlows/audio/AudioPerformanceTest.kt`
- Modify: `app/src/androidTest/java/com/fiik/EditFlows/audio/AudioPlayerControllerTest.kt`
- Modify: `app/src/androidTest/java/com/fiik/EditFlows/io/VideoExporterAudioTest.kt`
- Modify: `app/src/androidTest/java/com/fiik/EditFlows/ui/AudioTimelineViewTest.kt`
- Modify: `app/src/main/java/com/fiik/EditFlows/MainActivity.kt`

**Interfaces:**
- Consumes: todos os modelos e callbacks dos Tasks 1–6.
- Produces: aplicação compilando sem os campos antigos `trimStartMs`/`usedDurationMs`.

- [ ] **Step 1: Buscar usages antigos**

Run:

```bash
rg -n "trimStartMs|usedDurationMs|onAudioChanged" app/src
```

Expected: nenhuma referência de produção aos campos removidos; apenas.Callbacks atualizados.

- [ ] **Step 2: Corrigir todos os usos restantes**

Atualizar construtores para `segments = listOf(AudioSegment(0L, duraçãoDaFaixa))` e o callback para `onAudioChanged: ((AudioTrack) -> Unit)?`.

- [ ] **Step 3: Adicionar teste de integração do ripple no ViewModel**

Adicionar em `EditorDocumentRippleTest` ou em um teste do ViewModel existente:

```kotlin
@Test
fun `ripple delete adjusts playhead`() {
    val doc = document()
    doc.setAudio(AudioTrack("audio", "música", 0L, listOf(AudioSegment(0L, 5_000L)), 5_000L, 1f))
    doc.setDuration(5_000L)
    assertTrue(doc.rippleDelete(1_000L, 2_000L))
    assertEquals(4_000L, doc.durationMs)
}
```

O ajuste fino do playhead é validado pela regra do `EditorViewModel.rippleDelete` em Task 3.

- [ ] **Step 4: Compilar todos os conjuntos de teste**

Run:

```bash
JAVA_HOME=/usr/lib/jvm/java-21-openjdk ./gradlew testDebugUnitTest compileDebugAndroidTestKotlin --no-daemon
```

Expected: PASS/compilação concluída.

---

### Task 8: Documentação, verificação final e instalação

**Files:**
- Modify: `docs/manual-verification.md`
- Modify: `docs/superpowers/plans/2026-11-24-audio-ripple-cuts.md` (marcar caixas executadas)

**Interfaces:**
- Consumes: resultados reais das Tasks 1–7.
- Produces: APK verificado e documentação honesta.

- [ ] **Step 1: Executar a suíte completa**

Run:

```bash
JAVA_HOME=/usr/lib/jvm/java-21-openjdk ./gradlew testDebugUnitTest lintDebug assembleDebug connectedDebugAndroidTest --no-daemon
```

Expected: `BUILD SUCCESSFUL`, sem falhas de lint, unitários ou instrumentados.

- [ ] **Step 2: Contar os testes executados**

```bash
python3 - <<'PY'
import glob
import xml.etree.ElementTree as ET

def count(pattern):
    tests = failures = errors = 0
    for path in glob.glob(pattern):
        root = ET.parse(path).getroot()
        tests += int(root.attrib.get("tests", 0))
        failures += int(root.attrib.get("failures", 0))
        errors += int(root.attrib.get("errors", 0))
    return tests, failures, errors

print("unit", count("app/build/test-results/testDebugUnitTest/TEST-*.xml"))
print("android", count("app/build/outputs/androidTest-results/connected/**/*.xml"))
PY
```

Registrar os números reais, sem estimativas.

- [ ] **Step 3: Atualizar `docs/manual-verification.md`**

Marcar como verificados somente os pontos cobertos por teste real:

- importação de música longa expande a timeline;
- seleção por arrasto;
- vários cortes acumulativos;
- ripple de texto, keyframe, efeito e duração;
- divisão de texto sobreposto;
- exportação com segmentos e faixa AAC.

Manter como não verificado se não houver audição humana: sincronização perceptual de MP3 VBR e microlacuna na emenda do preview.

- [ ] **Step 4: Instalar e abrir no moto e7**

Run:

```bash
$ANDROID_HOME/platform-tools/adb -s ZF523HV8TN install -r app/build/outputs/apk/debug/app-debug.apk
$ANDROID_HOME/platform-tools/adb -s ZF523HV8TN shell monkey -p com.fiik.EditFlows -c android.intent.category.LAUNCHER 1
```

Expected: instalação com `Success` e `MainActivity` resumed.

- [ ] **Step 5: Conferir o APK final**

```bash
ls -lh app/build/outputs/apk/debug/app-debug.apk
```

Expected: APK debug gerado após `assembleDebug`.

- [ ] **Step 6: Marcar o plano concluído**

Atualizar as caixas `[ ]` deste plano para `[x]` depois de cada verificação correspondente. Não criar commit, porque o diretório não é um repositório Git.
