# Efeitos de Texto Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Adicionar efeitos de texto com início/duração configuráveis (digitação, aparecer, fade, deslizar, zoom/pop, quicada), aplicados de forma idêntica em preview, imagem e vídeo.

**Architecture:** Um `EffectResolver` puro calcula, para cada instante, texto visível e multiplicadores de opacidade/posição/escala. Ele é aplicado pelo `TextRenderer` depois da interpolação de keyframes, então `EditorView`, `ImageExporter` e `VideoExporter` herdam o comportamento sem duplicação. A UI usa uma nova aba que edita uma lista de `TextEffect` na camada.

**Tech Stack:** Kotlin 1.9.22, Android SDK 36/minSdk 26, XML + ViewBinding, JUnit 4, AndroidJUnit4.

**Spec:** `docs/superpowers/specs/2026-11-23-text-effects-and-audio-design.md`

## Global Constraints

- package/namespace `com.fiik.EditFlows`; não renomear.
- `minSdk 26`, `compileSdk 36`, `targetSdk 34`.
- Sem WebView, sem dependências externas novas, sem serviços pagos.
- Comando de build: `JAVA_HOME=/usr/lib/jvm/java-21-openjdk ./gradlew <tarefas> --no-daemon`.
- Dispositivo de teste: serial `ZF523HV8TN` (moto e7, API 29).
- Não fazer commits (o projeto não é repositório Git).
- Efeitos nunca alteram o texto base nem os keyframes da camada.

---

### Task 1: Modelo de efeitos e sanitização

**Files:**
- Create: `app/src/main/java/com/fiik/EditFlows/effects/TextEffect.kt`
- Modify: `app/src/main/java/com/fiik/EditFlows/model/TextLayer.kt`
- Modify: `app/src/main/java/com/fiik/EditFlows/model/EditorDocument.kt`
- Test: `app/src/test/java/com/fiik/EditFlows/effects/EffectModelTest.kt`

**Interfaces:**
- Consumes: `TextLayer` atual (`sanitized`, `keyframes`, `startTimeMs`, `endTimeMs`).
- Produces: `EffectType`, `TextEffect(id, type, startMs, durationMs, enabled)`, `TextLayer.effects: List<TextEffect>`, `EditorDocument.addEffect`, `removeEffect`, `updateEffect`.

- [ ] **Step 1: Escrever testes que falham**

```kotlin
package com.fiik.EditFlows.effects

import com.fiik.EditFlows.model.EditorDocument
import com.fiik.EditFlows.model.TextLayer
import org.junit.Assert.assertEquals
import org.junit.Test

class EffectModelTest {
    @Test
    fun `sanitize clamps effect inside clip`() {
        val effect = TextEffect(1L, EffectType.TYPEWRITER, 9000L, 9000L)
        val layer = TextLayer.create(1L, 1000, 500)
            .copy(effects = listOf(effect))
            .sanitized(1000, 500, 5000L)

        assertEquals(4900L, layer.effects.single().startMs)
        assertEquals(100L, layer.effects.single().durationMs)
    }

    @Test
    fun `duplicate copies effects with new layer id`() {
        val document = EditorDocument().apply {
            resetImage(1000, 500)
            addLayer()
            addEffect(1L, EffectType.FADE_IN, 1000L, 1000L)
        }
        val copy = document.duplicate(1L)!!

        assertEquals(1, copy.effects.size)
        assertEquals(EffectType.FADE_IN, copy.effects.first().type)
        assertEquals(1000L, copy.effects.first().durationMs)
    }

    @Test
    fun `updateEffect replaces only the chosen id`() {
        val document = EditorDocument().apply { resetImage(1000, 500); addLayer() }
        document.addEffect(1L, EffectType.TYPEWRITER, 0L, 1000L)
        document.addEffect(1L, EffectType.BOUNCE, 2000L, 500L)
        val first = document.layer(1L)!!.effects.first()

        document.updateEffect(1L, first.id) { it.copy(durationMs = 1500L) }
        val effects = document.layer(1L)!!.effects

        assertEquals(1500L, effects.first { it.id == first.id }.durationMs)
        assertEquals(500L, effects.last().durationMs)
    }
}
```

