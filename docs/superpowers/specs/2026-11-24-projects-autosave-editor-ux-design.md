# Projetos, autosave e melhorias do editor — Design

**Data:** 2026-11-24
**Status:** aprovado para planejamento
**Aplicação:** Text3D Editor (`com.fiik.EditFlows`)

## Objetivo

Transformar o editor em um app com múltiplos projetos persistentes, salvamento automático a cada 5 segundos e correções de usabilidade que hoje impedem o uso normal:

- tela inicial de projetos;
- persistência local completa (imagem, áudio, textos, animações e efeitos);
- autosave sem botão de salvar;
- duração de projeto livre e digitável;
- correção do crash ao adicionar Digitação e ao abrir a duração;
- timeline com alças maiores e modo expandido.

## Decisões de arquitetura

### Abordagem escolhida

Duas Activities e armazenamento em arquivos internos:

- `ProjectsActivity` — launcher e lista de projetos;
- `MainActivity` — editor de um projeto específico;
- `filesDir/projects/<uuid>/` — pasta autocontida por projeto;
- JSON via `org.json` (sem Gson/Room);
- cópia de imagem e áudio para dentro do projeto.

Alternativas descartadas:

- **Tela única com fragments:** misturaria lista e editor em uma Activity que já tem 942 linhas.
- **Room + arquivos:** adiciona banco, migrações e complexidade sem ganho para dezenas de projetos.

### Dependências

- Produção: nenhuma dependência nova. `RecyclerView` já vem transitivamente do Material; será fixado em `androidx.recyclerview:recyclerview:1.3.2` (já presente no cache).
- Teste JVM: `org.json:json:20240303` como `testImplementation`, para testar o codec JSON sem dispositivo.

## Estrutura de armazenamento

```
filesDir/projects/<uuid>/
├── project.json
├── background.png | background.jpg
├── thumb.jpg
└── audio.<ext>
```

### `project.json`

Versão 1, com campos opcionais lidos de forma tolerante:

```json
{
  "version": 1,
  "name": "Meu projeto",
  "createdAt": 0,
  "updatedAt": 0,
  "durationMs": 10000,
  "playheadMs": 0,
  "selectedId": 1,
  "image": {
    "file": "background.jpg",
    "originalName": "foto.jpg",
    "width": 1920,
    "height": 1080
  },
  "audio": {
    "file": "audio.mp3",
    "name": "música",
    "startMs": 0,
    "segments": [{ "sourceStartMs": 0, "durationMs": 10000 }],
    "sourceDurationMs": 10000,
    "volume": 1.0,
    "peaks": [0.1, 0.8]
  },
  "layers": [
    {
      "id": 1,
      "name": "Texto 1",
      "text": "Olá",
      "fontFamily": "sans-serif",
      "textSizePx": 120.0,
      "color": -1,
      "alignment": "CENTER",
      "bold": false,
      "italic": false,
      "outlineWidthPx": 0.0,
      "outlineColor": -16777216,
      "shadow": false,
      "opacity": 1.0,
      "letterSpacingEm": 0.0,
      "xPx": 960.0,
      "yPx": 540.0,
      "scale": 1.0,
      "rotationX": 0.0,
      "rotationY": 0.0,
      "rotationZ": 0.0,
      "depthPx": 0.0,
      "perspectivePx": 1080.0,
      "startTimeMs": 0,
      "endTimeMs": 10000,
      "visible": true,
      "keyframes": [
        {
          "timeMs": 0,
          "xPx": 960.0,
          "yPx": 540.0,
          "scale": 1.0,
          "rotationX": 0.0,
          "rotationY": 0.0,
          "rotationZ": 0.0,
          "depthPx": 0.0,
          "opacity": 1.0
        }
      ],
      "effects": [
        {
          "id": 1,
          "type": "TYPEWRITER",
          "startMs": 0,
          "durationMs": 3000,
          "enabled": true
        }
      ]
    }
  ]
}
```

Regras:

- Arquivo ausente ou inválido: o projeto é ignorado na lista e registrado no log; nunca derruba o app.
- Gravação atômica: escrever `project.json.tmp` e mover com `ATOMIC_MOVE`/`REPLACE_EXISTING`.
- Referências de mídia são relativas à pasta do projeto.
- Datas em milissegundos desde a época.
- Enums lidos pelo nome com fallback seguro.
- Floats lidos como `Double` e convertidos para `Float`.

## Modelos

