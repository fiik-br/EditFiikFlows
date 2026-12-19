# Text3D Editor Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Construir um editor Android offline de textos sobre imagens com múltiplas camadas, perspectiva 3D real, linha do tempo e exportação PNG/JPG na resolução original.

**Architecture:** Uma `MainActivity` coordena XML, importação e exportação; `EditorViewModel` e `EditorDocument` mantêm o estado; `TextLayer` é imutável. `EditorView` e `TextRenderer` compartilham coordenadas da imagem original, enquanto `Camera` e `Matrix` produzem a prévia, a seleção e a exportação com a mesma geometria.

**Tech Stack:** Kotlin 1.9.22, XML, Android Gradle Plugin 8.2.2, Gradle 8.5, JVM 17, AndroidX, Material, Canvas/Camera/Matrix, MediaStore e JUnit 4.

**Spec:** `docs/superpowers/specs/2026-11-18-text3d-editor-design.md`

## Global Constraints

- `applicationId` e namespace: `com.fiik.EditFlows`.
- `minSdk 26`; `compileSdk 36`; `targetSdk 34`.
- Compilação Java/Kotlin com compatibilidade JVM 17.
- Android Gradle Plugin 8.2.2, Gradle 8.5 e Kotlin 1.9.22.
- Arquivos Gradle em Groovy para compatibilidade com AndroidIDE.
- Dependências de produção limitadas a AndroidX e Material; nenhuma dependência paga ou serviço remoto.
- Nenhuma permissão de internet, WebView ou OpenGL.
- Não alterar funcionalidades validadas nas etapas anteriores.
- Executar `./gradlew testDebugUnitTest assembleDebug` ao final de cada etapa.
- TDD é obrigatório para regras de camadas, validações e lógica isolável.
- Conforme autorização do usuário, layouts XML, Gradle e integrações visuais do Android serão validados por compilação e checklist manual, sem Robolectric.
- A pasta não é um repositório Git; não executar commits nem outras mutações Git.
- Testes devem falhar primeiro pela ausência do comportamento, e expectativas devem usar valores literais derivados manualmente.

## File Structure

- `settings.gradle`, `build.gradle`, `gradle.properties`, `app/build.gradle`: configuração reproduzível do AndroidIDE.
- `gradle/wrapper/`, `gradlew`, `gradlew.bat`: build sem Gradle global.
- `app/src/main/AndroidManifest.xml`: activity, orientação de importação e permissão legada de armazenamento; sem internet.
- `model/TextLayer.kt`: dados imutáveis, valores padrão e sanitização.
- `model/EditorDocument.kt`: operações da composição e seleção.
- `EditorViewModel.kt`: estado observável, bitmap e instantâneos.
- `render/TextRenderer.kt`: rasterização de texto, cache e matrizes 3D.
- `ui/EditorView.kt`: prévia, seleção, toque e gestos.
- `ui/GestureMath.kt`: cálculo isolável de delta angular.
- `ui/LayerAdapter.kt`: cartões horizontais da linha do tempo.
- `io/ImageImporter.kt`: decodificação original e EXIF.
- `io/ImageExporter.kt`: composição e publicação PNG/JPG.
- `MainActivity.kt`: ligação entre estado, painéis, diálogos, permissões e I/O.
- `res/layout/activity_main.xml`: estrutura principal.
- `res/layout/view_3d_tools.xml`: sliders espaciais.
- `res/layout/view_text_tools.xml`: conteúdo, fonte e parágrafos.
- `res/layout/view_style_tools.xml`: cor, contorno, sombra e opacidade.
- `res/layout/item_text_layer.xml`: cartão de camada.
- `res/menu/layer_actions.xml`: ações da camada.
- `res/values/`, `res/drawable/`, `res/mipmap-anydpi-v26/`: tema, textos, ícones e recursos visuais.
- `app/src/test/java/com/fiik/EditFlows/model/`: testes do modelo e documento.
- `app/src/test/java/com/fiik/EditFlows/ui/GestureMathTest.kt`: teste do delta de rotação.
- `docs/manual-verification.md`: checklist visual final e registro do que exige dispositivo.

---

### Task 1: Base Gradle e modelo imutável de texto

**Files:**
- Create: `settings.gradle`
- Create: `build.gradle`
- Create: `gradle.properties`
- Create: `app/build.gradle`
- Create: `app/proguard-rules.pro`
- Create: `app/src/main/AndroidManifest.xml`
- Create: `app/src/main/java/com/fiik/EditFlows/model/TextLayer.kt`
- Test: `app/src/test/java/com/fiik/EditFlows/model/TextLayerTest.kt`

**Interfaces:**
- Consumes: nenhum código anterior.
- Produces: `TextLayer.create(id: Long, imageWidth: Int, imageHeight: Int): TextLayer`, `TextLayer.sanitized(imageWidth: Int, imageHeight: Int): TextLayer`, enums `LayerFont` e `LayerTextAlign` e todas as propriedades visuais usadas nas próximas tarefas.

- [ ] **Step 1: Criar a configuração Gradle fixa**

`settings.gradle`:

```groovy
pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
}
rootProject.name = 'Text3D Editor'
include ':app'
```

`build.gradle` da raiz:

```groovy
plugins {
    id 'com.android.application' version '8.2.2' apply false
    id 'org.jetbrains.kotlin.android' version '1.9.22' apply false
}
```

`app/build.gradle`:

```groovy
plugins {
    id 'com.android.application'
    id 'org.jetbrains.kotlin.android'
}

android {
    namespace 'com.fiik.EditFlows'
    compileSdk 36

    defaultConfig {
        applicationId 'com.fiik.EditFlows'
        minSdk 26
        targetSdk 34
        versionCode 1
        versionName '1.0'
        testInstrumentationRunner 'androidx.test.runner.AndroidJUnitRunner'
    }

    buildFeatures {
        viewBinding true
    }

    compileOptions {
        sourceCompatibility JavaVersion.VERSION_17
        targetCompatibility JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = '17'
    }

    buildTypes {
        release {
            minifyEnabled false
            proguardFiles getDefaultProguardFile('proguard-android-optimize.txt'), 'proguard-rules.pro'
        }
    }
}

dependencies {
    implementation 'androidx.core:core-ktx:1.12.0'
    implementation 'androidx.appcompat:appcompat:1.6.1'
    implementation 'androidx.activity:activity-ktx:1.8.2'
    implementation 'androidx.lifecycle:lifecycle-viewmodel-ktx:2.7.0'
    implementation 'androidx.recyclerview:recyclerview:1.3.2'
    implementation 'com.google.android.material:material:1.11.0'
    testImplementation 'junit:junit:4.13.2'
}
```

