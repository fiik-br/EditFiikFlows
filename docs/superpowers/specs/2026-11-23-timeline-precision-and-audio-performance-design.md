# Especificação — Timeline longa, snap de precisão e áudio sem travamento

Data: 2026-11-23
Projeto: Text3D Editor (`com.fiik.EditFlows`).

## Contexto

Ao importar música o app congela: `AudioPlayerController.prepare()` usa `MediaPlayer.create()` na thread principal e `PcmDecoder` acumula cada amostra em `ArrayList<Short>` (boxing), estourando memória/GC em arquivos longos. Além disso, a duração máxima é 60 s, a escala da timeline é fixa e o arraste usa passo de 10 ms, sem encaixe magnético — o que causa falhas de 0,01 s entre clipes consecutivos.

## Objetivos

- Importar e tocar músicas longas sem congelar a interface.
- Permitir projetos de até 60 minutos com zoom e desenho virtualizado.
- Garantir encaixe exato de bordas de clipes/keyframes/áudio no playhead (seta atual), com passo de 1 ms.

## Não objetivos

- Faixas de áudio múltiplas.
- Edição de áudio além de posição/recorte/volume já existentes.
- Renderização por GPU.

## Decisões confirmadas

- Limite máximo de duração: 60 minutos (3.600.000 ms).
- A seta do playhead é a referência prioritária de encaixe.

## Correção do áudio

### AudioPlayerController

```kotlin
fun prepare(audio: AudioTrack) {
    release()
    val player = MediaPlayer()
    player.setDataSource(context, Uri.parse(audio.uri))
    player.setVolume(audio.volume, audio.volume)
    player.setOnPreparedListener {
        prepared = true
        if (pendingStartAt != null) startAt(pendingStartAt!!)
    }
    player.prepareAsync()
    this.player = player
}
```

- `prepare()` retorna imediatamente. `startAt()` antes do prepared guarda `pendingStartAt`.
- `release()` limpa `prepared` e `pendingStartAt`.

### PcmDecoder

- `peaks(context, uri, buckets)`: decodifica em blocos primitivos e mantém só o máximo por bucket (160 picos). Nunca guarda o áudio inteiro.
- `decode(context, uri, startMs, endMs)`: usa o mesmo decoder primitivo de `decode(context, uri)` e recorta o trecho desejado; sem boxing, o pico de memória é um `ShortArray` crescente, não milhões de objetos `Short`.
- `decode(context, uri)` existente continua como caso completo para testes curtos.

### AudioImporter e AudioExporter

- `AudioImporter` chama `PcmDecoder.peaks` em vez de `decode` completo.
- `AudioExporter.prepare` chama `decode(uri, trimStartMs, trimStartMs + usedDurationMs)`.

## Timeline longa e zoom

- `EditorDocument.MAX_DURATION_MS = 3_600_000L`.
- `TimelineView` troca `pxPerMs` fixo por `pxPerSecond` configurável:
  - `minPxPerSecond = 6f * density`, `maxPxPerSecond = 240f * density`, padrão `60f * density`.
  - `zoomIn()`, `zoomOut()`, `fitToScreen(viewportWidthPx)`.
  - `timeToPixel(timeMs) = startPadding + timeMs * pxPerSecond / 1000f`.
- Botões **− / + / Ajustar** no cabeçalho da timeline.
- `TimelineView.setVisibleWindow(startXPx, endXPx)` é chamado pelo `OnScrollChangeListener` do `HorizontalScrollView`. `onDraw` ignora tudo fora de `[startX - overscan, endX + overscan]`: ticks da régua, clipes, keyframes, efeitos, áudio e playhead.
- `pixelToTime` usa `roundToLong()` (1 ms), sem quantização de 10 ms.
- Diálogo de duração: campo numérico em segundos (1–3600) + slider + presets 5 s/30 s/1 min/5 min/10 min. Exibe `TimeFormat.clock()`.

## Snap de precisão

Novo `timeline/SnapEngine.kt`, puro:

```kotlin
data class SnapTarget(val timeMs: Long, val source: SnapSource)
enum class SnapSource { PLAYHEAD, CLIP_EDGE, AUDIO_EDGE, KEYFRAME }

fun snap(
    candidateMs: Long,
    playheadMs: Long,
    clipEdges: List<Long>,
    audioEdges: List<Long>,
    keyframes: List<Long>,
    toleranceMs: Long
): SnapTarget?
```

- Prioridade em ordem: `PLAYHEAD`, `CLIP_EDGE`, `AUDIO_EDGE`, `KEYFRAME`.
- `toleranceMs = (12f * density / pxPerSecond * 1000f).roundToLong()`.
- Sem alvo dentro da tolerância, retorna `null` e o valor de 1 ms é usado.
- `TimelineView` mantém `snapGuideMs: Long?` e desenha linha vertical tracejada quando há snap; limpa no ACTION_UP/CANCEL.
- Aplica-se a: mover clipe, aparar início/fim, mover/recortar áudio e mover keyframe (quando existente).
- `isActiveAt` continua com fim exclusivo, então `clip1.endTimeMs == clip2.startTimeMs` troca no mesmo ms.

## Tratamento de erros

- `MediaPlayer` indisponível: mantém a timeline utilizável e mostra Snackbar; a exportação de áudio continua funcionando via `MediaCodec`.
- Áudio inválido: Snackbar e nenhuma trilha adicionada.
- Duração reduzida abaixo da posição atual: playhead e clipes clampados como hoje.

## Testes

Unitários:

- snap prioriza playhead sobre bordas e keyframes;
- tolerância varia com o zoom;
- valor sem snap permanece em 1 ms;
- duração de 60 min e presets.

Instrumentados:

- `AudioPlayerController.prepare` retorna em menos de 200 ms com MP3 de 1 s;
- `PcmDecoder.peaks` gera 160 valores sem reter PCM;
- timeline com 60 min aceita zoom e desenha sem exceção;
- arrastar clipe para perto da seta encosta exatamente no playhead;
- exportação curta continua com faixa AAC.

## Arquivos

Novos: `timeline/SnapEngine.kt`.
Alterados: `AudioPlayerController.kt`, `PcmDecoder.kt`, `AudioImporter.kt`, `AudioExporter.kt`, `EditorDocument.kt`, `TimelineView.kt`, `MainActivity.kt`, `activity_main.xml`/`view_timeline.xml`, strings, testes, `docs/manual-verification.md`.

## Riscos

- Zoom mínimo em 60 min pode deixar 1 s com menos de 1 px; o snap usa tolerância em ms e continua funcionando, mas edição fina exige zoom.
- `prepareAsync` pode falhar em formato exótico; a exportação via `MediaCodec` é independente.