```kotlin
data class ProjectMedia(
    val file: String,
    val originalName: String?,
    val width: Int,
    val height: Int
)

data class ProjectAudio(
    val file: String,
    val name: String,
    val startMs: Long,
    val segments: List<AudioSegment>,
    val sourceDurationMs: Long,
    val volume: Float,
    val peaks: List<Float>
)

data class ProjectData(
    val id: String,
    val name: String,
    val createdAt: Long,
    val updatedAt: Long,
    val durationMs: Long,
    val playheadMs: Long,
    val selectedId: Long?,
    val image: ProjectMedia?,
    val audio: ProjectAudio?,
    val layers: List<TextLayer>
)

data class ProjectSummary(
    val id: String,
    val name: String,
    val updatedAt: Long,
    val durationMs: Long,
    val hasImage: Boolean,
    val thumbnailFile: String?
)
```

## Componentes novos

### `ProjectCodec`

- `toJson(ProjectData): String`
- `fromJson(id: String, json: String): ProjectData?`
- `summaryFromJson(id: String, json: String): ProjectSummary?`
- Sem Android: apenas `org.json` + modelos.
- Testado em JVM com `org.json:json:20240303`.

### `ProjectStore`

Responsável pelo sistema de arquivos:

```kotlin
class ProjectStore(context: Context, root: File)

fun create(name: String, durationMs: Long): ProjectData
fun list(): List<ProjectSummary>
fun load(id: String): ProjectData?
fun save(data: ProjectData)
fun rename(id: String, name: String): Boolean
fun duplicate(id: String): ProjectData?
fun delete(id: String): Boolean

fun saveBackground(id: String, bitmap: Bitmap): ProjectMedia
fun copyAudio(id: String, source: Uri): File?
fun deleteAudio(id: String)
fun loadBackground(data: ProjectData): Bitmap?
fun thumbnailFile(summary: ProjectSummary): File?
```

- `root` injetável para testes.
- `list()` ordena por `updatedAt` decrescente e ignora pastas inválidas.
- `create()` gera UUID, cria a pasta e grava o JSON inicial.
- `duplicate()` copia arquivos e reescreve ID/nome/datas.
- `delete()` remove a pasta recursivamente.
- `saveBackground()` codifica PNG quando há alfa, senão JPEG; gera `thumb.jpg` 480×270 com crop central.
- `copyAudio()` copia o stream para `audio.<ext>`; extensão obtida do nome/mime, com fallback `.bin`. Remove arquivos `audio.*` antigos antes.
- `loadBackground()` decodifica o arquivo interno.

### `DurationInput`

Parser/formatação puros e testáveis:

- Entrada: minutos inteiros + segundos com até 3 casas (`19.896` ou `19,896`).
- Faixa válida: 1.000 ms a 3.600.000 ms.
- `parse(minutes, seconds): Long?`
- `format(durationMs): Pair<String, String>` para preencher os campos.
- `formatSummary(durationMs): String` reutiliza `TimeFormat.clock`.

### `ProjectsActivity`

- Launcher do app.
- `activity_projects.xml`:
  - cabeçalho “Meus projetos”;
  - `RecyclerView` de cartões;
  - estado vazio;
  - FAB “Novo projeto”.
- `item_project.xml`: cartão com thumbnail 16:9, nome, duração, data e menu de overflow.
- Adapter com `ListAdapter`/`DiffUtil`; thumbnails decodificadas em executor único + `LruCache`.
- Ações:
  - toque abre `MainActivity` com `EXTRA_PROJECT_ID`;
  - Novo projeto: diálogo com nome e duração (padrão 10 s), cria e abre;
  - Renomear: diálogo com nome atual;
  - Duplicar: nome “Cópia de …”, abre a lista atualizada;
  - Excluir: confirmação, apaga a pasta.
- `onResume` recarrega a lista.
- Toda operação de arquivo fora da thread principal.

### `MainActivity` (editor)

- Recebe `EXTRA_PROJECT_ID`; sem ID (testes/legado), cria um projeto novo com 10 s em segundo plano.
- Carrega o projeto em segundo plano; botões ficam desabilitados até `projectReady`.
- Cabeçalho:
  - botão voltar;
  - nome do projeto com ellipsis;
  - status de salvamento (“Salvando…”, “Salvo”, “Falha ao salvar”);
  - botões Importar/Exportar existentes.
- Voltar salva e finaliza; a lista recarrega no `onResume`.
- Importação de imagem:
  - decodifica com `ImageImporter`;
  - grava `background` e `thumb` na pasta do projeto;
  - atualiza o documento preservando duração e áudio;
  - salva o JSON imediatamente.
- Importação de áudio:
  - copia o arquivo para a pasta;
  - calcula metadados e picos a partir da cópia interna;
  - atualiza o documento e salva imediatamente.
- Remover/substituir áudio apaga o arquivo antigo após o sucesso.

### `EditorViewModel`

- `openProject(id: String)`:
  - carrega `ProjectData` em IO;
  - decodifica o background em IO;
  - restaura documento, áudio, playhead e seleção na thread principal;
  - publica `projectReady`.
