# Capítulo 28 — Build & Deployment

## O que é
Os fluxos oficiais para validar, compilar, empacotar e distribuir aplicações Kairo tanto como **APK Android** quanto como **serviço Kairo Web JVM**, além da integração contínua (CI).

## Porque existe
Garante builds reproduzíveis e verificação automática de qualidade (`inspect`, testes unitários, ArchUnit e cobertura JaCoCo) antes de qualquer lançamento em produção.

## Quando utilizar
Ao preparar releases Android ou Web e ao configurar pipelines CI/CD (ex: GitHub Actions).

## Como utilizar

### 1. Verificação completa de qualidade
```bash
./gradlew :tests:architecture-tests:test
./gradlew check jacocoTestReport
./gradlew :tools:kairo-cli:run --args="inspect examples/gallery"
```

### 2. Empacotamento Web
Pode iniciar o `KairoWebServer` diretamente a partir de um processo Java 17 em container Docker:
```bash
./gradlew :tools:kairo-cli:run --args="web --dir caminho/dos/recursos --port 8080 --no-watch"
```
Em produção na Web, passe `--no-watch` para evitar monitorização desnecessária de sistema de ficheiros e forneça um diretório persistente para o `FileOfflineActionStore` se usar fila offline em sessões persistentes.

### 3. Compilação APK Android Headless
```bash
./gradlew :tools:kairo-cli:run --args="apk --dir . --release"
```
Este comando delega ao pipeline Gradle (`assembleRelease`) sem exigir Android Studio aberto.

## Exemplos práticos
Veja o ficheiro `.github/workflows/kairo-ci.yml` na raiz do projeto, que executa em paralelo a verificação Gradle Java 17 (incluindo ArchUnit e JaCoCo) e a validação Web (`npm run lint && npm run build`).

## Erros comuns
- **Publicar APK sem correr `:tests:architecture-tests:test`:** bibliotecas neutras modificadas podem introduzir acidentalmente APIs incompatíveis com Android ART antigo.
- **Esquecer de desativar `--no-watch` ou expor `/devtools` publicamente em produção sem controlo de acesso:** restrinja o acesso à rota `/devtools` em redes públicas.

## Limitações conhecidas
- A geração do binário nativo JNI C++ (`kairo-renderer-android`) requer NDK configurado quando compilado para alvos Android reais.
