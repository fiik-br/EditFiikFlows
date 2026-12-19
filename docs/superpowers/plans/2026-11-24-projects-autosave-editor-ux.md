# Projetos, autosave e melhorias do editor — Plano de Implementação

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Tela de projetos; editor com um projeto aberto; autosave a cada 5 s + ao sair com status visível; duração livre (1 s–60 min, padrão 10 s); correções dos crashes de slider; correção da UX de cores com conta-gotas; timeline mais fácil de tocar (alças maiores) e expandível.

**Architecture:** `ProjectsActivity` (launcher) + `MainActivity` (editor de um projeto). JSON via `org.json`. Armazenamento em `filesDir/projects/<uuid>/`. Autosave na thread principal → snapshot → IO executor. Sem dependências novas.

**Tech Stack:** Kotlin + XML nativo, ViewBinding, LiveData, JUnit 4 / AndroidX Test, `org.json:json:20240303` (testImplementation JVM).

**Spec:** `docs/superpowers/specs/2026-11-24-projects-autosave-editor-ux-design.md`

## Global Constraints

- Package `com.fiik.EditFlows`; Kotlin + XML; AndroidIDE; sem WebView; sem dependências novas.
- Duração: 1.000 ms a 3.600.000 ms; precisão 1 ms; padrão de projeto novo 10.000 ms.
- `AudioTrack.MIN_CLIP_MS = 100`; projeto mínimo 1.000 ms; MP3 original sempre intacto.
- Não use `git` em momento algum. Checkpoints = testes verdes + build.
- Build: `JAVA_HOME=/usr/lib/jvm/java-21-openjdk ./gradlew <tarefas> --no-daemon`.

## Task 1 - [x] — `EditorDocument` e janela de duração (TDD)

**Files:**
- Modify: `app/src/main/java/com/fiik/EditFlows/model/EditorDocument.kt`
- Modify: `app/src/test/java/com/fiik/EditFlows/model/EditorDocumentTest.kt`
- Modify: `app/src/test/java/com/fiik/EditFlows/model/TextLayerTest.kt` (se necessário)

**Steps:**
1. Testes que falham: duração padrão igual 10.000; `resetImage` não zera duração/áudio; `setDuration` funciona sem imagem e respeita min/max; clips são clamped a 10 s.
2. `EditorDocument`: `DEFAULT_DURATION_MS = 10_000L`; `resetImage(w, h)` remove `durationMs = ...` e `audio = null` (os valores antigos se mantêm); `setDuration` remove `if (!hasImage) return false`.
3. Atualizar `EditorDocumentTest`: linha 118 `clip edits respect minimum length and project bounds` — duração padrão agora 10.000, então `updateClip(1L, 9000L, 100L)` espera start 9.800, end 10.000.

## Task 2 - [x] — `DurationInput` (parser/formato puro, TDD)

**Files:**
- New: `app/src/main/java/com/fiik/EditFlows/model/DurationInput.kt`
- New: `app/src/test/java/com/fiik/EditFlows/model/DurationInputTest.kt`

**Interface:**
```kotlin
object DurationInput {
    fun parse(minutes: String, seconds: String): Long?  // null se inválido/fora de [1s, 60min]
    fun format(durationMs: Long): Pair<String, String>  // (minutos, segundos) para preencher os campos
    fun formatSummary(durationMs: Long): String         // usa TimeFormat.clock
}
```
**Steps:** testes (`parse("0","10")` → 10.000; `parse("1","0")` → 60.000; `parse("0","0.5")` → 500; limites: `parse("0","0")` → null, `parse("60","0")` → null, use `DurationInput.MIN_MS`/`MAX_MS`); implementar. Aceita vírgula e ponto; duração padrão externa fica em `EditorDocument`.

## Task 3 - [x] — `ProjectCodec` (serialização JSON, TDD)

**Files:**
- New: `app/src/main/java/com/fiik/EditFlows/io/ProjectCodec.kt`
- New: `app/src/test/java/com/fiik/EditFlows/io/ProjectCodecTest.kt`

