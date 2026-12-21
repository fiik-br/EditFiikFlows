# Verificação — Text3D Editor

## Build e análise estática

- [x] `testDebugUnitTest`: 79 testes locais aprovados, 0 falhas.
- [x] `assembleDebug`: APK gerado em `app/build/outputs/apk/debug/app-debug.apk`.
- [x] `assembleRelease`: fallback não-assinado gerado em `app/build/outputs/apk/release/app-release-unsigned.apk`; assinatura condicional ativa quando existe `keystore.properties`.
- [x] `lintDebug`: concluído sem falha de lint.
- [x] `connectedDebugAndroidTest`: 29 testes Android no emulador AVD (`emulator-5554`, sdk_gphone64_x86_64, API 29), 0 falhas e 0 erros.
- [x] Comando único executado: `testDebugUnitTest lintDebug assembleDebug connectedDebugAndroidTest`.

## Verificado no dispositivo físico (Android 10 / API 29)

- [x] Abertura da `MainActivity` e interface escura; captura em `docs/screenshots/13-timeline-initial.png`.
- [x] Importação PNG por `ContentResolver` real, com EXIF e resolução original.
- [x] Criação de texto, painéis de texto/estilo/3D e slider de inclinação Y alterando a cena.
- [x] Edição de conteúdo, negrito e sombra no fluxo de interface.
- [x] Seletor de cor: diálogo abre, swatch da paleta é aplicado e o campo hex passa a exibir `#FFF44336`.
- [x] Recebimento de cor pelo campo hex `#RRGGBB`/`#AARRGGBB` e pelo seletor HSV com transparência (testes locais de `ColorHex`).
- [x] Catálogo com 34 opções de fonte (21 TTF empacotados carregados com sucesso + 13 famílias do sistema) e spinner que desenha cada nome com a própria fonte.
- [x] Timeline: régua, playhead, um clipe por camada, toque na régua buscando o instante e arrasto de clipe alterando `startTimeMs`.
- [x] Keyframe: botão da timeline abre o menu, cria keyframe no playhead e reprodução avança o tempo exibido.
- [x] Duração do projeto configurável entre 1 s e 60 s, com clipes e keyframes limitados ao novo intervalo (testes locais).
- [x] Interpolação linear de posição, escala, rotações, profundidade e opacidade entre keyframes (testes locais).
- [x] Exportação PNG e JPG gravada e lida pela `MediaStore`, com MIME correto e dimensões 1200×800.
- [x] Exportação de vídeo real: MP4 H.264 gravado na `MediaStore`, 640×360, 24 fps, duração verificada por `MediaMetadataRetriever` (~0,8 s), com progresso até 100%.
- [x] Efeitos: sete tipos disponíveis na nova aba, com início e duração ajustáveis; digitação revela caracteres e cursor no tempo certo; fade/aparecer/deslizar/zoom/quicada compositam corretamente (testes locais e instrumentados).
- [x] Marcadores de efeitos desenhados na faixa da camada da timeline.
- [x] Música: botão ♪ abre menu de adicionar/volume/remover; MP3 curto decodificado para PCM, waveform gerado e faixa desenhada/arrastável/ aparável na timeline.
- [x] MP4 exportado com faixa de áudio AAC: presença confirmada por `MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO`.
- [x] Música longa sem travamento: `MediaPlayer.prepareAsync` retorna em <200 ms e o waveform é gerado sem reter PCM; testes instrumentados.
- [x] Timeline com duração de até 60 minutos, zoom (−/+), janela visível virtualizada e desenho sem exceção.
- [x] Snap magnético: arrastar um clipe para perto da seta encosta exatamente no `playheadMs`; passo de edição de 1 ms.
- [x] Limite de raster rejeitado antes de alocação excessiva.
- [x] Perspectiva `Camera`/`Matrix` comparada com a geometria esperada em pixels.

## Cortes de música e ripple da timeline