`gradle.properties`:

```properties
org.gradle.jvmargs=-Xmx2048m -Dfile.encoding=UTF-8
org.gradle.caching=true
android.useAndroidX=true
kotlin.code.style=official
```

Criar `app/proguard-rules.pro` vazio e um manifesto inicial com `android:theme="@style/Theme.Text3DEditor"`, sem activity até a Task 3 e sem permissão de internet.

- [ ] **Step 2: Gerar o wrapper com Gradle 8.5**

Baixar a distribuição oficial em `/tmp/opencode`, extrair e executar seu binário na raiz:

```bash
curl -L --fail https://services.gradle.org/distributions/gradle-8.5-bin.zip -o /tmp/opencode/gradle-8.5-bin.zip
unzip -q -o /tmp/opencode/gradle-8.5-bin.zip -d /tmp/opencode
/tmp/opencode/gradle-8.5/bin/gradle wrapper --gradle-version 8.5 --distribution-type bin
```

Executar o build com um runtime JDK 17 compatível com AGP 8.2.2. Não gravar um caminho de JDK específico da máquina no projeto.

- [ ] **Step 3: Escrever os testes falhos dos padrões e limites**

```kotlin
package com.fiik.EditFlows.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TextLayerTest {
    @Test
    fun `new layer is centered and scaled from source image`() {
        val layer = TextLayer.create(7L, 1000, 500)

        assertEquals(7L, layer.id)
        assertEquals("Texto 7", layer.name)
        assertEquals(500f, layer.xPx, 0f)
        assertEquals(250f, layer.yPx, 0f)
        assertEquals(60f, layer.textSizePx, 0f)
        assertEquals(500f, layer.perspectivePx, 0f)
        assertTrue(layer.visible)
    }

    @Test
    fun `sanitize clamps spatial values to independent limits`() {
        val layer = TextLayer.create(1L, 1000, 500).copy(
            rotationX = Float.NaN,
            rotationY = -100f,
            rotationZ = 540f,
            depthPx = -900f,
            perspectivePx = 10f,
            scale = 0f,
            opacity = 2f,
            outlineWidthPx = -4f,
            letterSpacingEm = -5f
        ).sanitized(1000, 500)

        assertEquals(0f, layer.rotationX, 0f)
        assertEquals(-80f, layer.rotationY, 0f)
        assertEquals(180f, layer.rotationZ, 0f)
        assertEquals(-500f, layer.depthPx, 0f)
        assertEquals(125f, layer.perspectivePx, 0f)
        assertEquals(0.1f, layer.scale, 0f)
        assertEquals(1f, layer.opacity, 0f)
        assertEquals(0f, layer.outlineWidthPx, 0f)
        assertEquals(-0.2f, layer.letterSpacingEm, 0f)
    }

    @Test(expected = IllegalArgumentException::class)
    fun `create rejects image without positive dimensions`() {
        TextLayer.create(1L, 0, 500)
    }
}
```

- [ ] **Step 4: Verificar a falha esperada**

Run: `./gradlew testDebugUnitTest`

Expected: falha de compilação dos testes porque `TextLayer` ainda não existe.

- [ ] **Step 5: Implementar o modelo completo**

```kotlin
package com.fiik.EditFlows.model

import kotlin.math.min

enum class LayerFont { SANS_SERIF, SERIF, MONOSPACE }
enum class LayerTextAlign { LEFT, CENTER, RIGHT }

data class TextLayer(
    val id: Long,
    val name: String,
    val text: String = "Texto",
    val font: LayerFont = LayerFont.SANS_SERIF,
    val textSizePx: Float,
    val color: Int = 0xFFFFFFFF.toInt(),
    val alignment: LayerTextAlign = LayerTextAlign.CENTER,
    val bold: Boolean = false,
    val italic: Boolean = false,
    val outlineWidthPx: Float = 0f,
    val outlineColor: Int = 0xFF000000.toInt(),
    val shadow: Boolean = false,
    val opacity: Float = 1f,
    val letterSpacingEm: Float = 0f,
    val xPx: Float,
    val yPx: Float,
    val scale: Float = 1f,
    val rotationX: Float = 0f,
    val rotationY: Float = 0f,
    val rotationZ: Float = 0f,
    val depthPx: Float = 0f,
    val perspectivePx: Float,
    val visible: Boolean = true
) {
    fun sanitized(imageWidth: Int, imageHeight: Int): TextLayer {
        require(imageWidth > 0 && imageHeight > 0)
        val unit = min(imageWidth, imageHeight).toFloat()
        val defaultSize = unit * 0.12f
        return copy(
            textSizePx = textSizePx.finiteOr(defaultSize).coerceIn(1f, unit * 2f),
            opacity = opacity.finiteOr(1f).coerceIn(0f, 1f),
            outlineWidthPx = outlineWidthPx.finiteOr(0f).coerceAtLeast(0f),
            letterSpacingEm = letterSpacingEm.finiteOr(0f).coerceIn(-0.2f, 1f),
            xPx = xPx.finiteOr(imageWidth / 2f),
            yPx = yPx.finiteOr(imageHeight / 2f),
            scale = scale.finiteOr(1f).coerceIn(0.1f, 10f),
            rotationX = rotationX.finiteOr(0f).coerceIn(-80f, 80f),
            rotationY = rotationY.finiteOr(0f).coerceIn(-80f, 80f),
            rotationZ = rotationZ.finiteOr(0f).coerceIn(-180f, 180f),
            depthPx = depthPx.finiteOr(0f).coerceIn(-unit, unit),
            perspectivePx = perspectivePx.finiteOr(unit).coerceIn(unit * 0.25f, unit * 4f)
        )
    }

    private fun Float.finiteOr(fallback: Float) = if (isFinite()) this else fallback

    companion object {
        fun create(id: Long, imageWidth: Int, imageHeight: Int): TextLayer {
            require(imageWidth > 0 && imageHeight > 0)
            val unit = min(imageWidth, imageHeight).toFloat()
            return TextLayer(
                id = id,
                name = "Texto $id",
                textSizePx = unit * 0.12f,
                xPx = imageWidth / 2f,
                yPx = imageHeight / 2f,
                perspectivePx = unit
            )
        }
    }
}
```