- [ ] **Step 2: Rodar o teste e confirmar falha de compilação**

Run: `JAVA_HOME=/usr/lib/jvm/java-21-openjdk ./gradlew testDebugUnitTest --tests '*EffectModelTest' --no-daemon`
Expected: FAIL com símbolos `EffectType`/`TextEffect` não encontrados.

- [ ] **Step 3: Criar o modelo**

```kotlin
package com.fiik.EditFlows.effects

enum class EffectType {
    TYPEWRITER, APPEAR, FADE_IN, FADE_OUT, SLIDE_IN, ZOOM_POP, BOUNCE
}

data class TextEffect(
    val id: Long,
    val type: EffectType,
    val startMs: Long,
    val durationMs: Long,
    val enabled: Boolean = true
)
```

- [ ] **Step 4: Integrar em `TextLayer`**

Adicionar `import com.fiik.EditFlows.effects.TextEffect` e o campo:

```kotlin
    val effects: List<TextEffect> = emptyList(),
```

Dentro de `sanitized()`, depois do cálculo de `safeStart`/`safeEnd`, incluir:

```kotlin
        val maxStart = (safeEnd - TextLayer.MIN_EFFECT_MS).coerceAtLeast(safeStart)
        val cleanEffects = effects.map { effect ->
            val start = effect.startMs.coerceIn(safeStart, maxStart)
            effect.copy(
                startMs = start,
                durationMs = effect.durationMs.coerceIn(
                    TextLayer.MIN_EFFECT_MS,
                    (safeEnd - start).coerceAtLeast(TextLayer.MIN_EFFECT_MS)
                )
            )
        }
```

e adicionar `effects = cleanEffects` no `copy(...)` final de `sanitized()`.
No `companion object`, adicionar `const val MIN_EFFECT_MS = 100L`.

- [ ] **Step 5: Integrar em `EditorDocument`**

Adicionar import de `EffectType`/`TextEffect` e:

```kotlin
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
```

Em `duplicate()`, acrescentar ao `copy(...)`: `effects = source.effects.toList()`.

- [ ] **Step 6: Rodar o teste e confirmar aprovação**

Run: `JAVA_HOME=/usr/lib/jvm/java-21-openjdk ./gradlew testDebugUnitTest --tests '*EffectModelTest' --no-daemon`
Expected: PASS (3 testes).

- [ ] **Step 7: Rodar todos os testes locais**

Run: `JAVA_HOME=/usr/lib/jvm/java-21-openjdk ./gradlew testDebugUnitTest --no-daemon`
Expected: PASS.

---

### Task 2: Motor de efeitos

**Files:**
- Create: `app/src/main/java/com/fiik/EditFlows/effects/EffectResolver.kt`
- Test: `app/src/test/java/com/fiik/EditFlows/effects/EffectResolverTest.kt`

**Interfaces:**
- Consumes: `TextLayer`, `TextEffect`, `EffectType`, `TextLayer.MIN_EFFECT_MS`.
- Produces: `EffectFrame(text, opacityMultiplier, xOffsetPx, yOffsetPx, scaleMultiplier)` e `EffectResolver.resolve(layer, timeMs, imageUnitPx): EffectFrame`.

- [ ] **Step 1: Escrever testes que falham**