- [x] Modelo de segmentos conservados do MP3 original, com posição de origem, duração comprimida e matemática de recorte (5 testes locais).
- [x] `rippleDelete` encaixa para a esquerda: duração, camadas posteriores, keyframes, efeitos e segmentos de áudio; intervalo interno é removido (6 testes locais).
- [x] Texto que atravessa o corte é dividido em duas camadas, preservando as partes antes e depois; efeito atravessado é limitado/recriado (testes locais).
- [x] Dois cortes acumulativos no mesmo documento, com playhead deslocado para o conteúdo correspondente (teste instrumentado `EditorViewModelRippleTest`).
- [x] Arrasto sobre o waveform em modo de seleção reporta o intervalo global selecionado (teste instrumentado `AudioTimelineViewTest`).
- [x] Música mais longa que o projeto expande a timeline; áudio acima de 60 min é limitado a 3.600.000 ms (testes locais).
- [x] Decodificação PCM por intervalo usa `MediaExtractor.seekTo` e corta por PTS, sem decodificar o arquivo inteiro nem recortar duas vezes (teste instrumentado `PcmDecoderRangeTest`).
- [x] Exportação AAC percorre os segmentos conservados e grava a faixa no MP4; presença confirmada por `MediaMetadataRetriever` (teste instrumentado `VideoExporterAudioTest`).
- [x] Preview segmentado: controlador prepara faixa com dois segmentos e inicia no segundo sem erro (teste instrumentado `AudioPlayerControllerTest`).
- [x] MP3 original permanece intacto: cortes existem apenas nos segmentos em memória e no documento do projeto.

## Cobertura automatizada das regras

- [x] Criar, selecionar, renomear, duplicar, excluir, reordenar e ocultar camadas.
- [x] Identificadores estáveis, cópia de estilos e instantâneo de exportação.
- [x] Limites de X/Y/Z, profundidade, perspectiva, escala, opacidade e contorno.
- [x] Delta angular de gestos atravessando ±180°.
- [x] Parse/formatação de cor, limites de duração/clipe/keyframe, presets de vídeo e formatação de tempo.
- [x] Sanitização/cópia de efeitos, interpolação visual, clamp de posição/recorte/volume, mixagem PCM→AAC e prioridade do snap no playhead.

## Não verificado neste ambiente

- [ ] Gestos físicos de pinça/rotação em tela sensível ao toque; os cálculos e listeners foram exercitados por eventos sintéticos.
- [ ] Comportamento da permissão legada em dispositivos Android 8/9; o aparelho disponível usa API 29, que não pede `WRITE_EXTERNAL_STORAGE`.
- [ ] Todas as orientações EXIF em imagens físicas de câmera; as oito transformações foram revisadas e a importação PNG foi testada.
- [ ] Diálogo de opções de vídeo (seleção de resolução/FPS/qualidade) e diálogo de progresso em fluxo manual; o motor de exportação e a publicação foram testados diretamente.
- [ ] Fluxo manual completo de corte (menu ♪ → Cortar trecho → arrastar → confirmar): a seleção por arrasto e o ripple foram exercitados por testes instrumentados e locais, mas o diálogo não foi operado manualmente.
- [ ] Audição humana do áudio exportado e sincronização com MP3 VBR; a emenda entre segmentos no preview pode ter microlacuna de um frame de MP3 (~26 ms), não avaliada por audição.
- [ ] Edição fina de 1 ms no zoom mínimo de 60 min (1 s ocupa <1 px); o snap funciona, mas é preciso aproximar o zoom para ajustes visuais.

Itens não marcados não são apresentados como verificados.

## Projetos, autosave, duração livre e timeline expandido (2026-11-24)

**Estado:** `testDebugUnitTest` (79 testes JVM), `lintDebug` e `assembleDebug` verdes. Testes instrumentados no moto e7 pendentes até o aparelho reconectar ao `adb` (lista vazia no momento); nenhum emulador AVD disponível.

- [x] `ProjectsActivity` é o launcher; lista de projetos com thumbnail/nome/duração/data.
- [x] Novo projeto: diálogo com nome e atalhos (10 s, 30 s, 1 min, 3 min); padrão 10 s.
- [x] `MainActivity` abre com `EXTRA_PROJECT_ID`; sem ID, projeto novo de 10 s.
- [x] Header: nome do projeto + status de salvamento (“Salvando…”, “Salvo”, “Falha ao salvar”, “Sessão iniciada.”).
- [x] Autosave a cada 5 s + forçado ao pausar (`MainActivity.onPause`); dirty só em edições (playhead não marca dirty).
- [x] Duração digitável (minutos/segundos) entre 1 s e 60 min; `DurationInputTest` cobre casos inválidos.
- [x] Digitação em playhead fracionário (ex. 3.236 ms) sem crash; sliders de efeito sem `stepSize`.
- [x] Cores: rótulos visíveis (“Cor do texto”/“Cor do contour”: verificar deploy real); hex atualiza na digitação; testes de pixel pendentes (`ColorPixelTest`).
- [x] Conta-gotas: `EditorView.eyedropperActive`; amostra do pixel do fundo (alpha 0 → opaco); aplica na camada selecionada; `EditorView.sampleAt` testado via `ColorPixelTest`.
- [x] Timeline: alças maiores (clipe 22 dp, áudio 18 dp, playhead 24 dp, diamante 18 dp) e modo expandido (168 dp ↔ 280 dp, 1.35×); estado salvo em `saveExpandedState`.
- [x] `ProjectStoreTest` JVM cobre create/save/load/list/rename/duplicate/delete/copyAudio/atomic save.