- [ ] **Step 6: Verificar o modelo e o APK inicial**

Run: `./gradlew testDebugUnitTest assembleDebug`

Expected: três testes aprovados e `BUILD SUCCESSFUL`.

---

### Task 2: Regras do documento e das camadas

**Files:**
- Create: `app/src/main/java/com/fiik/EditFlows/model/EditorDocument.kt`
- Test: `app/src/test/java/com/fiik/EditFlows/model/EditorDocumentTest.kt`

**Interfaces:**
- Consumes: `TextLayer.create`, `TextLayer.sanitized` e `TextLayer.copy`.
- Produces: `resetImage`, `addLayer`, `select`, `clearSelection`, `selectedLayer`, `update`, `rename`, `duplicate`, `delete`, `move`, `setVisible` e `snapshot`.

- [ ] **Step 1: Escrever os testes falhos das operações**

```kotlin
package com.fiik.EditFlows.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EditorDocumentTest {
    private fun documentWithTwoLayers(): EditorDocument {
        return EditorDocument().apply {
            resetImage(1000, 500)
            addLayer()
            addLayer()
        }
    }

    @Test(expected = IllegalStateException::class)
    fun `add layer requires imported image`() {
        EditorDocument().addLayer()
    }

    @Test
    fun `new layers receive stable ids and latest is selected`() {
        val document = documentWithTwoLayers()
        assertEquals(listOf(1L, 2L), document.layers.map { it.id })
        assertEquals(2L, document.selectedId)
    }

    @Test
    fun `blank rename preserves previous name`() {
        val document = documentWithTwoLayers()
        assertFalse(document.rename(1L, "  "))
        assertEquals("Texto 1", document.layers.first().name)
    }

    @Test
    fun `duplicate copies style but creates identity and offset`() {
        val document = documentWithTwoLayers()
        val original = document.layers.first().copy(rotationY = 35f, text = "Original")
        document.update(original.id) { original }
        val copy = document.duplicate(original.id)!!

        assertEquals(3L, copy.id)
        assertEquals("Original", copy.text)
        assertEquals(35f, copy.rotationY, 0f)
        assertEquals(original.xPx + 30f, copy.xPx, 0f)
        assertEquals(original.yPx + 15f, copy.yPx, 0f)
        assertEquals(3L, document.selectedId)
        assertEquals(listOf(1L, 3L, 2L), document.layers.map { it.id })
    }

    @Test
    fun `deleting selected layer selects its neighbor`() {
        val document = documentWithTwoLayers()
        assertTrue(document.delete(1L))
        assertEquals(listOf(2L), document.layers.map { it.id })
        assertEquals(2L, document.selectedId)
        assertTrue(document.delete(2L))
        assertNull(document.selectedId)
    }

    @Test
    fun `move changes real stacking order and respects limits`() {
        val document = documentWithTwoLayers()
        assertTrue(document.move(1L, towardTop = true))
        assertEquals(listOf(2L, 1L), document.layers.map { it.id })
        assertFalse(document.move(1L, towardTop = true))
        assertTrue(document.move(1L, towardTop = false))
        assertEquals(listOf(1L, 2L), document.layers.map { it.id })
    }

    @Test
    fun `hidden layer remains available for timeline selection`() {
        val document = documentWithTwoLayers()
        assertTrue(document.setVisible(1L, false))
        assertFalse(document.layers.first().visible)
        assertTrue(document.select(1L))
        assertEquals(1L, document.selectedId)
    }

    @Test
    fun `update preserves identity and snapshot is stable`() {
        val document = documentWithTwoLayers()
        val snapshot = document.snapshot()
        document.update(1L) { it.copy(id = 99L, rotationX = 200f) }
        assertEquals(1L, document.layers.first().id)
        assertEquals(80f, document.layers.first().rotationX, 0f)
        assertEquals(0f, snapshot.first().rotationX, 0f)
    }

    @Test
    fun `clear selection does not remove layers`() {
        val document = documentWithTwoLayers()
        document.clearSelection()
        assertNull(document.selectedId)
        assertEquals(2, document.layers.size)
    }
}
```

- [ ] **Step 2: Verificar a falha esperada**

Run: `./gradlew testDebugUnitTest`

Expected: falha de compilação porque `EditorDocument` não existe.

- [ ] **Step 3: Implementar o documento**

```kotlin
package com.fiik.EditFlows.model

class EditorDocument {
    private val mutableLayers = mutableListOf<TextLayer>()
    private var nextId = 1L

    var imageWidth: Int = 0
        private set
    var imageHeight: Int = 0
        private set
    var selectedId: Long? = null
        private set

    val layers: List<TextLayer> get() = mutableLayers.toList()
    val hasImage: Boolean get() = imageWidth > 0 && imageHeight > 0

    fun resetImage(width: Int, height: Int) {
        require(width > 0 && height > 0)
        imageWidth = width
        imageHeight = height
        mutableLayers.clear()
        selectedId = null
        nextId = 1L
    }

    fun addLayer(): TextLayer {
        check(hasImage) { "Import an image first" }
        val layer = TextLayer.create(nextId++, imageWidth, imageHeight)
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

    fun update(id: Long, transform: (TextLayer) -> TextLayer): TextLayer? {
        val index = mutableLayers.indexOfFirst { it.id == id }
        if (index < 0) return null
        val updated = transform(mutableLayers[index])
            .copy(id = id)
            .sanitized(imageWidth, imageHeight)
        mutableLayers[index] = updated
        return updated
    }

    fun rename(id: Long, name: String): Boolean {
        val trimmed = name.trim()
        if (trimmed.isEmpty() || mutableLayers.none { it.id == id }) return false
        update(id) { it.copy(name = trimmed) }
        return true
    }

    fun duplicate(id: Long): TextLayer? {
        val index = mutableLayers.indexOfFirst { it.id == id }
        if (index < 0) return null
        val source = mutableLayers[index]
        val copy = source.copy(
            id = nextId++,
            name = "${source.name} (cópia)",
            xPx = source.xPx + imageWidth * 0.03f,
            yPx = source.yPx + imageHeight * 0.03f
        ).sanitized(imageWidth, imageHeight)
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

    fun snapshot(): List<TextLayer> = mutableLayers.toList()
}
```

