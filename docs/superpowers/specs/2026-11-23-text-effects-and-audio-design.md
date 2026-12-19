# Especificação — Efeitos de texto e trilha de áudio

Data: 2026-11-23
Projeto: Text3D Editor (`com.fiik.EditFlows`), Kotlin + XML nativo, sem WebView e sem serviços pagos.

## Contexto

O editor já possui camadas de texto 3D, keyframes interpolados, timeline estilo CapCut e exportação de imagem/vídeo. Faltam dois recursos pedidos pelo usuário:

1. efeitos de texto ao longo do tempo, com destaque para digitação;
2. uma trilha de MP3 na timeline para ajudar a acertar o tempo, com som também no vídeo exportado.

Decisões confirmadas com o usuário:

- efeitos: digitação + essenciais (aparecer, fade in/out, deslizar, zoom/pop, quicada);
- tempo: início e duração configuráveis por efeito, vários efeitos por camada;
- áudio: uma trilha por projeto, com posição, recorte e volume; o MP3 entra com som no MP4.

## Objetivos

- Revelar o texto progressivamente no tempo, com controle de início e duração.
- Aplicar efeitos de entrada/saída consistentes em preview, PNG/JPG e MP4.
- Permitir importar um MP3, posicioná-lo e recortá-lo na timeline, com waveform e volume.
- Exportar MP4 com faixa AAC sincronizada ao trecho escolhido da música.

## Não objetivos

- Múltiplas trilhas de áudio sobrepostas.
- Efeitos com shaders/OpenGL ou dependências externas.
- Edição de áudio (fade, equalização, normalização).

## Modelo

### Efeitos

```kotlin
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

`TextLayer` ganha `effects: List<TextEffect> = emptyList()`.

- `sanitized()` limita `startMs` a `[layer.startTimeMs, layer.endTimeMs]` e `durationMs` a `[100, endTimeMs - startMs]`.
- `EditorDocument.duplicate()` copia os efeitos junto com os keyframes.
- `EditorDocument.setDuration()` já sanitiza todas as camadas; os efeitos são sanitizados junto.
- Efeitos não alteram o texto base, os keyframes nem os estilos da camada.

### Áudio

```kotlin
data class AudioTrack(
    val uri: String,
    val name: String,
    val startMs: Long,
    val trimStartMs: Long,
    val usedDurationMs: Long,
    val sourceDurationMs: Long,
    val volume: Float
)
```

`EditorDocument` passa a guardar `audio: AudioTrack?`, com `setAudio`, `updateAudio`, `clearAudio`.

- `startMs` em `[0, projectDuration - 100]`.
- `trimStartMs` em `[0, sourceDurationMs - 100]`.
- `usedDurationMs` em `[100, min(sourceDurationMs - trimStartMs, projectDuration - startMs)]`.
- `volume` em `[0f, 1f]`.

## Motor de efeitos

Novo `effects/EffectResolver.kt`, sem dependências Android, com:

```kotlin
data class EffectFrame(
    val text: String,
    val opacityMultiplier: Float,
    val xOffsetPx: Float,
    val yOffsetPx: Float,
    val scaleMultiplier: Float
)

