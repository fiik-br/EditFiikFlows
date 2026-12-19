# Text3D Editor — Especificação de design

**Data:** 2026-11-18  
**Aplicativo:** Text3D Editor  
**Package name e namespace:** `com.fiik.EditFlows`  
**Ambiente de destino:** AndroidIDE

## 1. Objetivo e escopo

O Text3D Editor será um editor Android offline de textos sobre uma imagem estática. O usuário importará uma imagem, adicionará várias camadas de texto, editará cada camada individualmente e aplicará perspectiva espacial real com `Canvas`, `Camera` e `Matrix`.

A organização das camadas será inspirada no CapCut, mas a linha do tempo não terá duração, reprodução ou edição de vídeo. Ela representará somente a ordem visual e o estado das camadas da composição.

O escopo inclui:

- Importação de imagem pelo seletor do sistema.
- Prévia em tempo real da composição.
- Criação e edição de múltiplas camadas de texto.
- Transformações 3D independentes por camada.
- Ferramentas de conteúdo, fonte, estilo e posicionamento.
- Linha do tempo para seleção e organização das camadas.
- Exportação PNG/JPG na resolução original e salvamento na galeria.

Não fazem parte do escopo: projetos salvos em arquivo próprio, vídeo, animação, filtros de imagem, fontes baixadas, serviços em nuvem, WebView, OpenGL ou colaboração.

## 2. Restrições globais

- Linguagem: Kotlin.
- Interface: XML e componentes Android nativos.
- `minSdk`: 26 (Android 8.0).
- `compileSdk`: 36; `targetSdk`: 34.
- `applicationId` e namespace: `com.fiik.EditFlows`, sem alteração.
- Compilação Java/Kotlin com compatibilidade JVM 17.
- Android Gradle Plugin 8.2.2, Gradle 8.5 e Kotlin 1.9.22.
- Arquivos Gradle em Groovy para uma configuração simples e compatível com AndroidIDE.
- Dependências de produção limitadas a AndroidX e Material; nenhuma dependência paga ou serviço remoto.
- Nenhuma permissão de internet no manifesto.
- Nenhuma dependência dinâmica; versões fixas para builds reproduzíveis e uso offline após o download inicial dos artefatos.
- O aplicativo não exigirá conexão durante execução.
- O projeto incluirá Gradle wrapper, pois o ambiente atual não possui Gradle global.

## 3. Arquitetura

A solução usará uma única `MainActivity`, um `EditorViewModel` e um `View` de edição personalizado. O estado da composição ficará separado dos componentes visuais para que as operações de camadas possam ser testadas sem um dispositivo Android.

### 3.1 Componentes

- **`MainActivity`**: coordena importação, exportação, painéis, diálogos, permissões e observação do estado. Não contém a matemática de renderização nem as regras de ordenação das camadas.
- **`EditorViewModel`**: mantém o documento, a imagem selecionada e o identificador da camada selecionada durante mudanças de configuração. Encaminha operações ao documento e publica atualizações para a interface.
- **`EditorDocument`**: estado e regras da lista de camadas: adicionar, selecionar, renomear, duplicar, excluir, reordenar e alterar visibilidade.
- **`TextLayer`**: `data class` imutável das propriedades de texto, estilo, posição e transformação 3D; cada edição substitui a camada por uma cópia.
- **`EditorView`**: desenha a prévia, a seleção e os limites transformados; executa detecção de toque e gestos de mover, escala e rotação Z.
- **`TextRenderer`**: mede e desenha textos, aplica estilos e constrói as transformações `Camera`/`Matrix`. É compartilhado pela prévia e exportação.
- **`LayerAdapter`**: apresenta a linha do tempo horizontal com `RecyclerView` e encaminha suas ações à activity.
- **`ImageImporter`**: lê a URI, decodifica a imagem e aplica a orientação EXIF.
- **`ImageExporter`**: renderiza em segundo plano e grava PNG/JPG pela `MediaStore`.

Não serão introduzidos banco de dados, injeção de dependências, repositórios, OpenGL ou frameworks de renderização.

## 4. Modelo de dados e ordem das camadas

Cada `TextLayer` terá:

- Identificador único e estável do tipo `Long`.
- Nome editável para a linha do tempo.
- Conteúdo textual, incluindo múltiplas linhas.
- Fonte nativa, tamanho, cor, alinhamento, negrito e itálico.
- Largura e cor do contorno.
- Sombra ativada/desativada, com cor, deslocamento e raio padrão derivados do tamanho do texto.
- Opacidade de 0 a 1.
- Espaçamento entre letras em unidades `em`.
- Posição do centro na imagem original.
- Escala uniforme adicional.
- Rotações X, Y e Z em graus.
- Profundidade e distância de perspectiva.
- Visibilidade.

Posições, tamanhos de fonte, profundidade, perspectiva, contorno e sombra serão representados em coordenadas da imagem original. A prévia aplicará apenas uma transformação adicional entre essas coordenadas e a tela. Isso evita divergência entre a exportação e o resultado exibido.

A lista do documento será ordenada da camada inferior para a superior; o renderizador desenhará nessa ordem. A linha do tempo apresentará a camada superior primeiro sem alterar essa convenção interna.

Regras:

- Só será possível adicionar texto depois que uma imagem válida for carregada.
- Novos textos começam centralizados, visíveis e selecionados, com tamanho proporcional à menor dimensão da imagem.
- Renomear exige nome não vazio; um nome inválido não substituirá o anterior.
- Duplicar copia todas as propriedades, gera novo identificador, acrescenta indicação de cópia ao nome e aplica pequeno deslocamento para não ocultar completamente o original.
- Excluir remove somente a camada correspondente e seleciona uma camada vizinha quando houver.
- Ocultar impede desenho, exportação e seleção pela prévia, mas a camada continua acessível na linha do tempo.
- Reordenar altera a sobreposição real e preserva identificadores, seleção e conteúdo.
- Selecionar outra camada atualiza todos os painéis com os valores dessa camada.
- Substituir uma imagem quando houver edições exigirá confirmação, pois inicia uma nova composição.

## 5. Renderização e perspectiva 3D

### 5.1 Texto

`TextRenderer` usará `TextPaint` e `StaticLayout` para medir e desenhar texto multilinha com alinhamento. O desenho contemplará preenchimento, contorno, sombra, opacidade, estilo da fonte e espaçamento entre letras.

Cada camada terá um bitmap de texto com margem suficiente para contorno e sombra. O bitmap poderá ser reutilizado enquanto conteúdo, fonte ou estilo não mudarem; transformações de posição, escala e 3D não exigirão recriar esse bitmap.

### 5.2 Transformações

A transformação de cada camada será calculada ao redor do centro dos limites do texto:

- `Camera.rotateX`: inclinação para frente/trás.
- `Camera.rotateY`: inclinação para esquerda/direita no espaço.
- Rotação Z: rotação tradicional no plano.
- Translação da câmera em Z: profundidade da camada.
- Distância da câmera: intensidade da perspectiva.

Os controles terão os limites:

- X: -80° a +80°.
- Y: -80° a +80°.
- Z: -180° a +180°.
- Profundidade: de `-menorDimensãoDaImagem` a `+menorDimensãoDaImagem`, em pixels da imagem original.
- Perspectiva: distância estritamente positiva, configurável de 0,25 a 4 vezes a menor dimensão da imagem.

Valores não finitos serão rejeitados e todos os parâmetros serão limitados aos intervalos permitidos antes da renderização.

O centro do texto será o pivô da transformação. A matriz final combinará posição, escala, rotações, profundidade e perspectiva na mesma ordem na prévia e na exportação. Rotação Z nunca será usada como substituta de perspectiva espacial.

### 5.3 Prévia, seleção e gestos

A imagem será ajustada à área central com proporção preservada e centralização. A composição será recortada aos limites da imagem, assim como na exportação.

O contorno de seleção e os limites interativos acompanharão a matriz 3D. Para selecionar ou arrastar uma camada inclinada, `EditorView` inverterá a matriz da camada e testará o ponto de toque nos limites locais do texto. Camadas superiores terão prioridade na detecção.

Gestos:

- Um dedo sobre a camada: mover.
- Pinça: escala uniforme.
- Dois dedos: rotação tradicional Z.
- Sliders: inclinação X/Y, profundidade e perspectiva sem conflito com os gestos existentes.

Os controles e a seleção não serão exportados.

## 6. Interface

A interface seguirá tema escuro, com fundo preto/cinza, destaque para seleção, textos legíveis e controles adequados a toque em celulares.

### 6.1 Estrutura

- Barra superior com ações de importar e exportar.
- `EditorView` ocupando o maior espaço disponível.
- Linha do tempo horizontal inferior e botão de adicionar texto.
- Painel contextual exibido somente quando uma camada estiver selecionada.
- Seções **Texto**, **Estilo** e **3D** para reduzir a quantidade simultânea de controles.

### 6.2 Linha do tempo

Cada cartão mostrará nome, miniatura simplificada do conteúdo, indicação de visibilidade e estado selecionado. As ações serão:

- Selecionar.
- Renomear.
- Duplicar.
- Excluir com confirmação.
- Ocultar/mostrar.
- Mover uma posição para frente ou para trás.

A lista será atualizada automaticamente após cada operação e manterá a camada selecionada visível sempre que possível.

### 6.3 Painéis

**Texto:** conteúdo, fonte nativa, tamanho, alinhamento esquerdo/central/direito, negrito e itálico.

**Estilo:** cor de preenchimento, contorno, sombra, opacidade e espaçamento entre letras.

**3D:** sliders de X, Y, Z, profundidade e perspectiva, valores numéricos atualizados em tempo real e ação para redefinir somente as transformações 3D da camada.

A atualização dos controles não poderá disparar ciclos de escrita no estado. Listeners serão suspensos ou removidos durante o preenchimento programático dos valores.

## 7. Importação e gerenciamento de memória

A importação usará o seletor de documentos/imagens do Android com MIME `image/*` e acesso por `ContentResolver`. Não haverá dependência de serviços de nuvem.

O importador:

1. Abrirá a URI e lerá dimensões sem decodificar imediatamente todos os pixels.
2. Validará formato e dimensões positivas.
3. Decodificará a imagem na resolução original sempre que a memória disponível permitir.
4. Lerá a orientação EXIF pela API nativa e aplicará rotação/espelhamento necessário.
5. Manterá a URI e o bitmap válidos durante a sessão.
6. Fechará todos os streams após o uso.

Falhas de URI, formato, permissão, decodificação ou memória serão informadas ao usuário. Uma nova importação malsucedida não apagará a composição atual.

## 8. Exportação e galeria

A exportação ocorrerá fora da thread de interface. Será criado um bitmap com exatamente as dimensões da imagem importada e um `Canvas` no mesmo espaço de coordenadas da prévia.

Ordem do resultado:

1. Imagem de fundo com orientação EXIF já aplicada.
2. Camadas visíveis, da inferior para a superior.
3. Nenhum contorno de seleção, botão ou elemento da interface.

Formatos:

- PNG: compressão sem perdas.
- JPG: qualidade 95 e fundo correspondente à imagem importada.
- Nomes únicos baseados em data/hora e extensões/MIME corretos.

No Android 10 ou superior, a gravação usará `MediaStore.Images`, `RELATIVE_PATH` para `Pictures/Text3D Editor` e `IS_PENDING` até a conclusão. No Android 8/9, será solicitada `WRITE_EXTERNAL_STORAGE` somente quando necessário e o item será publicado na `MediaStore`.

Streams serão fechados após uso. Se a compressão ou gravação falhar, a entrada incompleta será removida quando possível e o usuário receberá uma mensagem; o documento permanecerá intacto. Os botões de importação/adição/exportação não poderão disparar operações concorrentes incompatíveis.

## 9. Erros e preservação do estado

- Mensagens curtas e compreensíveis para imagem inválida, ausência de imagem, memória insuficiente, permissão negada e falha de exportação.
- Nenhuma exceção esperada será apenas ignorada.
- Erros de leitura/gravação serão capturados na fronteira de I/O e convertidos em resultado de sucesso/erro para a activity.
- Alterações inválidas de modelo não corromperão a camada atual.
- Uma exportação trabalhará sobre um instantâneo estável das camadas para evitar mudanças durante a gravação.
- O bitmap e as camadas serão preservados pelo `ViewModel` em rotação de tela; persistência após encerramento do processo não faz parte deste escopo.