- [ ] **Step 4: Verificar todas as regras**

Run: `./gradlew testDebugUnitTest assembleDebug`

Expected: todos os testes de `TextLayerTest` e `EditorDocumentTest` aprovados; APK continua compilando.

---

### Task 3: Etapa 1 — tela principal, importação, prévia e inclinação 3D

**Files:**
- Modify: `app/src/main/AndroidManifest.xml`
- Create: `app/src/main/java/com/fiik/EditFlows/EditorViewModel.kt`
- Create: `app/src/main/java/com/fiik/EditFlows/io/ImageImporter.kt`
- Create: `app/src/main/java/com/fiik/EditFlows/render/TextRenderer.kt`
- Create: `app/src/main/java/com/fiik/EditFlows/ui/EditorView.kt`
- Create: `app/src/main/java/com/fiik/EditFlows/MainActivity.kt`
- Create: `app/src/main/res/layout/activity_main.xml`
- Create: `app/src/main/res/layout/view_3d_tools.xml`
- Create: `app/src/main/res/values/colors.xml`
- Create: `app/src/main/res/values/strings.xml`
- Create: `app/src/main/res/values/themes.xml`
- Create: `app/src/main/res/drawable/ic_add.xml`
- Create: `app/src/main/res/drawable/ic_image.xml`
- Create: `app/src/main/res/drawable/ic_export.xml`
- Create: `app/src/main/res/drawable/ic_launcher.xml`

**Interfaces:**
- Consumes: `EditorDocument` e `TextLayer`.
- Produces: `EditorViewModel.state`, `background`, `setImage`, `addText`, `selectLayer`, `clearSelection`, `updateLayer`, `updateSelected`, `setBusy`; `TextRenderer.drawVisible`, `geometry`, `hitTest`; `EditorView.setContent`; importação por `ImageImporter.import(uri)`.

- [ ] **Step 1: Criar o estado observável**

```kotlin
package com.fiik.EditFlows

import android.graphics.Bitmap
import android.net.Uri
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.ViewModel
import com.fiik.EditFlows.model.EditorDocument
import com.fiik.EditFlows.model.TextLayer

data class EditorUiState(
    val layers: List<TextLayer> = emptyList(),
    val selectedId: Long? = null,
    val hasImage: Boolean = false,
    val busy: Boolean = false
)

class EditorViewModel : ViewModel() {
    private val document = EditorDocument()
    private val mutableState = MutableLiveData(EditorUiState())

    val state: LiveData<EditorUiState> = mutableState
    var background: Bitmap? = null
        private set
    var imageUri: Uri? = null
        private set

    val imageWidth: Int get() = document.imageWidth
    val imageHeight: Int get() = document.imageHeight

    fun setImage(uri: Uri, bitmap: Bitmap) {
        imageUri = uri
        background = bitmap
        document.resetImage(bitmap.width, bitmap.height)
        publish()
    }

    fun addText() {
        if (document.hasImage) document.addLayer()
        publish()
    }

    fun selectLayer(id: Long) {
        document.select(id)
        publish()
    }

    fun clearSelection() {
        document.clearSelection()
        publish()
    }

    fun updateLayer(id: Long, transform: (TextLayer) -> TextLayer) {
        document.update(id, transform)
        publish()
    }

    fun updateSelected(transform: (TextLayer) -> TextLayer) {
        document.selectedId?.let { document.update(it, transform) }
        publish()
    }

    fun renameLayer(id: Long, name: String) {
        document.rename(id, name)
        publish()
    }

    fun duplicateLayer(id: Long) {
        document.duplicate(id)
        publish()
    }

    fun deleteLayer(id: Long) {
        document.delete(id)
        publish()
    }

    fun moveLayer(id: Long, towardTop: Boolean) {
        document.move(id, towardTop)
        publish()
    }

    fun setLayerVisible(id: Long, visible: Boolean) {
        document.setVisible(id, visible)
        publish()
    }

    fun exportSnapshot(): List<TextLayer> = document.snapshot()

    fun setBusy(busy: Boolean) {
        publish(busy = busy)
    }

    private fun publish(busy: Boolean = mutableState.value?.busy == true) {
        mutableState.value = EditorUiState(
            layers = document.snapshot(),
            selectedId = document.selectedId,
            hasImage = document.hasImage,
            busy = busy
        )
    }
}
```

- [ ] **Step 2: Implementar importação original e EXIF**

`ImageImporter.import(uri)` deve abrir streams com `use`, fazer leitura de bounds antes da decodificação, lançar `IOException` para dimensões inválidas ou bitmap nulo e devolver um bitmap orientado. Usar exatamente estas transformações nativas:

```kotlin
private fun applyExif(bitmap: Bitmap, orientation: Int): Bitmap {
    val matrix = Matrix()
    when (orientation) {
        ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.postScale(-1f, 1f)
        ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
        ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.postScale(1f, -1f)
        ExifInterface.ORIENTATION_TRANSPOSE -> {
            matrix.postRotate(90f)
            matrix.postScale(-1f, 1f)
        }
        ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
        ExifInterface.ORIENTATION_TRANSVERSE -> {
            matrix.postRotate(270f)
            matrix.postScale(-1f, 1f)
        }
        ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
        else -> return bitmap
    }
    return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
        .also { if (it !== bitmap) bitmap.recycle() }
}
```

Usar `android.media.ExifInterface`, disponível no `minSdk 26`, e não adicionar biblioteca EXIF externa.

- [ ] **Step 3: Implementar o renderizador compartilhado**

Criar `TextRenderer` com estas interfaces públicas:

```kotlin
data class LayerGeometry(val matrix: Matrix, val localBounds: RectF)

class TextRenderer {
    fun drawVisible(canvas: Canvas, layers: List<TextLayer>)
    fun geometry(layer: TextLayer): LayerGeometry
    fun hitTest(layers: List<TextLayer>, x: Float, y: Float): Long?
}
```

A implementação deve:

1. Criar um `TextPaint(Paint.ANTI_ALIAS_FLAG)` com `textSize`, `letterSpacing`, `Typeface` e cor derivados da camada.
2. Medir a maior linha com `measureText`, construir `StaticLayout.Builder` com alinhamento e usar largura mínima de um pixel.
3. Criar bitmap de camada com margem para contorno e sombra; desenhar traço antes do preenchimento.
4. Guardar cache por uma chave que contenha texto, fonte, tamanho, cor, alinhamento, estilo, contorno, sombra e espaçamento, excluindo posição, opacidade e transformações.
5. Construir a matriz com `Camera.setLocation(0f, 0f, -layer.perspectivePx)`, `rotateX`, `rotateY`, `rotateZ`, `translate(0f, 0f, layer.depthPx)` e `getMatrix`.
6. Aplicar pivô com `preTranslate(-width / 2f, -height / 2f)` e `postTranslate(layer.xPx, layer.yPx)`, além de `preScale(layer.scale, layer.scale)`.
7. Desenhar somente camadas visíveis, na ordem da lista, com alpha de 0 a 255.
8. Em `hitTest`, percorrer as camadas visíveis em ordem inversa, inverter a matriz e testar o ponto em `localBounds`; retornar nulo se a inversão falhar ou nenhum texto for atingido.
9. Remover do cache entradas de IDs que não existam mais e nunca incluir o contorno de seleção no bitmap de texto.

- [ ] **Step 4: Implementar a prévia com coordenadas da imagem**

`EditorView` terá:

```kotlin
class EditorView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {
    var onLayerSelected: ((Long) -> Unit)? = null
    var onLayerEdited: ((Long, (TextLayer) -> TextLayer) -> Unit)? = null

    fun setContent(background: Bitmap?, layers: List<TextLayer>, selectedId: Long?)
}
```

Nesta tarefa, `onDraw` deve calcular `scale = min(width / imageWidth, height / imageHeight)`, centralizar a imagem, salvar o canvas, concatenar a matriz de prévia, recortar aos limites da imagem, desenhar o fundo e chamar `drawVisible`. A seleção deve desenhar um retângulo transformado pela matriz da camada. Mostrar “Importe uma imagem para começar” quando não houver bitmap.

- [ ] **Step 5: Criar XML escuro e painel 3D**

`activity_main.xml` deve usar um `LinearLayout` vertical com:

- Barra horizontal com título “Text3D Editor”, botão `importButton` e botão `exportButton` inicialmente desabilitado.
- `EditorView` com `layout_weight="1"`.
- Linha horizontal de 96 dp com `addTextButton` e `RecyclerView` de ID `layerTimeline`.
- Painel `toolPanel` invisível sem seleção.
- `MaterialButtonToggleGroup` com `textTabButton`, `styleTabButton` e `perspectiveTabButton`.
- Include `tools3d` apontando para `view_3d_tools.xml`; os demais painéis serão acrescentados na Task 5.

`view_3d_tools.xml` deve ter um `ScrollView` e sliders Material com estes IDs e intervalos:

```text
rotationXSlider: -80 a 80, stepSize 1
rotationYSlider: -80 a 80, stepSize 1
rotationZSlider: -180 a 180, stepSize 1
depthSlider: intervalo dinâmico de -menorDimensão a +menorDimensão
perspectiveSlider: intervalo dinâmico de 0,25 a 4 vezes a menorDimensão
reset3dButton
```

Cada slider terá um `TextView` de valor (`rotationXValue`, `rotationYValue`, `rotationZValue`, `depthValue`, `perspectiveValue`). Configurar cores escuras em `themes.xml`, todos os textos em `strings.xml` e ícones vetoriais sem recursos externos.

Adicionar a launcher activity ao manifesto:

```xml
<activity
    android:name=".MainActivity"
    android:exported="true"
    android:windowSoftInputMode="adjustResize">
    <intent-filter>
        <action android:name="android.intent.action.MAIN" />
        <category android:name="android.intent.category.LAUNCHER" />
    </intent-filter>
</activity>
```

- [ ] **Step 6: Ligar importação, adição e sliders na activity**

Usar `ActivityResultContracts.OpenDocument` com `arrayOf("image/*")`, persistir permissão de leitura quando oferecida e decodificar em `ExecutorService`. Retornar ao thread principal somente para alterar o `ViewModel`.

Antes de substituir uma composição com camadas, mostrar `AlertDialog` de confirmação. Uma falha de importação deve mostrar `Snackbar` e não chamar `setImage`.

Configurar os cinco listeners com `fromUser`; somente gestos do usuário podem chamar `updateSelected`. Exemplo para X:

```kotlin
binding.tools3d.rotationXSlider.addOnChangeListener { _, value, fromUser ->
    if (fromUser) viewModel.updateSelected { it.copy(rotationX = value) }
}
```

No observer, preencher valores sem disparar ciclos, atualizar `depthSlider` e `perspectiveSlider` conforme a menor dimensão, atualizar textos numéricos e tornar o painel visível somente com seleção. `reset3dButton` deve restaurar X/Y/Z/profundidade a zero e perspectiva à menor dimensão, preservando texto e estilo.

`addTextButton` chama `addText`; `exportButton` permanece desabilitado até a Task 7. Fechar o executor em `onDestroy`.

- [ ] **Step 7: Compilar e validar a Etapa 1**

Run: `./gradlew testDebugUnitTest assembleDebug`

Expected: testes anteriores aprovados e APK launcher gerado em `app/build/outputs/apk/debug/app-debug.apk`.

Verificação visual: importar imagem, adicionar vários textos e observar X/Y produzindo perspectiva diferente de Z. Se não houver dispositivo, registrar essa verificação como pendente em `docs/manual-verification.md`, sem declarar sucesso visual.

---

### Task 4: Etapa 2 — linha do tempo completa