```kotlin
package com.fiik.EditFlows.effects

import com.fiik.EditFlows.model.TextLayer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.roundToInt

class EffectResolverTest {
    private fun layerWith(vararg effects: TextEffect) = TextLayer.create(1L, 1000, 500)
        .copy(text = "ABCDE", effects = effects.toList())

    @Test
    fun `typewriter reveals characters and hides cursor at the end`() {
        val effect = TextEffect(1L, EffectType.TYPEWRITER, 1000L, 1000L)
        val layer = layerWith(effect)

        assertEquals("▌", EffectResolver.resolve(layer, 1000L, 500f).text)
        assertEquals("AB", EffectResolver.resolve(layer, 1400L, 500f).text.removeSuffix("▌"))
        assertEquals("ABCDE", EffectResolver.resolve(layer, 2000L, 500f).text)
    }

    @Test
    fun `typewriter outside effect time is empty before and complete after`() {
        val effect = TextEffect(1L, EffectType.TYPEWRITER, 1000L, 1000L)
        val layer = layerWith(effect)
        assertEquals(0, EffectResolver.resolve(layer, 999L, 500f).text.length)
        assertEquals("ABCDE", EffectResolver.resolve(layer, 5000L, 500f).text)
    }

    @Test
    fun `fade in and fade out compose multiplicatively`() {
        val layer = layerWith(
            TextEffect(1L, EffectType.FADE_IN, 0L, 1000L),
            TextEffect(2L, EffectType.FADE_OUT, 1000L, 1000L)
        )
        assertEquals(0.5f, EffectResolver.resolve(layer, 500L, 500f).opacityMultiplier, 0.01f)
        assertEquals(1f, EffectResolver.resolve(layer, 1000L, 500f).opacityMultiplier, 0.01f)
        assertEquals(0.5f, EffectResolver.resolve(layer, 1500L, 500f).opacityMultiplier, 0.01f)
        assertEquals(0f, EffectResolver.resolve(layer, 2000L, 500f).opacityMultiplier, 0.01f)
    }

    @Test
    fun `appear keeps text hidden until start`() {
        val layer = layerWith(TextEffect(1L, EffectType.APPEAR, 2000L, 500L))
        assertEquals(0f, EffectResolver.resolve(layer, 1999L, 500f).opacityMultiplier, 0f)
        assertEquals(1f, EffectResolver.resolve(layer, 2000L, 500f).opacityMultiplier, 0f)
    }

    @Test
    fun `slide zoom and bounce return to neutral after the effect`() {
        val layer = layerWith(
            TextEffect(1L, EffectType.SLIDE_IN, 0L, 1000L),
            TextEffect(2L, EffectType.ZOOM_POP, 0L, 1000L),
            TextEffect(3L, EffectType.BOUNCE, 0L, 1000L)
        )
        val middle = EffectResolver.resolve(layer, 500L, 500f)
        assertTrue(middle.xOffsetPx < 0f)
        assertTrue(middle.scaleMultiplier > 0.6f)
        val end = EffectResolver.resolve(layer, 1000L, 500f)
        assertEquals(0f, end.xOffsetPx, 0.001f)
        assertEquals(0f, end.yOffsetPx, 0.001f)
        assertEquals(1f, end.scaleMultiplier, 0.001f)
    }

    @Test
    fun `last typewriter wins and disabled effects are ignored`() {
        val layer = layerWith(
            TextEffect(1L, EffectType.TYPEWRITER, 0L, 1000L),
            TextEffect(2L, EffectType.TYPEWRITER, 0L, 1000L, enabled = false)
        )
        assertEquals("AB", EffectResolver.resolve(layer, 400L, 500f).text.removeSuffix("▌"))
    }
}
```

- [ ] **Step 2: Rodar o teste e confirmar falha**

Run: `JAVA_HOME=/usr/lib/jvm/java-21-openjdk ./gradlew testDebugUnitTest --tests '*EffectResolverTest' --no-daemon`
Expected: FAIL com `EffectResolver` não encontrado.

- [ ] **Step 3: Implementar o resolvedor**

