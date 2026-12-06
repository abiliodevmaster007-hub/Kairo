# Capítulo 04 — Kairo CLI

## O que é
A ferramenta de linha de comandos oficial (`kairo-cli`) que automatiza criação de projetos, diagnóstico de ambiente, validação estática de XML/KCSS, servidor Web com Hot Reload e compilação de APKs Android headless.

## Porque existe
Evita configurações manuais repetitivas e permite detetar erros de sintaxe XML, propriedades inválidas, expressões inseguras e violações de CSS **antes** de compilar ou abrir a aplicação.

## Quando utilizar
Durante todo o ciclo de desenvolvimento: ao iniciar um projeto, antes de fazer *commit*, durante desenvolvimento visual rápido em `web` e no empacotamento final em `apk`.

## Como utilizar

Todos os comandos aceitam a opção `--dir <pasta>` para indicar o diretório do projeto alvo:

| Comando | Descrição | Exemplo |
| :--- | :--- | :--- |
| `create` | Gera um projeto Kairo completo | `kairo create vendas --package pt.acme.vendas` |
| `doctor` | Verifica Java 17+, Gradle, Android SDK e ArchGuard | `kairo doctor --dir .` |
| `inspect` | Valida todos os `.xml` e `.kcss`/`.css` do projeto | `kairo inspect examples/gallery` |
| `web` | Sobe o servidor WebSocket/HTTP com Hot Reload e DevTools | `kairo web --dir ... --port 3030` |
| `android-dev` | Ponte de Hot Reload XML/KCSS ao vivo para Android debug (`adb reverse`) | `kairo android-dev --dir packaging/kairo-android-apk` |
| `apk` | Empacota APK Android (`--release` opcional) headless | `kairo apk --dir .` |
| `build` | Executa `assembleDebug` via Gradle | `kairo build --dir .` |
| `run` | Instala no emulador ou dispositivo via ADB | `kairo run --dir .` |
| `test` | Executa as suites JVM + ArchUnit | `kairo test --dir .` |
| `clean` | Limpa artefactos de build Gradle | `kairo clean --dir .` |

## Exemplos práticos

### Fluxo de desenvolvimento Web com Hot Reload desativado opcionalmente
```bash
# Com Hot Reload ativo (padrão):
./gradlew :tools:kairo-cli:run --args="web --dir examples/login-slice/src/main/res/kairo --port 3030"

# Sem monitorização de ficheiros:
./gradlew :tools:kairo-cli:run --args="web --dir examples/login-slice/src/main/res/kairo --port 3030 --no-watch"
```

### Hot Reload ao vivo no Emulador ou Dispositivo Android (`android-dev`)
```bash
./gradlew :tools:kairo-cli:run --args="android-dev --dir packaging/kairo-android-apk --port 18421"
```
Opções principais do `android-dev`:
- `--watch-dir <pasta>`: diretório raiz de `.xml`/`.kcss`/`.css` a observar (por omissão deteta `src/main/res/kairo`).
- `--port <porta>`: porta loopback `127.0.0.1` tunelada por `adb reverse` (padrão `18421`).
- `--app-id <id>` e `--activity <classe>`: `applicationId` e Activity debug alvo (padrão `dev.kairo.platform.android.KairoMainActivity`).
- `--adb <caminho>`, `--no-adb` (não executa `adb reverse`/`am start`), `--no-launch` (mantém a ponte sem reiniciar a Activity).

O servidor vincula-se estritamente a `127.0.0.1`, gera um token efémero por sessão (enviado por extra de `Intent`, nunca impresso em logs) e envia alterações ou remoções em tempo real via WebSocket RFC-6455.

### Integração no CI
```bash
./gradlew :tools:kairo-cli:run --args="inspect examples/gallery"
```
Se houver erros diagnósticos em XML ou KCSS, `inspect` devolve código de saída `1`, travando o *pipeline* imediatamente.

## Erros comuns
- **Passar flags sem `--args` ao executar via Gradle:** no Gradle é obrigatório envolver os argumentos em `--args="..."`.
- **Ignorar avisos do `kairo inspect`:** propriedades não declaradas no `ComponentDescriptor` ou seletores CSS proibidos falharão na montagem em runtime.
- **Usar `android-dev` numa build *release*:** a ponte e a permissão `INTERNET` de debug são ativadas apenas quando `FLAG_DEBUGGABLE` está ativo (`src/debug/AndroidManifest.xml`).

## Limitações conhecidas
- `kairo apk`, `kairo run` e `kairo android-dev` requerem Android SDK e `adb` instalados no sistema anfitrião; `kairo web` e `kairo inspect` requerem apenas Java 17.