**Files:**
- Create: `app/src/main/java/com/fiik/EditFlows/ui/LayerAdapter.kt`
- Create: `app/src/main/res/layout/item_text_layer.xml`
- Create: `app/src/main/res/menu/layer_actions.xml`
- Modify: `app/src/main/java/com/fiik/EditFlows/MainActivity.kt`
- Modify: `app/src/main/res/values/strings.xml`
- Create: `app/src/main/res/drawable/ic_visibility.xml`
- Create: `app/src/main/res/drawable/ic_visibility_off.xml`

**Interfaces:**
- Consumes: `selectLayer`, `renameLayer`, `duplicateLayer`, `deleteLayer`, `moveLayer`, `setLayerVisible`.
- Produces: `LayerAdapter.submit(layers, selectedId)` e callbacks `onSelect` e `onActions`.

- [ ] **Step 1: Implementar o adapter horizontal**

Assinatura:

```kotlin
class LayerAdapter(
    private val onSelect: (Long) -> Unit,
    private val onActions: (Long, android.view.View) -> Unit
) : RecyclerView.Adapter<LayerAdapter.LayerViewHolder>() {
    fun submit(layers: List<TextLayer>, selectedId: Long?)
}
```

`submit` deve receber a lista em ordem interna e apresentar `layers.asReversed()`, mantendo a camada superior à esquerda. Guardar `selectedId` e atualizar seleção/visibilidade nos binds. O cartão mostrará nome, amostra do conteúdo, cor aproximada do texto, ícone de visibilidade e destaque de seleção. Clique no cartão seleciona; clique longo ou botão de ações abre o menu.

- [ ] **Step 2: Criar cartão e menu de ações**

`item_text_layer.xml`: `MaterialCardView` de 144 dp por 80 dp, `layerName`, `layerPreview`, `layerVisibilityButton` e `layerActionsButton`.

`layer_actions.xml`:

```xml
<menu xmlns:android="http://schemas.android.com/apk/res/android">
    <item android:id="@+id/actionRename" android:title="Renomear" />
    <item android:id="@+id/actionDuplicate" android:title="Duplicar" />
    <item android:id="@+id/actionMoveForward" android:title="Trazer para frente" />
    <item android:id="@+id/actionMoveBackward" android:title="Enviar para trás" />
    <item android:id="@+id/actionToggleVisibility" android:title="Ocultar ou mostrar" />
    <item android:id="@+id/actionDelete" android:title="Excluir" />
</menu>
```

- [ ] **Step 3: Ligar todas as ações**

Configurar `LinearLayoutManager(context, HORIZONTAL, false)`. No observer chamar `adapter.submit(state.layers, state.selectedId)` e rolar até a seleção.

`PopupMenu` deve chamar:

- Renomear: `AlertDialog` com `TextInputEditText`, nome atual e validação de nome não vazio.
- Duplicar: `duplicateLayer(id)`.
- Frente/trás: `moveLayer(id, true/false)`.
- Visibilidade: inverter `layer.visible` atual.
- Excluir: confirmação antes de `deleteLayer(id)`.

O botão de olho altera visibilidade sem abrir o menu. Camadas ocultas continuam selecionáveis pelo cartão.

- [ ] **Step 4: Compilar e validar a Etapa 2**

Run: `./gradlew testDebugUnitTest assembleDebug`

Expected: todos os testes aprovados e build sem regressão.

Verificação visual: todas as operações devem atualizar imediatamente a linha do tempo e a sobreposição; duplicação não pode reutilizar ID; ocultar não pode excluir.

---

### Task 5: Ferramentas completas de texto e estilo

**Files:**
- Create: `app/src/main/res/layout/view_text_tools.xml`
- Create: `app/src/main/res/layout/view_style_tools.xml`
- Modify: `app/src/main/res/layout/activity_main.xml`
- Modify: `app/src/main/java/com/fiik/EditFlows/MainActivity.kt`
- Modify: `app/src/main/res/values/strings.xml`

**Interfaces:**
- Consumes: `updateSelected` e propriedades completas de `TextLayer`.
- Produces: edição ao vivo de conteúdo, fonte, tamanho, cor, alinhamento, negrito, itálico, contorno, sombra, opacidade e espaçamento.

- [ ] **Step 1: Criar o painel Texto**

`view_text_tools.xml` deve conter em `ScrollView`:

- `contentInput` multilinha para o texto.
- `fontSpinner` com Sans Serif, Serif e Monospace.
- `textSizeSlider` e `textSizeValue`.
- `alignmentGroup` com `alignLeftButton`, `alignCenterButton` e `alignRightButton`.
- `boldCheckBox` e `italicCheckBox`.

O tamanho será configurado dinamicamente de 1 px a duas vezes a menor dimensão da imagem. O observer só chamará `setText` quando o conteúdo exibido for diferente, preservando a seleção do cursor.

- [ ] **Step 2: Criar o painel Estilo**

`view_style_tools.xml` deve conter:

- `colorInput` e `applyColorButton`, aceitando `#RRGGBB` ou `#AARRGGBB` por `Color.parseColor`.
- `outlineCheckBox`, `outlineWidthSlider`, `outlineColorInput` e `applyOutlineColorButton`.
- `shadowCheckBox`.
- `opacitySlider` de 0 a 1, passo 0,01, com `opacityValue`.
- `letterSpacingSlider` de -0,2 a 1, passo 0,01, com `letterSpacingValue`.

Hex inválido mostra erro no `TextInputLayout` e não altera a camada. Contorno desmarcado define largura zero; a largura máxima do slider é 20% do tamanho atual. Sombra usa raio 8% do tamanho e deslocamentos de 4%, com cor preta, no `TextRenderer`.

- [ ] **Step 3: Alternar painéis e ligar edições**

Adicionar includes `toolsText` e `toolsStyle` ao `toolPanel`. O grupo de abas mostra exatamente um painel e mantém `perspectiveTabButton` como padrão para nova seleção.

Usar uma flag `updatingControls` em volta de todo preenchimento programático. Cada listener verifica a flag antes de atualizar:

```kotlin
binding.toolsStyle.opacitySlider.addOnChangeListener { _, value, fromUser ->
    if (fromUser && !updatingControls) {
        viewModel.updateSelected { it.copy(opacity = value) }
    }
}
```

Mapear spinner para `LayerFont.values()[position]`, grupo de alinhamento para `LayerTextAlign`, e checkboxes para cópias imutáveis. Não recriar listeners a cada frame.

- [ ] **Step 4: Compilar as ferramentas**

Run: `./gradlew testDebugUnitTest assembleDebug`

Expected: build aprovado e testes anteriores preservados.

Verificação visual: alterar cada propriedade de duas camadas e confirmar que os valores não vazam entre elas; texto multilinha, contorno e sombra devem aparecer na prévia.

---

### Task 6: Etapa 3 — seleção transformada e gestos

**Files:**
- Create: `app/src/main/java/com/fiik/EditFlows/ui/GestureMath.kt`
- Modify: `app/src/main/java/com/fiik/EditFlows/ui/EditorView.kt`
- Modify: `app/src/main/java/com/fiik/EditFlows/MainActivity.kt`
- Test: `app/src/test/java/com/fiik/EditFlows/ui/GestureMathTest.kt`

**Interfaces:**
- Consumes: `TextRenderer.hitTest`, `geometry`, `onLayerSelected`, `onLayerEdited`, `updateLayer` e `clearSelection`.
- Produces: `GestureMath.angleDelta(previousDegrees, currentDegrees)` e gestos de mover, pinça e rotação Z.

- [ ] **Step 1: Escrever o teste falho do delta angular**

```kotlin
package com.fiik.EditFlows.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class GestureMathTest {
    @Test
    fun `angle delta takes shortest path across 180 degrees`() {
        assertEquals(20f, GestureMath.angleDelta(170f, -170f), 0f)
        assertEquals(-20f, GestureMath.angleDelta(-170f, 170f), 0f)
        assertEquals(35f, GestureMath.angleDelta(10f, 45f), 0f)
    }
}
```

- [ ] **Step 2: Verificar a falha e implementar o cálculo**

Run: `./gradlew testDebugUnitTest`

Expected: falha porque `GestureMath` não existe.

Implementação:

```kotlin
package com.fiik.EditFlows.ui

object GestureMath {
    fun angleDelta(previousDegrees: Float, currentDegrees: Float): Float {
        return (currentDegrees - previousDegrees + 540f) % 360f - 180f
    }
}
```

Run novamente `./gradlew testDebugUnitTest`; o teste deve passar.

- [ ] **Step 3: Implementar hit test e movimento**

Em `ACTION_DOWN`, transformar o ponto de tela para coordenadas da imagem com a inversa da matriz de prévia e chamar `hitTest`. Se atingir uma camada, chamar `onLayerSelected` e iniciar arraste; se não atingir, limpar seleção.

Durante arraste de um dedo, converter deltas por `Matrix.mapVectors` usando a inversa da prévia e chamar:

```kotlin
onLayerEdited?.invoke(activeLayerId) {
    it.copy(xPx = it.xPx + delta[0], yPx = it.yPx + delta[1])
}
```

Não mover quando `ScaleGestureDetector.isInProgress` ou quando houver dois ponteiros.

- [ ] **Step 4: Implementar pinça e rotação**

Adicionar `ScaleGestureDetector`; em cada `onScale`, aplicar `it.copy(scale = it.scale * detector.scaleFactor)` para a camada ativa. O `sanitized` limita a escala.

Com dois ponteiros, calcular:

```kotlin
val angle = Math.toDegrees(
    atan2(
        (event.getY(0) - event.getY(1)).toDouble(),
        (event.getX(0) - event.getX(1)).toDouble()
    )
).toFloat()
```

Guardar o ângulo anterior em `ACTION_POINTER_DOWN` e, nos movimentos, aplicar `rotationZ + GestureMath.angleDelta(previous, current)`. Reiniciar o estado ao levantar um ponteiro e cancelar arraste em `ACTION_CANCEL`.

Na activity:

```kotlin
binding.editorView.onLayerSelected = viewModel::selectLayer
binding.editorView.onLayerEdited = viewModel::updateLayer
```

Adicionar `onBlankTouched` para `clearSelection` em vez de usar uma seleção inexistente.

- [ ] **Step 5: Compilar e validar a Etapa 3**

Run: `./gradlew testDebugUnitTest assembleDebug`

Expected: todos os testes, inclusive cruzamento angular, aprovados; APK compilado.

Verificação visual: tocar uma camada inclinada dentro e fora dos limites, arrastar sem saltos, aplicar pinça/rotação e confirmar que os sliders acompanham os valores.

---

### Task 7: Etapa 4 — exportação PNG/JPG e galeria

**Files:**
- Create: `app/src/main/java/com/fiik/EditFlows/io/ImageExporter.kt`
- Modify: `app/src/main/AndroidManifest.xml`
- Modify: `app/src/main/java/com/fiik/EditFlows/MainActivity.kt`
- Modify: `app/src/main/res/values/strings.xml`

**Interfaces:**
- Consumes: `background`, `exportSnapshot`, `setBusy`, `TextRenderer`.
- Produces: `ExportFormat.PNG`, `ExportFormat.JPEG` e `ImageExporter.export(background, layers, format): Uri`.

- [ ] **Step 1: Implementar a composição em resolução original**

Definir:

```kotlin
enum class ExportFormat(val extension: String, val mimeType: String) {
    PNG("png", "image/png"),
    JPEG("jpg", "image/jpeg")
}

class ImageExporter(private val resolver: ContentResolver) {
    fun export(background: Bitmap, layers: List<TextLayer>, format: ExportFormat): Uri
}
```

`export` deve criar `Bitmap.ARGB_8888` com as dimensões exatas do fundo, desenhar o fundo em 0,0 e passar um `Canvas` ao `TextRenderer.drawVisible`. Usar `Bitmap.CompressFormat.PNG` com qualidade 100 ou JPEG com qualidade 95. Reciclar somente o bitmap de saída e os bitmaps do cache temporário do exportador; nunca reciclar o fundo da sessão.

- [ ] **Step 2: Publicar na MediaStore com limpeza em falha**