- `saveNow(force: Boolean)`:
  - snapshot na thread principal;
  - serialização e escrita no executor único;
  - atualiza `ProjectSaveState` (`Idle`, `Saving`, `Saved(at)`, `Error`).
- Autosave:
  - timer de 5.000 ms na Activity enquanto `RESUMED`;
  - `dirty=true` em edições; playhead sozinho não marca dirty;
  - salvamento forçado em `onPause` e ao voltar.
- `onCleared()` usa `shutdown()` (não `shutdownNow()`) para concluir a última gravação; exportação de vídeo continua cancelável pela flag.
- `EditorUiState` ganha `projectName` e `projectReady`.

### `EditorDocument`

- `restore(imageWidth, imageHeight, durationMs, layers, audio, selectedId)`:
  - valida dimensões e duração;
  - sanitiza camadas;
  - restaura `nextId = maior id de camada + 1`;
  - áudio e seleção só entram se válidos.
- `resetImage(width, height)` passa a:
  - manter `durationMs` e `audio`;
  - limpar camadas, seleção e `nextId`.
- `setDuration()` deixa de exigir imagem.

## Duração livre

- Padrão de projeto novo: **10.000 ms**.
- Diálogo com dois campos (`minutos`, `segundos`) e atalhos 10 s / 30 s / 1 min / 3 min.
- Botão “usar duração da música” quando houver áudio.
- Faixa 1 s–60 min; acima disso, mensagem de erro.
- Aplicar em projeto sem imagem é permitido.
- Importar ou substituir imagem não altera a duração escolhida.
- Música maior que o projeto continua expandindo a duração (até 60 min).

## Correções de crash

### Sliders

Causa confirmada nos logs do moto e7:

- efeitos: `stepSize=0.1` com valor `3.236`;
- duração: `stepSize=1.0` com valor `19.896`.

Correções:

- remover `stepSize` dos sliders de efeito (contínuos);
- remover o slider de duração (substituído por campos);
- remover `stepSize` do slider de volume;
- rótulos de efeito passam a usar `TimeFormat.clock` (`0:03.2`);
- valores sempre limitados a `[valueFrom, valueTo]` antes de atribuir.

Testes de regressão:

- adicionar Digitação com playhead em 3.236 ms e abrir os sliders;
- abrir a duração com 19.896 ms, alterar e reabrir.

## Timeline

### Alças e toque

- borda de clipe: 22 dp;
- borda de áudio: 18 dp;
- captura do playhead: 24 dp;
- diamante de keyframe: 18 dp;
- alça visível do áudio: 8 dp;
- alça visível nos clipes selecionados: barras de 3 dp nas duas bordas;
- playhead com haste de 2,5 dp e cabeça de 9 dp.

### Modo expandido

- Botão de expandir/recolher no toolbar da timeline.
- Altura: 168 dp ↔ 280 dp.
- No modo expandido, régua, faixa de áudio e linhas crescem 1,35× (mais 3–4 faixas visíveis).
- Estado preservado em `onSaveInstanceState`.
- Zoom, seleção, corte, ripple e scroll permanecem inalterados.

## Cores do texto e conta-gotas

Adição aprovada em 24/11/2026, após o relato do usuário de que "as cores não estão funcionando nas letras".

### Diagnóstico

- O caminho estado → modelo está correto: `TextLayer.sanitized` preserva `color` via `copy`; `ColorPickerFlowTest` prova que a cor escolhida chega no modelo (o campo hex reflete o estado).
- O caminho modelo → tela também está correto no código: `TextRenderer` usa `layer.color` na chave do cache de raster e no `TextPaint`; `EditorView` repinta a cada mudança de estado.
- Lacuna real de cobertura: nenhum teste verifica o pixel renderizado.
- Dois defeitos de UX produzem exatamente o sintoma relatado ("o hex e o quadrado de prévia atualizam, mas a letra não muda de cor"):
  1. Os dois controles de cor do painel "Estilo" são visualmente idênticos — "Cor do texto" e "Cor do contorno" — e abrem o mesmo diálogo "Escolher cor". É fácil aplicar no contorno e ver a letra continuar branca.
  2. O campo hex só aplica no botão "Aplicar"; digitar uma cor e não tocar em "Aplicar" não muda nada.

### Correções de cor