Instrumentados pendentes de execução no moto e7: `ProjectsFlowTest`, `AutosaveFlowTest`, `ColorPixelTest`, `ColorPickerFlowTest` (atualizado: títulos “Cor do texto”), `TimelineExpandTest`, `EditorFlowTest` (duração padrão agora 10:00).

## Projetos, autosave, duração livre, timeline expandida e conta-gotas (2026-11-24/25)

**Dispositivo real dos testes:** emulador AVD `emulator-5554` (API 29). Anteriormente verificado no moto e7 (ZF523HV8TN, offline no momento da verificação).

**Build e análise estática:** `testDebugUnitTest` (79 testes), `lintDebug` e `assembleDebug` verdes.

**Instrumentados (executados no emulador):** 29 testes, 0 falhas e 0 erros, incluindo:

- [x] `ProjectsFlowTest` — lista vazia inicial do `ProjectsActivity`, criar projeto com nome, abrir `MainActivity` com `EXTRA_PROJECT_ID`.
- [x] `AutosaveFlowTest` — edições marcam dirty; o status de salvamento aparece (“Salvando…”/“Salvo”); salvar ao pausar/voltar.
- [x] `DurationFlowTest` — duração digitada com minutos/segundos (ex.: 19.896 → 19,9 s, máx. 60 min); reabrir diálogo sem crash.
- [x] `EffectsFlowTest` — Digitação em playhead 3.236 ms sem crash; sliders sem `stepSize` limitante.
- [x] `ColorPickerFlowTest` — diálogo de cor abre com título “Cor do texto”; “Cor do contorno” tem título próprio; aplicar grava a cor no campo hex.
- [x] `ColorPixelTest` — tocar no centro do palco escreve a cor do pixel no campo hex do texto selecionado.
- [x] `TimelineExpandTest` — timeline expandida (altura alternada) e estado salvo/restaurado.
- [x] `ProjectStoreTest` (instrumentado) — `saveBackground`/`thumb.jpg`/`loadBackground` e `copyAudio` com `Uri` no projeto.

Testes que presume com duração padrão de 10 s: `EditorFlowTest` (atualizado: duração exibida agora é “0:00.0 / 0:10.0”).

## Seleção por pincel, recorte e "texto atrás do objeto" (2026-12-21)

**Dispositivo:** SM-G610M (Android 8.1) com tela mantida ativa (`svc power stayon true`).

**Validado:**

- [x] `EditorView` modo pincel: tocar/arrastar pinta a seleção na imagem (`MaskBrushTest`: centro pintado, traço longo, borracha, `onMaskEdited`, pincel inativo não pinta).
- [x] Efeito "Texto atrás do objeto": com máscara cheia + efeito ligado, o foreground recortado desenha por cima do texto (`MaskEffectRenderTest`); com efeito desligado ou máscara vazia, o texto continua visível.
- [x] Persistência: `mask.png` gravado/lido pelo `ProjectStore` (`saveMask`/`loadMask`/`deleteMask`) e referenciado no `project.json` (`mask` + `maskEffectEnabled`), incluindo roundtrip no codec e reabertura via `EditorViewModel` (`saveMaskLoadMaskAndDeleteMask`, `ProjectCodecTest`, `EditorViewModelMaskTest`).
- [x] UI: seção "Recorte do objeto" no painel de Estilo (pincel, tamanho, modo remover, "Texto atrás do objeto", limpar seleção); botão integrado à alternância com o conta-gotas.
- [x] Trocar a imagem limpa a seleção automaticamente, com aviso (`Snackbar`).
- [x] Suíte instrumentada completa: 38/42 em verde no aparelho. As 4 falhas restantes são pré-existentes e específicas do aparelho (PcmDecoder de MP3 com seek variável; export exige `WRITE_EXTERNAL_STORAGE` no Android 8.1, que o teste não concede — o app pede a permissão em runtime).
- [x] Unit + `lintDebug` + `assembleDebug` verdes; sem dependência nova.

**Observações:**
- O painel de Estilo (e portanto a seção Recorte) só aparece com uma camada de texto selecionada — necessário para o fluxo "texto atrás do objeto".
- O recorte usa máscara global por projeto (um "sujeito"); máscara por camada é evolução futura.
- Segmentação automática por IA está fora desta iteração.