Nome: `Text3D_yyyyMMdd_HHmmss_SSS.ext` com `SimpleDateFormat` e `Locale.US`.

No Android 10+:

```kotlin
val values = ContentValues().apply {
    put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
    put(MediaStore.Images.Media.MIME_TYPE, format.mimeType)
    put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/Text3D Editor")
    put(MediaStore.Images.Media.IS_PENDING, 1)
}
```

Após escrita bem-sucedida, atualizar `IS_PENDING` para zero. No Android 8/9, criar `Pictures/Text3D Editor`, usar `DATA` com o arquivo de destino e inserir em `MediaStore.Images.Media.EXTERNAL_CONTENT_URI`.

Envolver abertura/compressão/escrita em tratamento que fecha streams e executa `resolver.delete(uri, null, null)` se houver falha. Lançar `IOException` quando `insert`, `openOutputStream` ou `compress` não tiver sucesso.

Adicionar somente:

```xml
<uses-permission
    android:name="android.permission.WRITE_EXTERNAL_STORAGE"
    android:maxSdkVersion="28" />
```

- [ ] **Step 3: Ligar formato, permissão legada e trabalho assíncrono**

`exportButton` abre `AlertDialog` com “PNG — sem perdas” e “JPG — qualidade 95”. Exigir imagem carregada. Em API 28 ou inferior, solicitar `WRITE_EXTERNAL_STORAGE` por `ActivityResultContracts.RequestPermission`; negativa mostra mensagem sem iniciar escrita.

Executar em executor com instantâneo:

```kotlin
val background = viewModel.background ?: return
val layers = viewModel.exportSnapshot()
val uri = ImageExporter(contentResolver).export(background, layers, format)
```

Bloquear importação/exportação durante I/O com `setBusy(true)` e reabilitar em `finally`. Mostrar URI salva apenas como mensagem “Imagem salva na galeria”; erros de I/O e `OutOfMemoryError` devem ter mensagens distintas e não limpar camadas.

- [ ] **Step 4: Compilar e validar a Etapa 4**

Run: `./gradlew testDebugUnitTest assembleDebug`

Expected: testes aprovados e APK compilado.

Verificação visual: abrir os dois arquivos na galeria, conferir dimensões e comparar com a prévia. Confirmar que seleção e botões não aparecem, camadas ocultas não são exportadas e falha de permissão não apaga a edição.

---

### Task 8: Robustez, desempenho e entrega verificada

**Files:**
- Modify: `app/src/main/java/com/fiik/EditFlows/render/TextRenderer.kt`
- Modify: `app/src/main/java/com/fiik/EditFlows/io/ImageImporter.kt`
- Modify: `app/src/main/java/com/fiik/EditFlows/MainActivity.kt`
- Create: `docs/manual-verification.md`
- Create: `README.md`

**Interfaces:**
- Consumes: todas as anteriores.
- Produces: build final, instruções AndroidIDE e registro explícito das verificações que dependem de dispositivo.

- [ ] **Step 1: Revisar cache e ciclo de vida dos bitmaps**

Garantir que mudanças de posição/3D reutilizem o raster e que alterações de estilo substituam apenas a entrada afetada. Reciclar bitmaps de cache substituídos somente quando não estiverem em uso no thread atual. Em exportação, usar um `TextRenderer` separado e liberar seu cache no `finally`. Não reciclar o bitmap de fundo durante importação/exportação concorrente.

Confirmar que callbacks do executor verificam `isDestroyed` antes de tocar views e que a activity fecha o executor em `onDestroy`. O `ViewModel` conserva a composição na rotação.

- [ ] **Step 2: Revisar falhas e concorrência**

Verificar estes caminhos no código:

- URI inacessível, formato inválido e bitmap nulo retornam erro sem substituir a composição.
- `OutOfMemoryError` na importação/exportação mostra erro e não fecha o app pela via esperada.
- Permissão negada não chama exportação.
- Falha após `MediaStore.insert` remove entrada pendente.
- Edição durante exportação altera somente a próxima composição, pois a atual usa lista imutável copiada.
- Valores programáticos de sliders e campos não reentram nos listeners.
- App funciona sem permissão de internet.

- [ ] **Step 3: Documentar build e verificação manual**

`README.md` deve informar package, requisitos JDK 17/SDK 34, abertura pela raiz no AndroidIDE, comandos:

```bash
./gradlew testDebugUnitTest assembleDebug
```

e local do APK: `app/build/outputs/apk/debug/app-debug.apk`.

`docs/manual-verification.md` deve listar individualmente importação EXIF, X/Y/Z, profundidade, perspectiva, múltiplas camadas, todas as operações da linha do tempo, cada ferramenta de texto/estilo, toque transformado, gestos, PNG, JPG, resolução, galeria e permissões Android 8/9. Cada item deve registrar executado ou não executado; build local não pode marcar itens visuais como aprovados.

- [ ] **Step 4: Executar a verificação final completa**

```bash
./gradlew clean testDebugUnitTest lintDebug assembleDebug
```

Expected: `BUILD SUCCESSFUL`, testes aprovados, nenhum erro de lint e APK debug gerado. Se houver falha, escrever primeiro um teste de regressão para erro de lógica, corrigi-lo e repetir todo o comando.

- [ ] **Step 5: Revisar cobertura da especificação**

Comparar o resultado com todas as seções da especificação. Não declarar conclusão visual sem dispositivo. Entregar um resumo contendo: funcionalidades implementadas, comandos realmente executados, resultados, caminho do APK e verificações manuais restantes.

## Plan Self-Review

- Cobertura: Tasks 1–3 implementam a Etapa 1; Task 4 a Etapa 2; Tasks 5–6 a Etapa 3; Tasks 7–8 a Etapa 4 e robustez.
- Consistência: `updateLayer` e `updateSelected` usam cópias de `TextLayer`; `snapshot` alimenta a exportação; `TextRenderer` é único na prévia e saída; a ordem interna inferior→superior é preservada.
- Limites: nenhuma persistência de projeto, animação, vídeo, fonte remota, OpenGL ou WebView foi adicionada.
- Verificação: toda regra isolável possui teste anterior à implementação; integrações Android usam a exceção expressamente autorizada pelo usuário.
