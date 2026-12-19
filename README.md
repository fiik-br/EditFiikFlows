# Text3D Editor

Editor Android offline de textos sobre imagens, com camadas independentes e perspectiva 3D usando `Canvas`, `Camera` e `Matrix`.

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

## Testes

```bash
./gradlew testDebugUnitTest lintDebug assembleDebug
./gradlew connectedDebugAndroidTest
```

O segundo comando exige emulador ou dispositivo conectado. Os testes Android usam `ContentResolver`, `Camera`, `Matrix` e `MediaStore` reais.

## Recursos

- Importação pelo seletor do sistema, com orientação EXIF.
- Múltiplos textos com posição, escala e rotação por gestos.
- Inclinação X/Y, rotação Z, profundidade e perspectiva ajustáveis.
- Fonte, tamanho, cor, alinhamento, negrito, itálico, contorno, sombra, opacidade e espaçamento.
- Linha do tempo para selecionar, renomear, duplicar, excluir, reordenar e ocultar camadas.
- Exportação PNG/JPG na resolução original para `Pictures/Text3D Editor`.
- Sem WebView, serviços remotos ou permissão de internet.