**Interface:**
```kotlin
data class ProjectMedia(val file: String, val originalName: String?, val width: Int, val height: Int)
data class ProjectAudio(
    val file: String, val name: String, val startMs: Long, val segments: List<AudioSegment>,
    val sourceDurationMs: Long, val volume: Float, val peaks: List<Float>
)
data class ProjectData(
    val id: String, val name: String, val createdAt: Long, val updatedAt: Long,
    val durationMs: Long, val playheadMs: Long, val selectedId: Long?,
    val image: ProjectMedia?, val audio: ProjectAudio?, val layers: List<TextLayer>
)
data class ProjectSummary(
    val id: String, val name: String, val updatedAt: Long, val durationMs: Long,
    val hasImage: Boolean, val thumbnailFile: String?
)

object ProjectCodec {
    fun toJson(data: ProjectData): String
    fun fromJson(id: String, json: String): ProjectData?
    fun summaryFromJson(id: String, json: String): ProjectSummary?
    fun version(data: ProjectData): Int = 1
}
```
**Layout:** `filesDir/projects/<id>/project.json`, `background.<ext>`, `thumb.jpg`, `audio.<ext>`.
**Steps:**
1. Testes JVM: roundtrip completo com `TextLayer` aninhados (keyframes, efeitos); campos ausentes → sucesso com valores padrão; JSON inválido → null; `summaryFromJson` extrai nome/duração/thumb; campos opcionais: image/audio/selectedId null.
2. Implementar com `org.json`; floats são lidos como Double e convertidos para Float; enums lidos pelo nome com fallback (`LayerTextAlign.valueOf` + `runCatching`).
3. Sobreviver a JSON sem os campos "version"/"durationMs"? Tolerante: use `optLong`/`optString` com defaults sensatos.

## Task 4 - [x] — `ProjectStore` (sistema de arquivos, TDD)

**Files:**
- New: `app/src/main/java/com/fiik/EditFlows/io/ProjectStore.kt`
- New: `app/src/test/java/com/fiik/EditFlows/io/ProjectStoreTest.kt`

**Interface:**
```kotlin
class ProjectStore(root: File) {
    constructor(context: Context)
    fun create(name: String, durationMs: Long): ProjectData
    fun list(): List<ProjectSummary>          // ordenado por updatedAt desc; inválidas ignoradas
    fun load(id: String): ProjectData?
    fun save(data: ProjectData)               // atomicamente: project.json.tmp → ATOMIC_MOVE + REPLACE_EXISTING
    fun rename(id: String, name: String): Boolean
    fun duplicate(id: String): ProjectData?   // copia arquivos, reescreve id/nome/datas
    fun delete(id: String): Boolean           // recursivamente
    fun saveBackground(id: String, bitmap: Bitmap): ProjectMedia
    fun copyAudio(id: String, source: Uri): File?
    fun deleteAudio(id: String)
    fun loadBackground(data: ProjectData): Bitmap?
    fun thumbnailFile(summary: ProjectSummary): File?
}
```
**Steps:**
1. Testes: criar projeto → JSON + pasta; `list` ordenada; `save`/`load` roundtrip (dados incluindo ImageByte na memória? Use nomes de arquivo); `rename`; `duplicate`; `delete`; `saveBackground` gera thumb.jpg 420×236 centralizado; `copyAudio` copia stream → `audio.mp3`; `loadBackground` decodifica `background.jpg`.
2. Implementar: `save` grava `project.json` atomicamente; `list` lê todas as pastas e filtra inválidas; `duplicate` cópia de arquivos via `File.copyTo`.
3. Dependência: `org.json:json:20240303` só em `testImplementation` (já no `build.gradle` ou adicionar).

## Task 5 - [x] — `ProjectsActivity` + layouts

**Files:**
- New: `app/src/main/java/com/fiik/EditFlows/ProjectsActivity.kt`
- New: `app/src/main/java/com/fiik/EditFlows/ProjectAdapter.kt`
- New: `app/src/main/res/layout/activity_projects.xml`, `app/src/main/res/layout/item_project.xml`
- Modify: `app/src/main/AndroidManifest.xml` (mover o launcher para `.ProjectsActivity`; `MainActivity` fica sem exported-launcher; manter `windowSoftInputMode`).
- New: `app/src/androidTest/java/com/fiik/EditFlows/ui/ProjectsFlowTest.kt` (validação final; falha aprovisionada até reconectado ao adb).