fun resolve(layer: TextLayer, timeMs: Long, imageUnitPx: Float): EffectFrame
```

Semântica por efeito, dentro de `[startMs, startMs + durationMs)`:

- `TYPEWRITER`: `visíveis = floor(p * texto.length)`; cursor `▌` pisca a cada 500 ms enquanto `p < 1`.
- `APPEAR`: opacidade 0 antes do início, 1 a partir dele.
- `FADE_IN`: opacidade de 0 a 1.
- `FADE_OUT`: opacidade de 1 a 0 e permanece 0 depois.
- `SLIDE_IN`: deslocamento X de `-0,3 * imageUnit` a 0 (ease-out cúbico).
- `ZOOM_POP`: escala de 0,6 a 1 com leve overshoot (ease-out back), terminando em 1.
- `BOUNCE`: deslocamento Y amortecido, terminando em 0.

Composição: opacidades multiplicadas, deslocamentos somados, escalas multiplicadas. Se houver mais de um `TYPEWRITER`, o último habilitado prevalece. Fora do clipe nenhum efeito é aplicado.

O `TextRenderer.layersAt()` aplica `EffectResolver` **depois** de `resolveAt()` dos keyframes. Como `EditorView`, `ImageExporter` e `VideoExporter` já usam `layersAt()`/`drawAtTime()`, todos passam a exibir os efeitos sem lógica duplicada. O cache de rasterização usa o texto resultante na chave.

## Interface

- Nova aba **Efeitos** no painel, ao lado de Texto/Estilo/3D.
- Botões para adicionar cada um dos sete efeitos à camada selecionada.
- Uma linha por efeito ativo com nome, botão remover e sliders de **início** e **duração** em 0,1 s, limitados ao clipe.
- A timeline desenha pequenos marcadores dos efeitos na faixa da camada, além dos diamantes de keyframe.
- Edições de efeito usam um caminho do ViewModel que **não** cria keyframe automático.

## Áudio

- Botão **♪** no cabeçalho da timeline: adicionar música (`ActivityResultContracts.OpenDocument()` com `audio/*`), ajustar volume e remover.
- `AudioImporter` usa `MediaMetadataRetriever` para duração/título e `MediaExtractor` + `MediaCodec` para gerar até 200 picos de waveform normalizados.
- Nova faixa no topo da timeline desenha o waveform; arrastar posiciona, bordas recortam.
- `AudioPlayerController` encapsula `MediaPlayer`: prepara assíncrono, busca `trimStartMs + (playhead - startMs)` quando o playhead está dentro do clipe, acompanha play/pause do vídeo e aplica volume.
- A importação/substituição de imagem reinicia a composição, inclusive a trilha de áudio, pois `resetImage()` representa um projeto novo.

## Exportação com áudio

- `AudioExporter`: decodifica o MP3 para PCM com `MediaExtractor`/`MediaCodec`, converte para 44,1 kHz estéreo (mistura de canais e interpolação linear), aplica recorte e volume.
- Codifica AAC LC a 128 kbps e devolve pacotes com timestamps.
- `VideoExporter.export()` recebe `AudioExportInput?`, adiciona a faixa AAC ao `MediaMuxer` antes de `start()` e intercala pacotes de áudio e vídeo por timestamp.
- Progresso/cancelamento continuam válidos; falha de áudio aborta a exportação com mensagem específica, sem produzir vídeo mudo.

## Tratamento de erros

- Arquivo de áudio inválido: Snackbar e nenhuma trilha adicionada.
- Efeito com duração maior que o clipe: clamp silencioso.
- Falha de decodificação/codificação de áudio na exportação: estado `VideoExportState.Failure` com mensagem própria.
- `MediaPlayer` ocupado: liberar e recriar antes de reproduzir.

## Testes

Unitários (JVM):

- contagem de caracteres e cursor da digitação em vários instantes;
- clamping de início/duração e composição de efeitos;
- sanitização e duplicação de efeitos no documento;
- matemática de posição/recorte/volume do áudio;
- mixagem/resample PCM.

Instrumentados (dispositivo físico):

- `TextRenderer` revelando texto no tempo e efeito de opacidade;
- importação de MP3 curto e geração de picos;
- exportação de MP4 com faixa de áudio, verificando presença e duração por `MediaMetadataRetriever`;
- fluxo de UI: adicionar efeito e ajustar início/duração.

Ao final: `testDebugUnitTest`, `lintDebug`, `assembleDebug`, `connectedDebugAndroidTest`, instalação e abertura no aparelho.

## Arquivos

Novos: `effects/EffectResolver.kt`, `io/AudioImporter.kt`, `io/AudioExporter.kt`, `audio/AudioPlayerController.kt`, `ui/EffectsToolsController.kt`, layouts/menu correspondentes, MP3 curto de teste.

Alterados: `TextLayer.kt`, `EditorDocument.kt`, `TextRenderer.kt`, `TimelineView.kt`, `EditorViewModel.kt`, `MainActivity.kt`, `VideoExporter.kt`, `activity_main.xml`, strings, testes, `docs/manual-verification.md`.

## Riscos

- Faixas AAC e H.264 com timestamps intercalados podem revelar exigências do muxer em outros dispositivos; mitigado com testes no aparelho real.
- Rasterização da digitação cria bitmaps por trecho de texto; limitado pelo tamanho máximo de raster já existente.
- `MediaPlayer` pode não buscar exatamente em MP3 com VBR; o waveform é apenas referência visual.
