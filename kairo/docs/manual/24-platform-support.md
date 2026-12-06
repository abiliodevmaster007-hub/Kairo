# Capítulo 24 — Platform Support

## O que é
O suporte multiplataforma do Kairo permite executar exatamente os mesmos ecrãs Java + XML + `.kcss` em **Android nativo (API 26+)** e **Kairo Web**, através de adaptadores de plataforma isolados (`kairo-platform-android` / `kairo-renderer-android` e `kairo-platform-web` / `kairo-renderer-web`).

## Porque existe
Desenvolvedores querem escrever a aplicação uma única vez, testar rapidamente no navegador com feedback instantâneo e entregar um APK Android nativo sem manter duas bases de código separadas.

## Quando utilizar
Ao configurar pontos de entrada de execução ou integrar capacidades específicas de conectividade e persistência por plataforma.

## Como utilizar

### 1. Kairo Web (`kairo-platform-web`)
O `KairoWebServer` serve a aplicação sobre HTTP + WebSocket (`/ws`), gere sessões por separador no `WebSessionManager`, ativa reciclagem de nós DOM em listas virtualizadas, suporta buffer local de eventos offline e expõe o DevTools Inspector em `/devtools`.

### 2. Android Nativo (`kairo-platform-android`)
O `AndroidPlatformHost` integra `KairoRuntime` com `Activity`, `Lifecycle`, `AndroidMainScheduler`, `AssetManager` (via `OverlayResourceLoader` + `ResourceManager`), `Recycler` nativo de listas, monitorização de conectividade Android e persistência offline em disco via `FileOfflineActionStore`.

Em builds de debug (`ApplicationInfo.FLAG_DEBUGGABLE != 0`), o host e `KairoMainActivity` ativam ainda a `AndroidDevBridgeCapability` autenticada por token efémero de sessão via loopback (`adb reverse` para `127.0.0.1`) e o HUD colapsável `AndroidDevErrorOverlay` para mostrar diagnósticos XML/KCSS sem destruir o ecrã ativo. Em builds *release*, a ponte nunca é iniciada.

## Exemplos práticos
Subir o servidor Web apontando para uma pasta de projeto:
```java
ResourceManager rm = new ResourceManager(ResourceManager.Loader.classpath(App.class.getClassLoader(), "kairo"));
KairoWebServer server = new KairoWebServer(3030, rm, Path.of(".kairo-offline"));
server.enableHotReload(Path.of("src/main/res/kairo"));
server.start();
```
E para iterar ao vivo numa app Android debug já instalada:
```bash
./gradlew :tools:kairo-cli:run --args="android-dev --dir packaging/kairo-android-apk"
```

## Erros comuns
- **Importar `android.*` ou `androidx.*` dentro de Views/Controllers da aplicação:** quebra a portabilidade Web/JVM e é bloqueado pela regra arquitetural do framework. Utilize sempre as abstrações de `kairo-core` e `kairo-runtime`.
- **Usar APIs JDK 11+ incompatíveis com Android ART antigo em código neutro** (como `Stream.toList()`, `Files.readString()`, `Optional.isEmpty()`): no Kairo, estas chamadas são proibidas pelo `KairoArchitectureTest`.

## Limitações conhecidas
- iOS e Desktop Skia em produção estão planeados para v2.
- Em Web, cada aba do navegador mantém uma sessão runtime independente no servidor JVM.