**Interface (adapter):**
```kotlin
class ProjectAdapter(private val onOpen: (String) -> Unit,
                     private val onDelete: (String) -> Unit) : ListAdapter<ProjectSummary, ViewHolder>(DiffCallback())
```
**Steps:**
1. `activity_projects.xml`: RecyclerView + FAB “Novo projeto” + cabeçalho. `item_project.xml`: thumbnail 16:9 + nome + “X h.MM s.TTs” + overflow menu (Renomear/Excluir).
2. Adapter com DiffUtil; thumbnails em `Executors` singleThread + `LruCache` — testáveis? Sem teste para thumbnail, é UI.
3. `ProjectsActivity`: carrega lista em `onResume`; novo projeto → dialog(nome + atalhos 10 s/30 s/1 min/3 min) → create + open (`MainActivity.EXTRA_PROJECT_ID`); open toca cartão; renomear/excluir com confirmação; overflow menu.
4. `ProjectStore` com `Context.filesDir/projects/`.

## Task 6 - [x] — `EditorViewModel`: abrir/restaurar projeto, status de salvamento

**Files:**
- Modify: `app/src/main/java/com/fiik/EditFlows/EditorViewModel.kt`
- Modify: `app/src/test/java/com/fiik/EditFlows/ui/EditorFlowTest.kt`

**Interface:**
```kotlin
data class ProjectSaveState {
    val status: Int            // R.string: idle/saving/saved/error
    val savedAtMs: Long?
}
data class EditorUiState(
    ...,
    val projectName: String? = null,
    val projectReady: Boolean = false,
    val saveState: ProjectSaveState = ProjectSaveState(idle)
)
class EditorViewModel(application: Application) {
    fun openProject(id: String)                 // IO: load + decode bg; Main thread: restore + publish(projectReady)
    fun saveNow(force: Boolean)                 // main: snapshot → IO: serialize+write → update saveState
    fun markDirty()                             // chamado em edições; não em setPlayhead
    fun onAppPause()                            // saveNow(force = true)
}
```
**Steps:**
1. `EditorDocument.restore(imageWidth, imageHeight, durationMs, layers, audio, selectedId)` — valida e sanitiza; restaura `nextId`. Implementar em `EditorDocument` + teste unitário.
2. `EditorViewModel.openProject(id)`: snapshot Main (playhead/selected), `executeIo { load + loadBackground }` → post `restore(...)`, publish com `projectReady`.
3. `saveNow(force)`: snapshot Main → IO: `ProjectCodec.toJson + save` → update state.
4. Dirty tracking: `markDirty()` chamado em `updateLayer/rename/duplicate/delete/move/setVisible/updateClip/addKeyframe/removeKeyframe/setAudio/updateAudio/updateEffect/updateSelected`; timer de 5.000 ms criado em `onResume`/`onStart`, cancelado em `onPause`.
5. `onPause()` → `saveNow(force = true)`.
6. `setImage` → `document.resetImage(w, h)` (duração preservada agora).
7. Testes: `EditorFlowTest` (existing) atualizado: espera `projectReady`/estado inicial com `hasImage=false`, duração 10.000.

## Task 7 - [x] — `MainActivity` (editor de projeto + header)

**Files:**
- Modify: `app/src/main/java/com/fiik/EditFlows/MainActivity.kt`
- Modify: `app/src/main/res/layout/activity_main.xml` (header: volta, nome do projeto, status de salvamento, spinner `durationButton` segue `state.durationMs`)
- Modify: `app/src/main/res/menu/keyframe_actions.xml`? Não — só tocar: `binding.timelinePanel.durationButton.text` via `TimeFormat.clock(state.durationMs)`.

**Steps:**
1. `onCreate`: ler `EXTRA_PROJECT_ID`; sem ID (testes/legado) → `viewModel.createProject(10_000)`; abrir `openProject(id)`.
2. Header: botão volta (`finish()`) → `onPause` força save.
3. Nome do projeto + status de salvamento: observer de `EditorUiState` atualiza `saveStatusText` (“Salvando…”/“Salvo HH:mm:ss”/“Falha ao salvar”) — `R.string.save_status_*`.
4. Importação de imagem: gravar bg + thumb no projeto via `ProjectStore.saveBackground` + `document.update(imageWidth...)` + `saveNow(force)` — preservando duração e áudio.
5. Importação de áudio: `copyAudio` → metadados/peaks → `viewModel.setAudio` → `saveNow(force)`.
6. Controles desativados até `projectReady`.

## Task 8 - [x] — Diálogo de duração (substitui slider)

