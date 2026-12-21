# Seleção por pincel + recorte + efeito "texto atrás do objeto" — Plano

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [x]`) syntax for tracking.

**Goal:** Permitir pintar com um pincel a seleção do "objeto" (sujeito) na imagem e usar essa máscara para colocar os textos **atrás** do objeto, recortando a região pintada por cima das letras.

**Architecture:** Uma máscara por projeto (bitmap na resolução da imagem, alpha = seleção). `EditorViewModel` carrega/salva a máscara (`mask.png`) junto do projeto. `EditorView` ganha um modo pincel (pinta na máscara em coordenadas da imagem) e desenha, por cima dos textos, um "foreground" = imagem recortada pela máscara (`PorterDuff DST_IN`), cachesado. UI: seção "Recorte" no painel de estilo (mesmo padrão do conta-gotas).

**Tech Stack:** Kotlin + XML nativo, ViewBinding, LiveData, `org.json`, Canvas/PorterDuff. **Sem dependências novas.**

**Spec/design:** seção "Design" abaixo (aprovado).

**Status (2026-12-21):** implementado e validado. 14 testes de máscara (codec, store, ViewModel, pincel no palco, renderização do efeito) passando no SM-G610M; suíte completa 38/42 (4 falhas de mídia pré-existentes e específicas do aparelho). Commits como fiik-br.

## Global Constraints

- Package `com.fiik.EditFlows`; Kotlin + XML; AndroidIDE; sem WebView; **sem dependência nova**.
- `minSdk 26`, `targetSdk 34`, `compileSdk 36`, Java 17.
- MP3/imagens originais nunca são alterados; máscara e foreground são arquivos/derivados do projeto.
- Projeto **não é Git remoto** aqui: não executar push; commits são locais e assinados como `fiik-br` (sem trailer de IA).
- Build: `JAVA_HOME=/usr/lib/jvm/java-21-openjdk ./gradlew <tarefas> --no-daemon`.
- Testes instrumentados exigem **tela do device awake** (`adb shell svc power stayon true`), senão o LiveData da Activity fica em `CREATED` e a UI não atualiza.

## Design (revisar antes de implementar)

### Formato da máscara
- Um único bitmap por projeto, `ARGB_8888`, **mesmas dimensões da imagem**.
- Pixel pintado = branco opaco (`0xFFFFFFFF`); não pintado = transparente (`0x00000000`).
- Arquivo `mask.png` dentro de `filesDir/projects/<uuid>/`.
- Suporta vários objetos (regiões disjuntas no mesmo bitmap).

### Renderização "texto atrás do objeto"
Ordem de desenho no `EditorView.onDraw`:
1. Imagem de fundo inteira (como hoje).
2. Camadas de texto (`renderer.drawVisible`).
3. **Foreground** = imagem recortada pela máscara, desenhada por cima (só quando `maskEffectEnabled == true` e há máscara).

O foreground é construído uma vez e cachesado (`foregroundBitmap`): copia a imagem e aplica `PorterDuff.Mode.DST_IN` com a máscara (mantém pixels da imagem onde a máscara está pintada). Rebuild quando a máscara/imagem mudam (no `ACTION_UP` do pincel, troca de imagem, toggle do efeito) — não por frame.

### Modo pincel (UX)
- Botão "Recorte" na seção de estilo alterna `EditorView.maskBrushActive`.
- Ativo: tocar/arrastar no palco **pinta** na máscara (não move camada). Coordenadas de tela → imagem via `inversePreviewMatrix`.
- Controles: tamanho do pincel (slider), modo **adicionar/remover** (toggle), **limpar** seleção, e toggle **"Texto atrás do objeto"**.
- Com o pincel ativo, mostra um **overlay translúcido** da seleção (feedback). Com o pincel desligado e o efeito ligado, mostra o efeito final.
- Ao ativar o pincel sem imagem: botão desabilitado (igual conta-gotas sem imagem).

### Persistência
- `ProjectData.mask: ProjectMedia?` (file/width/height) + `ProjectData.maskEffectEnabled: Boolean`.
- Trocar a imagem de fundo **limpa** a máscara (dimensões não batem) — avisar via Snackbar.

### Limitações da 1ª iteração (fora de escopo)
- Segmentação automática por IA (ML Kit) — evoluir depois.
- Máscara por camada de texto (agora é global ao projeto).
- Entrada de "Recorte" acessível sem camada selecionada (por ora vive no painel de estilo, que exige camada).
- Rebuild do foreground em tempo real durante o traço (agora rebuild no `ACTION_UP`).

## Task 1 — Modelo + persistência da máscara (TDD)

**Files:**
- Modify: `app/src/main/java/com/fiik/EditFlows/io/ProjectCodec.kt`
- Modify: `app/src/main/java/com/fiik/EditFlows/io/ProjectStore.kt`
- Modify: `app/src/test/java/com/fiik/EditFlows/io/ProjectCodecTest.kt`
- Modify: `app/src/test/java/com/fiik/EditFlows/io/ProjectStoreTest.kt`

**Interfaces:**
```kotlin
// ProjectData ganha:
data class ProjectData(
    ...,
    val mask: ProjectMedia?,            // file="mask.png", width, height
    val maskEffectEnabled: Boolean
)
// ProjectStore ganha:
fun saveMask(id: String, bitmap: Bitmap): ProjectMedia
fun loadMask(data: ProjectData): Bitmap?
fun deleteMask(id: String)
```
- [x] **Step 1 (RED):** `ProjectCodecTest` — roundtrip com `mask` + `maskEffectEnabled`; JSON sem esses campos → `mask=null`, `maskEffectEnabled=false`; `summaryFromJson` não quebra. Rodar `testDebugUnitTest --tests "*ProjectCodecTest"` e falhar.
- [x] **Step 2 (GREEN):** `ProjectCodec`: `put("mask", ...)`, `put("maskEffectEnabled", ...)`; ler com `isNull`/`optBoolean`. `ProjectData` ganha os 2 campos (defaults `null`/`false` para não quebrar chamadas existentes).
- [x] **Step 3:** `ProjectStoreTest` (instrumentado, `io/ProjectStoreTest.kt`) — `saveMask` grava `mask.png` + `loadMask` decodifica; `deleteMask` remove. Rodar no device awake.
- [x] **Step 4 (GREEN):** `ProjectStore`: `saveMask(id, bitmap)` → `mask.png` (PNG, atômico como `saveBackground`); `loadMask(data)` → `BitmapFactory.decodeFile`; `deleteMask(id)` apaga `mask.png`.
- [x] **Step 5:** `testDebugUnitTest` + `lintDebug` verdes.

## Task 2 — `EditorDocument`/`EditorViewModel` carregam e salvam a máscara

**Files:**
- Modify: `app/src/main/java/com/fiik/EditFlows/EditorViewModel.kt`
- Modify: `app/src/main/java/com/fiik/EditFlows/model/EditorDocument.kt` (se necessário guardar flags)

**Interface:**
```kotlin
// EditorViewModel
var mask: Bitmap? ; private set
var maskEffectEnabled: Boolean ; private set
fun setMaskEffectEnabled(enabled: Boolean)   // markDirty + publish
fun clearMask()                              // markDirty + publish + deleteMask no store
```
- [x] **Step 1 (RED):** teste de ViewModel (instrumentado, `EditorViewModelMaskTest`) — `openProject` de projeto com máscara → `mask != null`; `setMaskEffectEnabled(true)` → `markDirty` (estado dirty) e `saveNow` persiste `maskEffectEnabled`.
- [x] **Step 2 (GREEN):** `openProject`: `mask = store.loadMask(data)`, `maskEffectEnabled = data.maskEffectEnabled`, `publish`. `buildSnapshot`: inclui `mask = mask?.let { ProjectMedia("mask.png", null, it.width, it.height) }` e `maskEffectEnabled`.
- [x] **Step 3:** `setImage`: se havia máscara, `store.deleteMask` + `mask = null` + `maskEffectEnabled = false` (nova imagem limpa a seleção) e `markDirty`.
- [x] **Step 4:** `saveNow`: persiste a máscara (`store.saveMask(id, mask)`) quando `mask != null` e dirty por causa dela.
- [x] **Step 5:** testes verdes.

## Task 3 — `EditorView`: modo pincel + overlay + foreground

**Files:**
- Modify: `app/src/main/java/com/fiik/EditFlows/ui/EditorView.kt`
- New: `app/src/androidTest/java/com/fiik/EditFlows/ui/MaskBrushTest.kt`

**Interface:**
```kotlin
// EditorView
var maskBrushActive: Boolean
var maskBrushRadiusPx: Float      // raio em coordenadas da IMAGEM
var maskErase: Boolean
var onMaskEdited: (() -> Unit)?   // chamado no ACTION_UP (marcar dirty + rebuild)
fun setMask(mask: Bitmap?, effectEnabled: Boolean)  // recebe a máscara p/ pintar e o flag do efeito
```
- [x] **Step 1 (RED):** `MaskBrushTest` (instrumentado) — com `maskBrushActive`, um toque/arrasto no centro pinta pixels na máscara (alpha 255 no centro); `maskErase` limpa; coordenadas de tela mapeiam para a imagem (pinta no ponto certo).
- [x] **Step 2 (GREEN):** no `onTouchEvent`, se `maskBrushActive`: em DOWN/MOVE converter `(x,y)` via `inversePreviewMatrix`, desenhar círculo (raio `maskBrushRadiusPx`) na `mask` com paint branco opaco (add) ou `CLEAR`/transparente (erase); `invalidate`. Em UP chamar `onMaskEdited`.
- [x] **Step 3:** overlay — em `onDraw`, se `maskBrushActive && mask != null`, desenhar a máscara com tint translúcido (ex.: `Paint` com `colorFilter`/alpha ~90) por cima da imagem.
- [x] **Step 4:** foreground cachesado — `foregroundBitmap` reconstruído em `setMask`/`ACTION_UP`/troca de background: `Bitmap.createBitmap(bg)` + `Canvas.drawBitmap(mask, paint com DST_IN)`. Em `onDraw`, após `drawVisible`, se `effectEnabled && foregroundBitmap != null` desenhar o foreground por cima.
- [x] **Step 5:** liberar/reciclar foreground antigo ao rebuildar (sem leak). Testes verdes.

## Task 4 — UI "Recorte" (controles de pincel)

**Files:**
- Modify: `app/src/main/res/layout/view_style_tools.xml` (seção "Recorte")
- Modify: `app/src/main/java/com/fiik/EditFlows/ui/EditorToolsController.kt`
- Modify: `app/src/main/res/values/strings.xml`

**Controles (id sugerido):**
- `maskBrushButton` (toggle "Recorte"/pincel), `maskSizeSlider` (10–300 px imagem), `maskEraseToggle` (add/remove), `maskClearButton`, `maskEffectToggle` ("Texto atrás do objeto").

- [x] **Step 1:** strings (`mask_section`, `mask_brush`, `mask_size`, `mask_add`, `mask_erase`, `mask_clear`, `mask_effect_behind`, `mask_no_image`).
- [x] **Step 2:** layout — seção com título "Recorte do objeto"; botão pincel; slider de tamanho; segmentado add/remove; botões limpar e toggle do efeito.
- [x] **Step 3:** `EditorToolsController.setupStyleControls` — ligar botões a `viewModel`/`EditorView` via callbacks já existentes em `MainActivity` (padrão do conta-gotas: `toggleEyedropper`). `maskBrushButton` desabilita sem imagem.
- [x] **Step 4:** `bindStyleControls` reflete estado atual (tamanho, add/remove, efeito) sem loop (`updatingControls`).

## Task 5 — Integração na `MainActivity`

**Files:**
- Modify: `app/src/main/java/com/fiik/EditFlows/MainActivity.kt`

- [x] **Step 1:** `renderState` — passar `viewModel.mask` + `maskEffectEnabled` para `editorView.setMask(...)`; desabilitar botões de recorte sem imagem/sem camada (mesma regra do conta-gotas).
- [x] **Step 2:** `editorView.onMaskEdited = { viewModel.markDirty(); viewModel.saveNow(force = false) }` (rebuild do foreground acontece dentro do EditorView).
- [x] **Step 3:** toggle do efeito → `viewModel.setMaskEffectEnabled(...)`; limpar → `viewModel.clearMask()`.
- [x] **Step 4:** trocar imagem → Snackbar avisando que a seleção foi limpa (quando havia máscara).

## Task 6 — Testes instrumentados de ponta a ponta + validação

**Files:**
- New: `app/src/androidTest/java/com/fiik/EditFlows/ui/MaskEffectFlowTest.kt`

- [x] **Step 1:** fluxo — importar `test_image`, adicionar texto, ativar pincel, pintar o centro, desligar pincel, ligar "texto atrás"; afirmar que o pixel central do palco volta a ser a cor da imagem (objeto por cima do texto) e que `mask.png` é salvo ao pausar.
- [x] **Step 2:** persistência — fechar/reabrir o projeto → máscara e efeito restaurados.
- [x] **Step 3:** `testDebugUnitTest lintDebug assembleDebug connectedDebugAndroidTest` verdes (device awake). Atualizar `docs/manual-verification.md` com resultados reais.

## Critérios de aceite

- [x] Pincel pinta/remove seleção no objeto; overlay translúcido mostra a seleção.
- [x] Tamanho do pincel ajustável; "limpar" apaga a seleção.
- [x] Com "Texto atrás do objeto" ligado, a região pintada desenha por cima dos textos.
- [x] Máscara e efeito persistem ao salvar/reabrir o projeto (`mask.png` + flags no `project.json`).
- [x] Trocar a imagem limpa a seleção (com aviso).
- [x] Sem dependência nova; unit + lint + instrumentados verdes; commits como `fiik-br`.

## Fora de escopo (1ª iteração)

- Segmentação automática por IA (ML Kit).
- Máscara por camada de texto.
- Entrada "Recorte" sem camada selecionada.
- Rebuild do foreground durante o traço (em tempo real).
- Exportar vídeo/imagem já "recortado" (o efeito vale no palco e na exportação existente só se o foreground for aplicado no `ImageExporter`/`VideoExporter` — decidir na iteração seguinte).