```kotlin
package com.fiik.EditFlows.effects

import com.fiik.EditFlows.model.TextLayer
import kotlin.math.exp
import kotlin.math.sin

data class EffectFrame(
    val text: String,
    val opacityMultiplier: Float,
    val xOffsetPx: Float,
    val yOffsetPx: Float,
    val scaleMultiplier: Float
)

object EffectResolver {
    private const val CURSOR = "▌"
    private const val CURSOR_BLINK_MS = 500L

    fun resolve(layer: TextLayer, timeMs: Long, imageUnitPx: Float): EffectFrame {
        if (layer.effects.none { it.enabled }) {
            return EffectFrame(layer.text, 1f, 0f, 0f, 1f)
        }
        var opacity = 1f
        var xOffset = 0f
        var yOffset = 0f
        var scale = 1f
        var revealedText: String? = null
        var cursorVisible = false

        layer.effects.filter { it.enabled }.forEach { effect ->
            val start = effect.startMs
            val end = start + effect.durationMs
            val progress = ((timeMs - start).toFloat() / effect.durationMs).coerceIn(0f, 1f)
            val active = timeMs in start until end
            when (effect.type) {
                EffectType.TYPEWRITER -> {
                    val before = timeMs < start
                    val count = if (before) 0 else (progress * layer.text.length).toInt()
                    revealedText = layer.text.take(count)
                    cursorVisible = active && (timeMs / CURSOR_BLINK_MS) % 2L == 0L
                }
                EffectType.APPEAR -> if (timeMs < start) opacity = 0f
                EffectType.FADE_IN -> opacity *= if (timeMs < start) 0f else progress
                EffectType.FADE_OUT -> opacity *= if (timeMs < start) 1f else 1f - progress
                EffectType.SLIDE_IN -> {
                    val value = if (timeMs < start) 1f else 1f - easeOutCubic(progress)
                    xOffset += -0.3f * imageUnitPx * value
                }
                EffectType.ZOOM_POP -> {
                    val value = if (timeMs < start) 0f else easeOutBack(progress)
                    scale *= 0.6f + 0.4f * value
                }
                EffectType.BOUNCE -> {
                    val value = if (timeMs < start || !active) 0f else {
                        sin(progress * Math.PI).toFloat() * exp(-3f * progress)
                    }
                    yOffset += -0.08f * imageUnitPx * value
                }
            }
        }

        val text = (revealedText ?: layer.text) + if (cursorVisible) CURSOR else ""
        return EffectFrame(text, opacity.coerceIn(0f, 1f), xOffset, yOffset, scale)
    }

    private fun easeOutCubic(p: Float): Float = 1f - (1f - p) * (1f - p) * (1f - p)

    private fun easeOutBack(p: Float): Float {
        val c = 1.70158f
        val shifted = p - 1f
        return 1f + (c + 1f) * shifted * shifted * shifted + c * shifted * shifted
    }
}
```

- [ ] **Step 4: Rodar testes e confirmar aprovação**

Run: `JAVA_HOME=/usr/lib/jvm/java-21-openjdk ./gradlew testDebugUnitTest --tests '*EffectResolverTest' --no-daemon`
Expected: PASS (6 testes).

---

### Task 3: Aplicação no renderizador

**Files:**
- Modify: `app/src/main/java/com/fiik/EditFlows/render/TextRenderer.kt`
- Test: `app/src/androidTest/java/com/fiik/EditFlows/effects/EffectRendererTest.kt`

**Interfaces:**
- Consumes: `EffectResolver.resolve`, `TextLayer.resolveAt`.
- Produces: `TextRenderer.layersAt()` retornando camadas já com texto/transformação/opacidade do efeito.

- [ ] **Step 1: Escrever teste instrumentado que falha**

```kotlin
package com.fiik.EditFlows.effects

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.fiik.EditFlows.model.TextLayer
import com.fiik.EditFlows.render.TextRenderer
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class EffectRendererTest {
    @Test
    fun layersAtAppliesTypewriterAndFade() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val renderer = TextRenderer(context)
        try {
            val layer = TextLayer.create(1L, 1000, 500).copy(
                text = "Olá mundo",
                effects = listOf(
                    TextEffect(1L, EffectType.TYPEWRITER, 1000L, 1000L),
                    TextEffect(2L, EffectType.FADE_IN, 1000L, 1000L)
                )
            )
            val frame = renderer.layersAt(listOf(layer), 1500L).single()

            assertEquals("Olá ", frame.text.removeSuffix("▌"))
            assertEquals(0.5f, frame.opacity, 0.01f)
        } finally {
            renderer.close()
        }
    }
}
```

- [ ] **Step 2: Rodar o teste e confirmar falha**

Run: `JAVA_HOME=/usr/lib/jvm/java-21-openjdk ./gradlew connectedDebugAndroidTest --no-daemon`
Expected: FAIL na asserção de texto/opacidade.

