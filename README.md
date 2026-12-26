# Text3D Editor

[![CI](https://github.com/fiik-br/EditFiikFlows/actions/workflows/ci.yml/badge.svg?branch=main)](https://github.com/fiik-br/EditFiikFlows/actions/workflows/ci.yml)

Editor Android nativo (Kotlin + XML, sem WebView) de textos 3D sobre imagens e vídeos. Os projetos ficam salvos apenas no aparelho, com salvamento automático.

<p align="center">
  <img src="screenshots/projetos.jpg" width="300" alt="Lista de projetos com miniaturas" />
  <img src="screenshots/editor.jpg" width="300" alt="Editor com texto em perspectiva 3D" />
</p>

## Requisitos

- AndroidIDE ou Android Studio com JDK 17 ou 21.
- Android SDK 36 e Build Tools 34 ou superior.
- Android mínimo para executar: Android 8.0 (API 26).
- Package/namespace: `com.fiik.EditFlows`.

## Compilar

Abra esta pasta raiz no AndroidIDE e execute a variante `debug`, ou use:

```bash
./gradlew testDebugUnitTest assembleDebug
```

O APK é gerado em `app/build/outputs/apk/debug/app-debug.apk`.

Para gerar o release assinado, copie `keystore.properties.template` para `keystore.properties`, preencha os dados do keystore e rode:

```bash
./gradlew assembleRelease
```

Sem `keystore.properties`, o Gradle gera um APK release não assinado.

## Testes

```bash
./gradlew testDebugUnitTest lintDebug assembleDebug
./gradlew connectedDebugAndroidTest
```

O segundo comando exige emulador ou dispositivo conectado. Os testes Android usam `ContentResolver`, `Camera`, `Matrix` e `MediaStore` reais.

O [GitHub Actions](.github/workflows/ci.yml) roda `testDebugUnitTest`, `lintDebug` e `assembleDebug` a cada push e pull request na branch `main`.

## Recursos

- Projetos locais com miniatura, renomear, duplicar, excluir, salvamento automático e backup/restauração de todos os projetos em um arquivo `.zip`.
- Importação de imagens com orientação EXIF e seleção de recorte por pincel (selecionar tudo, inverter, suavizar bordas e limpar) para colocar o texto atrás do objeto.
- Desfazer e refazer (até 50 passos) para textos, recorte, áudio, efeitos e ajustes.
- Múltiplos textos com posição, escala e rotação por gestos.
- Perspectiva 3D: inclinação X/Y, rotação Z, profundidade e ponto de perspectiva.
- Tipografia: fontes inclusas e do sistema, tamanho, cor (com conta-gotas), alinhamento, negrito, itálico, contorno, sombra, opacidade e espaçamento.
- Linha do tempo com clipes, keyframes e efeitos: digitação, aparecer, fade in/out, deslizar, zoom/pop e quicada.
- Música de fundo com waveform, volume e corte de trecho com encaixe.
- Exportação PNG/JPG na resolução original e vídeo MP4 com áudio (resolução, fps e qualidade configuráveis), com ação para compartilhar a mídia exportada.
- Atualização in-app pelas releases do GitHub, com notas formatadas, verificação SHA-256 do APK baixado, tela de novidades após atualizar e opção “Não perturbe” para silenciar avisos automáticos.
- Interface em português e inglês, com layouts adaptados para paisagem e tablets.
- Termos de uso e política de privacidade no primeiro acesso; tela Sobre com versão, links e licença.
- Sem WebView. A internet é usada apenas para consultar/baixar atualizações e abrir links do Sobre; nenhum dado é coletado.

## Privacidade

Imagens, áudios, máscaras e projetos ficam somente na pasta privada do app no aparelho. O app não tem contas, anúncios nem analytics. A permissão de internet serve para verificar e baixar atualizações do GitHub e para abrir os links externos da tela Sobre quando você toca neles.

## Releases

Os APKs assinados ficam na página de [Releases](https://github.com/fiik-br/EditFiikFlows/releases). A partir da 0.0.3, o próprio app também verifica e instala as atualizações.

## Licença

Distribuído sob a [GNU General Public License v3.0](LICENSE).
