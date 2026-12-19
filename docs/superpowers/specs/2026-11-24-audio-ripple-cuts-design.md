# Especificação — Cortes de música não destrutivos e ripple da timeline

Data: 2026-11-24  
Projeto: Text3D Editor (`com.fiik.EditFlows`).

## Contexto

A trilha de música atual é representada por um único intervalo contíguo (`trimStartMs` + `usedDurationMs`). A timeline permite mover a faixa e aparar suas bordas, mas não permite selecionar e excluir um trecho no meio do MP3.

O novo requisito permite vários cortes, selecionados diretamente sobre o waveform. Após cada corte, toda a timeline deve ser encurtada: textos, keyframes, efeitos, áudio e conteúdo posterior deslocam-se para fechar o espaço. O MP3 original deve permanecer intacto.

## Objetivos

- Selecionar um intervalo musical por arrasto sobre o waveform.
- Confirmar o intervalo antes de executar o corte.
- Executar vários cortes sucessivos sobre a mesma música.
- Remover o conteúdo selecionado e encaixar toda a timeline para a esquerda.
- Preservar o MP3 original e os trechos desejados.
- Reproduzir no preview e exportar ao MP4 exatamente os trechos conservados.
- Manter a precisão de 1 ms e o encaixe da seta do playhead.

## Não objetivos

- Múltiplas trilhas de música simultâneas.
- Mover um pedaço da música de forma independente dos demais.
- Fade, volume por trecho, reversão ou filtros de áudio.
- Sistema global de desfazer/refazer.
- Editor de áudio com forma de onda em oitava.

## Decisões confirmadas

- Seleção: arrasto direto sobre o waveform.
- Cortes: vários, acumulativos e não destrutivos.
- Espaço removido: toda a timeline é encaixada para a esquerda.
- Texto sobreposto ao corte: a camada é dividida, preservando as partes antes e depois.
- Confirmação obrigatória antes da alteração.
- Sem dependências externas; implementação Kotlin/XML nativa.

## Modelo de áudio

A trilha lógica passa a guardar uma lista ordenada de intervalos conservados do arquivo original:

```kotlin
data class AudioSegment(
    val sourceStartMs: Long,
    val durationMs: Long
)

data class AudioTrack(
    val uri: String,
    val name: String,
    val startMs: Long,
    val segments: List<AudioSegment>,
    val sourceDurationMs: Long,
    val volume: Float
) {
    val durationMs: Long get() = segments.sumOf { it.durationMs }
}
```

Regras dos segmentos:

- `sourceStartMs` é o tempo no arquivo original.
- `durationMs` é a duração conservada desse trecho.
- Os segmentos são ordenados por posição original e não se sobrepõem.
- A duração da faixa na timeline é a soma das durações dos segmentos.
- Na importação inicial, existe um único segmento que começa em zero e cobre a música disponível no projeto.
- Ao importar uma música maior que a duração atual, a timeline é expandida automaticamente para o tamanho da música, respeitando o limite de 60 minutos. Se o MP3 exceder 60 minutos, os primeiros 60 minutos ficam disponíveis para edição.
- O MP3 original não é alterado, movido nem regravado.

### Mapeamento

A posição do primeiro segmento na timeline é `track.startMs`. Os segmentos seguintes são posicionados consecutivamente, sem guardar o trecho removido.

Funções puras necessárias:

- converter um deslocamento da faixa para o tempo do arquivo original;
- converter um intervalo da timeline para os intervalos correspondentes no arquivo;
- remover um intervalo da timeline dos segmentos;
- validar e normalizar segmentos.

A remoção de um intervalo divide os segmentos quando o corte começa ou termina no meio deles. Uma emenda entre dois segmentos indica onde a música continua depois de uma parte excluída.

### Aparo pelas bordas

O comportamento passa a ser equivalente ao dos clipes de texto:

- arrastar a borda esquerda remove o início da fonte e encurta a faixa sem deslocar os segmentos seguintes;
- arrastar a borda direita remove o fim da fonte;
- arrastar o centro move a faixa inteira;
- o mínimo continua sendo 100 ms.

## Interação de seleção e corte

1. O usuário abre o menu **♪**.
2. Escolhe **Cortar trecho**.
3. A `TimelineView` entra em modo de seleção de áudio.
4. O usuário arrasta sobre o waveform. O ponto inicial fica ancorado e o ponto final acompanha o dedo.
5. A seleção é limitada à faixa de música e tem duração mínima de 100 ms.
6. As bordas da seleção usam `SnapEngine`; a seta do playhead continua sendo a prioridade.
7. Ao soltar o dedo, a seleção é desenhada com destaque e duas alças.
8. O app abre uma confirmação contendo início, fim e duração do corte.
9. **Cancelar** apenas descarta a seleção.
10. **Cortar e encaixar** aplica o corte e encurta a timeline.

O modo de seleção não altera o arquivo. Depois do corte, o usuário pode repetir **Cortar trecho** para outro intervalo.

## Ripple da timeline

A operação central será `EditorDocument.rippleDelete(startMs, endMs)`. Ela recebe um intervalo exclusivo no fim e aplica as regras abaixo.

### Duração e playhead

- `cutDuration = endMs - startMs`.
- A duração do projeto diminui `cutDuration`, respeitando o mínimo de 1.000 ms.
- Um corte que reduziria o projeto abaixo do mínimo é rejeitado.
- Playhead antes do corte: inalterado.
- Playhead dentro do corte: posicionado no início do corte.
- Playhead depois do corte: deslocado `cutDuration` para a esquerda.

### Camadas de texto

Para cada camada:

- inteiramente antes do corte: inalterada;
- inteiramente depois do corte: início, fim, keyframes e efeitos deslocados;
- inteiramente dentro do corte: removida;
- atravessando o corte:
  - a parte anterior ao corte permanece;
  - a parte posterior é preservada em uma nova camada, com novo ID e posição deslocada;
  - a camada original mantém a parte anterior.

A divisão preserva texto, fonte, estilo, posição, perspectiva e demais propriedades.

### Keyframes e efeitos

- Keyframes antes do corte são mantidos.
- Keyframes dentro do corte são removidos.
- Keyframes depois do corte são deslocados.
- Efeitos antes do corte são mantidos.
- Efeitos depois do corte são deslocados.
- Efeito que atravessa o corte é limitado à parte anterior na primeira camada e recomeça no limite posterior na camada dividida.

Após a transformação, todas as camadas e tempos são sanitizados pela duração final.

### Áudio

O intervalo selecionado, que obrigatoriamente está dentro da faixa musical, é removido dos segmentos de `AudioTrack`. A posição inicial da faixa não muda; sua duração diminui exatamente `cutDuration`.

## Reprodução no preview

`AudioPlayerController` deixa de assumir um único intervalo contínuo.

Comportamento:

- calcular o segmento correspondente ao playhead;
- iniciar o `MediaPlayer` na posição equivalente dentro do arquivo original;
- ao alcançar uma emenda, reposicionar o mesmo player no início do próximo segmento;
- pausar e retomar mantendo o playhead visual como referência;
- preparar novamente de forma assíncrona quando a estrutura dos segmentos mudar;
- reportar falha de reprodução sem bloquear a edição.

A troca de segmento não altera o relógio visual da timeline: o playhead continua contínuo entre as partes conservadas.

## Exportação

`AudioExporter` monta a faixa final a partir dos segmentos conservados:

1. decodificar somente cada intervalo necessário do MP3;
2. converter para 44,1 kHz estéreo e aplicar o volume;
3. colocar cada segmento consecutivamente na linha do tempo do áudio;
4. codificar o resultado em AAC LC;
5. intercalar os pacotes AAC com o H.264 no `MediaMuxer`.