- [ ] **Step 3: Aplicar o resolvedor em `layersAt()`**

Substituir o corpo de `layersAt` em `TextRenderer.kt`:

```kotlin
    fun layersAt(layers: List<TextLayer>, timeMs: Long): List<TextLayer> {
        val reference = layers.firstOrNull() ?: return emptyList()
        val unit = reference.perspectivePx.coerceAtLeast(1f)
        return layers
            .filter { it.isActiveAt(timeMs) }
            .map { base ->
                val animated = base.resolveAt(timeMs)
                val frame = EffectResolver.resolve(animated, timeMs, unit)
                animated.copy(
                    text = frame.text,
                    opacity = (animated.opacity * frame.opacityMultiplier).coerceIn(0f, 1f),
                    xPx = animated.xPx + frame.xOffsetPx,
                    yPx = animated.yPx + frame.yOffsetPx,
                    scale = (animated.scale * frame.scaleMultiplier).coerceIn(0.1f, 10f)
                )
            }
    }
```

Adicionar `import com.fiik.EditFlows.effects.EffectResolver` e calcul

- [ ] **Step 4: Rodar teste e confirmar aprovação**

Run: `JAVA_HOME=/usr/lib/jvm/java-21-openjdk ./gradlew connectedDebugAndroidTest --no-daemon`
Expected: PASS.

---

### Task 4: Interface de efeitos e marcadores na timeline

**Files:**
- Create: `app/src/main/java/com/fiik/EditFlows/ui/EffectsToolsController.kt`
- Create: `app/src/main/res/layout/view_effects_tools.xml`
- Modify: `app/src/main/res/layout/activity_main.xml`
- Modify: `app/src/main/java/com/fiik/EditFlows/EditorViewModel.kt`
- Modify: `app/src/main/java/com/fiik/EditFlows/ui/EditorToolsController.kt`
- Modify: `app/src/main/java/com/fiik/EditFlows/ui/TimelineView.kt`
- Modify: `app/src/main/res/values/strings.xml`
- Test: `app/src/androidTest/java/com/fiik/EditFlows/ui/EffectsFlowTest.kt`

**Interfaces:**
- Consumes: `EditorDocument.addEffect/removeEffect/updateEffect`, `EditorViewModel.updateEffectsSelected`.
- Produces: aba **Efeitos** funcional e marcadores de efeito na timeline.

- [ ] **Step 1: Adicionar strings**

Em `strings.xml`, acrescentar:

```xml
    <string name="effects_tab">Efeitos</string>
    <string name="effect_typewriter">Digitação</string>
    <string name="effect_appear">Aparecer</string>
    <string name="effect_fade_in">Fade in</string>
    <string name="effect_fade_out">Fade out</string>
    <string name="effect_slide_in">Deslizar</string>
    <string name="effect_zoom_pop">Zoom/Pop</string>
    <string name="effect_bounce">Quicada</string>
    <string name="effect_start">Início: %1$.1f s</string>
    <string name="effect_duration">Duração: %1$.1f s</string>
    <string name="remove_effect">Remover efeito</string>
    <string name="no_effects">Nenhum efeito. Toque em um botão acima para adicionar.</string>
```

- [ ] **Step 2: Criar `view_effects_tools.xml`**

Root `ScrollView` com `LinearLayout` vertical (` paddingHorizontal="16dp"`, `paddingVertical="8dp"`) contendo:

```xml
        <TextView
            android:id="@+id/effectsEmpty"
            android:layout_width="match_parent"
            android:layout_height="wrap_content"
            android:text="@string/no_effects"
            android:textColor="@color/text_secondary" />

        <com.google.android.material.button.MaterialButtonToggleGroup
            android:id="@+id/effectButtons"
            android:layout_width="match_parent"
            android:layout_height="wrap_content"
            app:singleSelection="false">

            <com.google.android.material.button.MaterialButton
                android:id="@+id/effectTypewriterButton"
                style="?attr/materialButtonOutlinedStyle"
                android:layout_width="wrap_content"
                android:layout_height="40dp"
                android:text="@string/effect_typewriter" />

            <com.google.android.material.button.MaterialButton
                android:id="@+id/effectAppearButton"
                style="?attr/materialButtonOutlinedStyle"
                android:layout_width="wrap_content"
                android:layout_height="40dp"
                android:text="@string/effect_appear" />

            <com.google.android.material.button.MaterialButton
                android:id="@+id/effectFadeInButton"
                style="?attr/materialButtonOutlinedStyle"
                android:layout_width="wrap_content"
                android:layout_height="40dp"
                android:text="@string/effect_fade_in" />

            <com.google.android.material.button.MaterialButton
                android:id="@+id/effectFadeOutButton"
                style="?attr/materialButtonOutlinedStyle"
                android:layout_width="wrap_content"
                android:layout_height="40dp"
                android:text="@string/effect_fade_out" />

            <com.google.android.material.button.MaterialButton
                android:id="@+id/effectSlideInButton"
                style="?attr/materialButtonOutlinedStyle"
                android:layout_width="wrap_content"
                android:layout_height="40dp"
                android:text="@string/effect_slide_in" />

            <com.google.android.material.button.MaterialButton
                android:id="@+id/effectZoomPopButton"
                style="?attr/materialButtonOutlinedStyle"
                android:layout_width="wrap_content"
                android:layout_height="40dp"
                android:text="@string/effect_zoom_pop" />

            <com.google.android.material.button.MaterialButton
                android:id="@+id/effectBounceButton"
                style="?attr/materialButtonOutlinedStyle"
                android:layout_width="wrap_content"
                android:layout_height="40dp"
                android:text="@string/effect_bounce" />
        </com.google.android.material.button.MaterialButtonToggleGroup>

        <LinearLayout
            android:id="@+id/effectRows"
            android:layout_width="match_parent"
            android:layout_height="wrap_content"
            android:orientation="vertical" />
```

- [ ] **Step 3: Criar `EffectsToolsController`**

Assinatura: `class EffectsToolsController(binding: ActivityMainBinding, viewModel: EditorViewModel)`.

- No `init`, registrar os sete botões em um `Map<Int, EffectType>` e chamar `viewModel.addEffect(type)` ao clicar.
- `render(layer: TextLayer?, durationMs: Long)`: limpar `effectRows`, esconder/mostrar `effectsEmpty`; para cada efeito criar uma linha com `TextView` (nome), `MaterialButton` "×" (remove) e dois `Slider` de `0f..durationMs/1000f`, `stepSize=0.1f`, valores `startMs/1000f` e `durationMs/1000f`.
- Nos listeners dos sliders chamar `viewModel.updateEffect(effectId, startMs, durationMs)`.
- Usar `ViewGroup.LayoutParams` com `wrap_content` e conversão `dp` via `resources.displayMetrics.density`.

- [ ] **Step 4: Ligar no ViewModel**

Em `EditorViewModel.kt`, adicionar:

```kotlin
    fun addEffect(type: com.fiik.EditFlows.effects.EffectType) {
        val selected = document.selectedId ?: return
        val layer = document.layer(selected) ?: return
        val start = playheadMs.coerceIn(layer.startTimeMs, layer.endTimeMs)
        val duration = (layer.endTimeMs - start).coerceAtLeast(TextLayer.MIN_EFFECT_MS)
        document.addEffect(selected, type, start, duration)
        publish()
    }

    fun removeEffect(effectId: Long) {
        document.selectedId?.let { document.removeEffect(it, effectId) }
        publish()
    }

    fun updateEffect(effectId: Long, startMs: Long, durationMs: Long) {
        document.selectedId?.let { document.updateEffect(it, effectId) { e ->
            e.copy(startMs = startMs, durationMs = durationMs)
        } }
        publish()
    }
```

> `addEffect` usa `playheadMs` como início padrão: assim o efeito Começa exatamente onde o usuário está na timeline.

- [ ] **Step 5: Adicionar aba no painel**

Em `activity_main.xml`, dentro de `toolTabs`, após `perspectiveTabButton`:

```xml
            <com.google.android.material.button.MaterialButton
                android:id="@+id/effectsTabButton"
                style="?attr/materialButtonOutlinedStyle"
                android:layout_width="wrap_content"
                android:layout_height="match_parent"
                android:text="@string/effects_tab" />
```

e dentro do `FrameLayout`:

```xml
            <include
                android:id="@+id/toolsEffects"
                layout="@layout/view_effects_tools"
                android:layout_width="match_parent"
                android:layout_height="match_parent"
                android:visibility="gone" />
```

Ajustar `toolPanel` de `236dp` para `272dp`.

Em `EditorToolsController`: `showPanel()` passa a controlar `binding.toolsEffects.root.visibility = visibleIf(checkedId == R.id.effectsTabButton)`.

Em `MainActivity.onCreate()`, após `toolsController = ...`, instanciar `val effectsController = EffectsToolsController(binding, viewModel)` como campo da Activity e chamá-lo em `renderState`:

```kotlin
        effectsController.render(
            selected,
            state.durationMs
        )
```

- [ ] **Step 6: Marcadores na timeline**

Em `TimelineView.drawClips()`, após `drawKeyframes(canvas, layer, bottom)`, chamar `drawEffectMarkers(canvas, layer, top)` e implementar:

```kotlin
    private fun drawEffectMarkers(canvas: Canvas, layer: TextLayer, clipTop: Float) {
        val markerPaint = Paint(keyframePaint).apply {
            color = 0xFF6EE7FF.toInt()
            strokeWidth = 2f * density
            style = Paint.Style.FILL
        }
        layer.effects.filter { it.enabled }.forEach { effect ->
            val x = timeToPixel(effect.startMs)
            val y = clipTop + 5f * density
            val radius = 3f * density
            canvas.drawCircle(x, y, radius, markerPaint)
            val endX = timeToPixel(effect.startMs + effect.durationMs)
            canvas.drawLine(x, y, endX, y, markerPaint)
        }
    }
```

- [ ] **Step 7: Teste de UI**

```kotlin
@RunWith(AndroidJUnit4::class)
class EffectsFlowTest {
    @Test
    fun addTypewriterEffectFromUi() {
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
                activity.findViewById<View>(R.id.addTextButton).performClick()
                activity.findViewById<View>(R.id.effectsTabButton).performClick()
                activity.findViewById<View>(R.id.effectTypewriterButton).performClick()
            }
            instrumentation.waitForIdleSync()
            assertTrue(device.wait(
                Until.hasObject(By.text("Digitação")),
                4000
            ))
        } finally {
            scenario.close()
        }
    }
}
```

- [ ] **Step 8: Rodar testes e corrigir**

Run: `JAVA_HOME=/usr/lib/jvm/java-21-openjdk ./gradlew testDebugUnitTest lintDebug assembleDebug connectedDebugAndroidTest --no-daemon`
Expected: BUILD SUCCESSFUL.

---

### Task 5: Documentação e verificação final

**Files:**
- Modify: `docs/manual-verification.md`

**Interfaces:**
- Consumes: resultados das Tasks 1–4.
- Produces: registro honesto do que foi verificado.

- [ ] **Step 1: Atualizar documento**

Marcar como verificados: tipos de efeito, digitação no tempo, início/duração ajustáveis, efeitos aplicados no preview e no MP4, marcadores na timeline, testes locais/instrumentados. Manter como não verificado: gestos físicos de pinça/rotação, permissão legada Android 8/9, orientações EXIF.

- [ ] **Step 2: Build final e instalação**

Run: `JAVA_HOME=/usr/lib/jvm/java-21-openjdk ./gradlew testDebugUnitTest lintDebug assembleDebug connectedDebugAndroidTest --no-daemon`
Run: `$ANDROID_HOME/platform-tools/adb -s ZF523HV8TN install -r app/build/outputs/apk/debug/app-debug.apk`
Run: `$ANDROID_HOME/platform-tools/adb -s ZF523HV8TN shell monkey -p com.fiik.EditFlows -c android.intent.category.LAUNCHER 1`
Expected: BUILD SUCCESSFUL, `Success`, atividade resumed.