- Rótulos visíveis acima dos dois controles: "Cor do texto" e "Cor do contorno", com o controle de preenchimento em destaque.
- O diálogo de cor recebe o título conforme o alvo: `color_picker_title_text` ("Cor do texto") e `color_picker_title_outline` ("Cor do contorno").
- O campo hex passa a ter aplicação viva: `doAfterTextChanged` com parse válido aplica a cor (com o guard `updatingControls` já existente); erros só aparecem quando o texto tem 8 caracteres inválidos. O botão "Aplicar" permanece.
- `applyColor` continua usando `Color.parseColor` (aceita `#RRGGBB`, `#AARRGGBB` e nomes).
- Teste de regressão (instrumentado): após aplicar `#FFF44336` pelo diálogo, amostrar os pixels do `EditorView` e exigir pixels avermelhados no centro — prova que a letra realmente muda de cor na prévia.

### Conta-gotas (puxar cor da imagem)

Modo conta-gotas no palco, aprovado pelo usuário:

- Novo botão "Conta-gotas" no painel "Estilo", ao lado do seletor de cor do texto.
- Ao ativar: `EditorView.eyedropperActive = true`, cursor/realce do palco indica o modo e um Snackbar explica "Toque na imagem para capturar a cor".
- O toque no palco amostra o pixel do **fundo** (bitmap de imagem, não o composto com texto), convertendo as coordenadas de tela para coordenadas de imagem pela matriz inversa de prévia.
- Pixel transparente (alfa 0) gera cor opaca (alfa 255), para não produzir texto invisível.
- A cor capturada é aplicada imediatamente na camada selecionada (preenchimento) e aparece no campo hex e no quadrado de prévia; um novo toque no botão cancela o modo.
- Sem imagem ou sem camada selecionada: o botão fica desabilitado.
- Teste instrumentado: decodificar o `test_image` de teste, calcular a cor do pixel central, tocar no centro do palco e exigir que o campo hex mostre essa cor.

## Tratamento de erros

- Projeto inválido/corrompido: ignorado na lista, log, sem crash.
- Imagem ausente: projeto abre sem imagem; aviso.
- Áudio ausente: faixa removida; aviso.
- Falha de gravação: status “Falha ao salvar”, dirty permanece, nova tentativa em 5 s.
- Falha ao copiar mídia: Snackbar, documento não é alterado.
- Sem permissão de armazenamento para exportar: comportamento atual mantido.

## Testes

### JVM

- `DurationInputTest`: inteiros, decimais com ponto/vírgula, limites, inválidos, formatação.
- `ProjectCodecTest`: roundtrip completo, campos opcionais, JSON inválido, resumo.
- Testes existentes de documento/timeline mantidos.

### Instrumentados

- `ProjectStoreTest`: criar, salvar, carregar, listar em ordem, renomear, duplicar, excluir, sobrescrever, mídia.
- `ProjectsFlowTest`: estado vazio, criar projeto, abrir editor, voltar, renomear e excluir.
- `AutosaveFlowTest`: editar, esperar 5 s, verificar JSON; salvar ao pausar/voltar.
- `EffectsFlowTest`: Digitação em playhead 3.236 ms sem crash.
- `DurationFlowTest`: duração 19.896 s, reabrir diálogo sem crash.
- `TimelineExpandTest`: altura alterna e o conteúdo continua desenhando.
- Atualizar testes que dependem de 5 s fixos.
- Suíte existente (58 unitários + 24 instrumentados) deve continuar verde.

## Validação final

```bash
JAVA_HOME=/usr/lib/jvm/java-21-openjdk ./gradlew \
  testDebugUnitTest lintDebug assembleDebug connectedDebugAndroidTest --no-daemon
```

- Instalar APK no moto e7 (`ZF523HV8TN`).
- Abrir `ProjectsActivity`, criar projeto, reiniciar o app e confirmar persistência.
- Editar, aguardar 5 s, forçar parada e confirmar restauração.
- Testar Digitação e duração sem crash.
- Expandir timeline e editar clipes.
- Atualizar `docs/manual-verification.md` com resultados reais.

## Fora de escopo

- Sincronização em nuvem.
- Importar/exportar projeto.
- Desfazer/refazer.
- Zoom por pinça e arrastar clipes entre faixas.
- Durações acima de 60 min.
- Migração de dados antigos (não havia persistência antes).

## Critérios de aceite

- [ ] Ao abrir o app, aparece a tela de projetos.
- [ ] É possível criar, abrir, renomear, duplicar e excluir projetos.
- [ ] Fechar e reabrir o app preserva imagem, textos, animações, efeitos, áudio e duração.
- [ ] Alterações são salvas em até 5 s e ao sair.
- [ ] O status de salvamento é visível.
- [ ] A duração pode ser digitada livremente entre 1 s e 60 min.
- [ ] Importar imagem não volta a duração para 5 s.
- [ ] Adicionar Digitação em qualquer playhead não crasha.
- [ ] Abrir o diálogo de duração com valor fracionário não crasha.
- [ ] A timeline pode ser expandida e tem alças de toque confortáveis.
- [ ] Suíte completa e lint verdes; APK instalado no moto e7.