## 10. Estrutura prevista de arquivos

```text
settings.gradle
build.gradle
gradle.properties
gradlew
gradlew.bat
gradle/wrapper/
app/build.gradle
app/proguard-rules.pro
app/src/main/AndroidManifest.xml
app/src/main/java/com/fiik/EditFlows/MainActivity.kt
app/src/main/java/com/fiik/EditFlows/EditorViewModel.kt
app/src/main/java/com/fiik/EditFlows/model/EditorDocument.kt
app/src/main/java/com/fiik/EditFlows/model/TextLayer.kt
app/src/main/java/com/fiik/EditFlows/render/TextRenderer.kt
app/src/main/java/com/fiik/EditFlows/io/ImageImporter.kt
app/src/main/java/com/fiik/EditFlows/io/ImageExporter.kt
app/src/main/java/com/fiik/EditFlows/ui/EditorView.kt
app/src/main/java/com/fiik/EditFlows/ui/LayerAdapter.kt
app/src/main/res/layout/activity_main.xml
app/src/main/res/layout/item_text_layer.xml
app/src/main/res/layout/view_text_tools.xml
app/src/main/res/layout/view_style_tools.xml
app/src/main/res/layout/view_3d_tools.xml
app/src/main/res/menu/layer_actions.xml
app/src/main/res/values/
app/src/test/java/com/fiik/EditFlows/
```

A implementação poderá reduzir ou dividir arquivos somente quando isso mantiver as responsabilidades e o comportamento descritos.

## 11. Testes e verificação

### 11.1 Testes automatizados

Testes unitários JUnit cobrirão:

- Criação com valores padrão e seleção.
- Rejeição de texto antes de existir imagem.
- Renomeação válida e inválida.
- Duplicação com novo identificador e cópia integral das propriedades.
- Exclusão e nova seleção coerente.
- Reordenação para frente/trás e limites da lista.
- Ocultação e seleção pela linha do tempo.
- Independência das transformações de cada camada.
- Limites das rotações, profundidade, perspectiva, escala e opacidade.
- Cópia estável do documento para exportação.

Execução após cada etapa:

```bash
./gradlew testDebugUnitTest assembleDebug
```

Os testes deverão ser escritos antes das regras correspondentes e observados falhando pelo motivo esperado antes da implementação.

### 11.2 Verificação no Android

A verificação manual em dispositivo/emulador incluirá:

- Importação de imagens com diferentes orientações EXIF.
- Várias camadas editadas independentemente.
- Diferença visual clara entre X/Y espaciais e rotação Z.
- Toque e arraste em camadas inclinadas.
- Pinça, rotação e sliders sem conflito.
- Linha do tempo após todas as operações.
- Prévia sem controles no arquivo exportado.
- Dimensões de saída iguais às da imagem orientada importada.
- PNG/JPG visíveis na galeria.
- Comportamento em Android 8/9 e Android 10+ para armazenamento.

A compilação local não será apresentada como substituta dessas verificações visuais quando nenhum dispositivo estiver disponível.

## 12. Etapas de entrega

### Etapa 1 — Base funcional e 3D

Configuração Gradle, manifesto, tema escuro, tela principal, modelo, importação, prévia, criação de textos e sliders 3D em tempo real. Compilar e testar antes de avançar.

### Etapa 2 — Linha do tempo

Adapter horizontal e todas as operações de seleção, nome, duplicação, exclusão, ordem e visibilidade, preservando a etapa 1. Compilar e testar antes de avançar.

### Etapa 3 — Texto, estilo e gestos

Conteúdo, fontes nativas, tamanho, cor, alinhamento, negrito, itálico, contorno, sombra, opacidade, espaçamento, mover, escala e rotação Z. Compilar e testar antes de avançar.

### Etapa 4 — Exportação e robustez

Exportação assíncrona PNG/JPG, galeria, permissões legadas, tratamento de erros, cache de texto, revisão de memória e validação final de todas as funcionalidades.
