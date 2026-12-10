# Kairo Windows MSIX Packaging Shell

Módulo independente para empacotamento nativo de aplicações Kairo para Windows 10 (19041+) e Windows 11 nas arquiteturas `x64` e `arm64`, distribuíveis diretamente ou via Microsoft Store (MSIX).

## Estrutura do pacote MSIX gerado
- `AppxManifest.xml` (gerado a partir de `AppxManifest.xml.template`)
- `runtime/` — JRE 17 reduzido via `jlink` (sem necessidade de Java pré-instalado no PC do utilizador)
- `native/<arch>/kairo_render_win.dll` — Motor nativo Win32 + Direct2D 1.1 + DirectWrite compilado com CMake + MSVC
- `app/libs/` — JARs do runtime Kairo (`kairo-platform-windows`, `kairo-renderer-windows`, `kairo-runtime`, etc.)
- `app/kairo/` — Manifestos XML (`routes.xml`, `screens/`, `fragments/`) e folhas `.kcss` da aplicação
- `bin/KairoLauncher.exe` — Executável Win32 (`Windows.FullTrustApplication`) que inicia a JRE incluída com `native/<arch>/kairo_render_win.dll` (Direct2D 1.1 / DirectWrite) e `app/kairo/`

## Pré-requisitos
- **JDK 17+** (inclui `jlink`)
- **CMake 3.20+** + **Visual Studio Build Tools (MSVC C++17)** (`Desktop development with C++`)
- **Windows 10/11 SDK** (`MakeAppx.exe`, e opcionalmente `signtool.exe` para assinatura digital)

## Execução via Kairo CLI
Na raiz `kairo/`:
```powershell
.\gradlew :tools:kairo-cli:run --args="msix --dir . --arch x64"
```

Para inspeção do plano completo (incluso em Linux/macOS):
```bash
./gradlew :tools:kairo-cli:run --args="msix --dir . --arch x64 --dry-run"
```

Para ARM64:
```powershell
.\gradlew :tools:kairo-cli:run --args="msix --dir . --arch arm64"
```