O decoder deve respeitar o intervalo solicitado usando `MediaExtractor.seekTo` e encerrar ao alcançar o fim do trecho. Não deve decodificar o arquivo inteiro repetidamente para cada segmento.

O código atual de `AudioExporter` aplica o `trimStartMs` uma segunda vez sobre um PCM já recortado por `PcmDecoder.decode(startMs, endMs)`. Esse deslocamento duplo será removido e coberto por teste.

## Waveform

Os picos continuam sendo gerados uma vez na importação. Ao desenhar:

- cada segmento mostra apenas a parte correspondente do waveform original;
- os segmentos são exibidos consecutivamente, refletindo a timeline comprimida;
- uma linha de emenda marca a passagem entre segmentos;
- a seleção aparece como uma área destacada com bordas e alças.

A seleção continua limitada à faixa de música.

## Tratamento de erros

- Arquivo sem faixa de áudio: erro existente de importação, nenhuma trilha criada.
- Falha de reprodução: Snackbar, edição e exportação continuam disponíveis.
- Falha de decodificação durante exportação: `VideoExportFailure.AUDIO`, sem produzir MP4 incompleto.
- Corte inválido ou abaixo de 100 ms: nenhuma alteração.
- Corte que reduza o projeto abaixo de 1.000 ms: nenhuma alteração.

## Testes

### Unitários

- Importação cria um único segmento e expande a timeline para conter a música disponível, respeitando o limite de 60 minutos.
- Remoção no meio divide o segmento e conserva o áudio posterior.
- Remoção em uma emenda e em vários segmentos.
- Mapeamento timeline → arquivo original nos segmentos.
- Corte desloca camadas posteriores.
- Camada inteiramente removida desaparece.
- Camada atravessada é dividida e recebe novo ID.
- Keyframes e efeitos internos são removidos; posteriores são deslocados.
- Efeito atravessado é limitado/recriado corretamente.
- Duração e playhead são ajustados.
- Corte inválido não altera o documento.

### Instrumentados

- Arrasto no waveform produz seleção válida.
- Confirmação apresenta o intervalo e permite cancelar.
- Corte real reduz a duração e desloca um texto posterior.
- Texto atravessado aparece como duas camadas.
- Preview inicializa e avança entre segmentos.
- Exportação produz MP4 com faixa AAC e duração coerente.
- A timeline continua responsiva após vários cortes.

### Verificação final

Executar:

```bash
JAVA_HOME=/usr/lib/jvm/java-21-openjdk ./gradlew testDebugUnitTest lintDebug assembleDebug connectedDebugAndroidTest --no-daemon
```

Instalar o APK e abrir `MainActivity` no dispositivo `ZF523HV8TN` (moto e7, Android 10/API 29).

## Arquivos afetados

Principais alterações:

- `app/src/main/java/com/fiik/EditFlows/audio/AudioTrack.kt`
- `app/src/main/java/com/fiik/EditFlows/audio/AudioPlayerController.kt`
- `app/src/main/java/com/fiik/EditFlows/audio/PcmDecoder.kt`
- `app/src/main/java/com/fiik/EditFlows/io/AudioExporter.kt`
- `app/src/main/java/com/fiik/EditFlows/model/EditorDocument.kt`
- `app/src/main/java/com/fiik/EditFlows/model/TextLayer.kt`
- `app/src/main/java/com/fiik/EditFlows/ui/TimelineView.kt`
- `app/src/main/java/com/fiik/EditFlows/MainActivity.kt`
- `app/src/main/java/com/fiik/EditFlows/EditorViewModel.kt`
- layout, menu, strings e testes relacionados.

## Riscos

- Trocar de segmento durante o preview pode produzir uma microlacuna; o player reutilizado evita redecodificar o arquivo e mantém a troca próxima da emenda.
- Dividir uma camada de texto durante um ripple aumenta a quantidade de camadas, mas preserva o conteúdo sem apagar o estilo ou a animação da parte posterior.
- Músicas longas exigem decodificação por intervalo para não manter o PCM completo em memória.