**Files:**
- Modify: `app/src/main/java/com/fiik/EditFlows/MainActivity.kt` (`showDurationDialog`)
- Modify: `app/src/main/res/values/strings.xml` (`duration_minutes`, `duration_seconds`)

**Interface:**
```kotlin
object DurationInput {
    fun parse(minutes: String, seconds: String): Long?   // ms em [1.000, 3.600.000]
    fun format(durationMs: Long): Pair<String, String>   // preenche os campos
    fun formatSummary(durationMs: Long): String          // "Duração: 0:10" via TimeFormat
}
```
**Steps:**
1. Teste JVM de `DurationInput` (TDD, Task 2).
2. Dialogo: dois campos EditText (minutos/segundos); atalhos rápidos 10 s/30 s/1 min/3 min (botões); botão "usar duração da música" quando existir áudio.
3. “Aplicar”: `parse` → `viewModel.setDuration(ms)`; inválido → `Snackbar`.
4. `EditorDocument.setDuration` — sem projeto de imagem, sem playhead fora do projeto (remove `require`).
5. Expandir música: `EditorDocument.setAudio` já expande projeto (existente); aplicar atalhos de duração: use música como base se ativa (“usar duração da música”).

## Task 9 - [x] — Correções de crash dos sliders

**Files:**
- Modify: `app/src/main/java/com/fiik/EditFlows/ui/EffectsToolsController.kt`
- Modify: `app/src/main/java/com/fiik/EditFlows/MainActivity.kt` (`showVolumeDialog`)

**Steps:**
1. `EffectsToolsController`: remover `stepSize = 0.1f` dos sliders (contínuos); alinhar labels a `TimeFormat.clock`.
2. Add sliders: `valueFrom=0f, valueTo=maxSeconds`; use `RoundingMode` via `Math.round`; garantir `value <= valueTo` antes de atribuir (usar `Slider.setValueSafely`-like).
3. Volume: `valueFrom=0f, valueTo=100f, stepSize=1f`, arredondamento com `roundToInt`.
4. Testes instrumentados (`EffectsFlowTest`): adicionar Digitação com playhead em 3.236 ms → dialog não crasha; abrir duração (removido no T8) — manter teste de volume/effects.

## Task 1 - [x]0 — Cores do texto: labels + hex vivo + teste de pixel

**Files:**
- Modify: `app/src/main/res/layout/view_style_tools.xml` (rótulos acima de “Cor do texto” e “Cor do contorno”; ids `colorTitle`/`outlineColorTitle`).
- Modify: `app/src/main/java/com/fiik/EditFlows/ui/EditorToolsController.kt` (bindStyleControls).
- Modify: `app/src/main/java/com/fiik/EditFlows/color/ColorPickerDialog.kt` (parâmetro `title`), `dialog_color_picker.xml` — sem alteração estrutural.
- Modify: `app/src/androidTest/java/com/fiik/EditFlows/ui/ColorPickerFlowTest.kt` (títulos “Cor do texto”/“Cor do contorno”) e novo `ColorPixelTest.kt`.

**Steps:**
1. Rótulos: add `TextView(id)` no layout; controles de prévia em destaque (visibilidade/opacidade).
2. `EditorToolsController.bindStyleControls`: definir `colorTitle.text = "Cor do texto"`, `outlineColorTitle.text = "Cor do contorno"`.
3. Hex vivo: `doAfterTextChanged` no `colorInput` (com guard `updatingControls` já existente): se parse válido → `viewModel.updateSelected { it.copy(color = ...) }`; erro apenas se `length >= 8` e inválido.
4. Teste de regressão (instrumentado): aplicar `#FFF44336` → amostrar pixels do `EditorView` → exigir pixels avermelhados no centro.
5. Teste de pixel: decode `test_image` de `androidTest/res/raw`, calcular cor do pixel central, tocar centro do palco, exigir hex matching.

## Task 1 - [x]1 — Conta-gotas no palco

**Files:**
- Modify: `app/src/main/java/com/fiik/EditFlows/ui/EditorView.kt` (propriedade `eyedropperActive` + amostragem via `inversePreviewMatrix`).
- Modify: `app/src/main/java/com/fiik/EditFlows/MainActivity.kt` (botão `eyedropperButton` na `view_style_tools` → toggle + Snackbar).
- Modify: `app/src/main/res/layout/view_style_tools.xml` (botão “Conta-gotas” ao lado do seletor de cor do texto).
- Modify: `app/src/main/res/values/strings.xml`.
- Modify: `app/src/androidTest/java/com/fiik/EditFlows/ui/ColorPickerFlowTest.kt` ou novo `EyeDropperTest.kt`.

