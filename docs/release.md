# Release do Text3D Editor

## Pré-requisitos

- Java 21 (o projeto compila com `JAVA_HOME=/usr/lib/jvm/java-21-openjdk`).
- Android SDK 36.
- Package: `com.fiik.EditFlows`.
- Sem mudanças de código no repositório: os segredos ficam fora do git.

## Criar o keystore pela primeira vez

Na raiz do projeto:

```bash
keytool -genkey -v -keystore release.jks -alias Text3DEditor \
  -keyalg RSA -keysize 2048 -validity 10000
```

Guarde o keystore e suas senhas em lugar seguro. Os arquivos `release.jks` e `keystore.properties` estão no `.gitignore`.

## Configurar a assinatura

1. Copie `keystore.properties.template` para `keystore.properties`.
2. Preencha `storePassword`, `keyAlias` e `keyPassword`.
3. Confirme que `storeFile=release.jks` aponta para o keystore criado.

Exemplo:

```properties
storeFile=release.jks
storePassword=uma-senha-segura
keyAlias=Text3DEditor
keyPassword=uma-senha-segura
```

## Gerar APK release assinado

```bash
JAVA_HOME=/usr/lib/jvm/java-21-openjdk ./gradlew assembleRelease --no-daemon
```

Saída: `app/build/outputs/apk/release/app-release.apk`.

Sem `keystore.properties`, o Gradle gera `app-release-unsigned.apk` como fallback seguro.

## Validar antes de distribuir

```bash
JAVA_HOME=/usr/lib/jvm/java-21-openjdk ./gradlew \
  testDebugUnitTest lintDebug assembleDebug assembleRelease --no-daemon
```

No aparelho real: manter a tela awake durante `connectedDebugAndroidTest`, ou o ciclo LiveData da Activity pode ficar em `CREATED` e alguns testes de UI não serão entregues.

## Keystore ativo nesta máquina

- Local único: `~/.android/text3d-editor-release.jks`
- Alias: `Text3DEditor`
- Tipo: PKCS12, RSA 2048
- Validade: 3650 dias
- Permissões: keystore e `keystore.properties` em modo `0600`
- SHA-256 do keystore: `7c68c2fae98a5727dc5ceaf29c63832b6ce5c324b5d6d9c9cb899d790dbd7726`

### Histórico de releases

| Versão | versionCode | SHA-256 do APK |
|--------|-------------|----------------|
| 0.0.1  | 1           | `6da04943994d8ee18ecf86454a2dc1c34ef52b057e1612836f6063d39e3c079a` |
| 0.0.2  | 2           | `802bdfffe0fa06913aac168100ecea7b6a9f7260a0b06798cd5917709f6cd0af` |

APK atual: `app/build/outputs/apk/release/app-release.apk` (cópia em `~/Downloads/EditFlows-release.apk`).

A senha não é armazenada neste documento e fica somente em `keystore.properties`.

## Checklist

- [ ] `release.jks` protegido e com backup.
- [ ] `keystore.properties` não está no git.
- [ ] `keyAlias`/senhas corretos.
- [ ] `versionName` e `versionCode` atualizados.
- [ ] APK assinado instalado e aberto em Android 8.1+.
- [ ] Teste de importação de imagem, áudio, exportação e autosave.