**Interface:**
```kotlin
// EditorView
var eyedropperActive: Boolean
fun sampleAt(screenX: Float, screenY: Float): Int?   // pixel do fundo (alpha 0 → opaco)
```
**Steps:**
1. `EditorView.eyedropperActive = true` → cursor/hint no cursor do palco.
2. Toque no palco: `hitTest`; se bitmap != null → `sampleAt` → callback `onPixelSampled: (Int) -> Unit` no `EditorView` (configurado pelo MainActivity).
3. Aplica imediatamente na camada selecionada (`updateSelected { it.copy(color = c) }`) e no hex; botão aplica de novo — desativa o modo.
4. Sem imagem ou sem camada selecionada: botão desabilitado.

## Task 1 - [x]2 — Timeline: alças maiores + modo expandido

**Files:**
- Modify: `app/src/main/java/com/fiik/EditFlows/ui/TimelineView.kt`
- Modify: `app/src/main/java/com/fiik/EditFlows/ui/TimelineView.kt` (estado expandido em `onSaveInstanceState`)
- Modify: `app/src/main/res/layout/view_timeline.xml` (botão de expandir/recolher)
- New: `app/src/androidTest/java/com/fiik/EditFlows/ui/TimelineExpandTest.kt` (altura alterna + conteúdo desenha).

**Interface:**
```kotlin
var isExpanded: Boolean                       // alterna via botão; altura: 168dp ↔ 280dp
var expandedHeightDp: Int = 280               // publico? mantém privado + fun setExpanded(Boolean)
```
**Steps:**
1. Alças: clipe 22 dp (`clipInset`), áudio 18 dp, playhead 24 dp, diamante 18 dp; área visível dos clipes em selecionados (3 dp nas bordas) — implementado em `drawClips`.
2. Expansão: `setExpanded(true/false)`; `requestLayout`; `rulerHeight` e `rowHeight` multiplicados por 1.35 no modo expandido (mais 3–4 faixas visíveis).
3. Estado em `View.onSaveInstanceState`/`restoreInstanceState` — `onSaveInstanceState` chamado via `saveRestoredState`; estado em `activity`? Keep: `override fun onSaveInstanceState(out: SparseArray<Parcelable>)` e `onRestoreInstanceState`.
4. Teste: medir a altura com e sem expandido, toggle, e verificar `onDraw` não crasha e playhead desenha.

## Task 1 - [x]3 — Validação final

**Files:**
- New: `docs/manual-verification.md` — atualizado com resultados reais do dispositivo.

**Steps:**
1. `JAVA_HOME=/usr/lib/jvm/java-21-openjdk ./gradlew testDebugUnitTest lintDebug assembleDebug connectedDebugAndroidTest --no-daemon` — a parte instrumentada é marcada como pendente até o dispositivo retornar ao adb.
2. Instalar `app/build/outputs/apk/debug/app-debug.apk` em ZF523HV8TN.
3. Registrar em `docs/manual-verification.md`: criar projeto, salvar ao pausar, reabrir, Digest/theme editável, duração digitada, Digitação em playhead 3.236 s, timeline expandida.

## Critérios de aceite

- [ ] App abre em `ProjectsActivity`; lista vazia + FAB.
- [ ] Novo projeto: nome + atalhos de duração (10 s/30 s/1 min/3 min) + 10 s default.
- [ ] Abre `MainActivity` com `EXTRA_PROJECT_ID`; sem id (testes) → projeto novo de 10 s.
- [ ] Voltar salva; status “Salvando…”/“Salvo” visível.
- [ ] Edição atualiza JSON a cada 5 s e ao pausar (dirty só em edições).
- [ ] Duração digitável (min/seg, 1 s–60 min); importar imagem não volta duração.
- [ ] Digitação em playhead fracionário (3.236) sem crash.
- [ ] Conta-gotas aplica cor do pixel ao texto selecionado; cancelar volta.
- [ ] Timeline expandida e alças maiores (ex.: área de toque de trilha de áudio 18 dp).
- [ ] Suíte verde: `testDebugUnitTest`, `lintDebug` e APK instalado.
