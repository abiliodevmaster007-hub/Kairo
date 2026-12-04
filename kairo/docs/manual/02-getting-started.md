# Capítulo 02 — Getting Started

## O que é
Este capítulo orienta na preparação do ambiente de desenvolvimento, criação do primeiro projeto com a CLI do Kairo e execução imediata tanto no navegador (modo Web com Hot Reload) como em testes na JVM.

## Porque existe
Um novo utilizador deve conseguir pôr uma aplicação Kairo a correr em poucos minutos, sem precisar de configurar manualmente dezenas de dependências Gradle ou emuladores pesados logo no primeiro dia.

## Quando utilizar
Sempre que configurar uma nova máquina de trabalho ou iniciar uma nova aplicação Kairo do zero.

## Como utilizar

### Pré-requisitos
- **JDK 17** (recomendado Temurin / OpenJDK 17).
- **Gradle 8.10+** (ou o wrapper `./gradlew` incluído no repositório).
- **Android SDK (API 26+ / Build Tools / NDK)** apenas se for gerar APK Android nativo; para desenvolvimento Web e testes JVM não é obrigatório.

### Verificar o ambiente
Execute o diagnóstico automático do framework:
```bash
./gradlew :tools:kairo-cli:run --args="doctor --dir ."
```

### Criar um novo projeto
```bash
./gradlew :tools:kairo-cli:run --args="create meu-app --package com.empresa.meuapp"
```
Isto gera automaticamente `settings.gradle.kts`, `build.gradle.kts`, `src/main/res/kairo/app.kcss`, `src/main/res/kairo/screens/main.xml`, o ecrã Java inicial e testes com `FakeRenderer`.

## Exemplos práticos

### Arrancar em modo Web ao vivo
```bash
./gradlew :tools:kairo-cli:run --args="web --dir examples/login-slice/src/main/res/kairo --port 3030"
```
Depois de iniciar, abra:
- Aplicação: `http://localhost:3030/`
- DevTools Inspector em tempo real: `http://localhost:3030/devtools`

### Validar estaticamente antes de compilar
```bash
./gradlew :tools:kairo-cli:run --args="inspect meu-app"
```

### Correr testes unitários sem emulador Android
```bash
./gradlew test
```

## Erros comuns
- **Executar com Java 11 ou Java 21 sem toolchain configurada:** o projeto Kairo exige **Java 17**. Confirme `java -version`.
- **Iniciar `kairo web` na raiz errada sem `routes.xml`:** aponte `--dir` para a pasta que contém `routes.xml` (ou `kairo/routes.xml`).

## Limitações conhecidas
- A primeira compilação Gradle descarrega as dependências da JVM e requer ligação à internet (ou cache Gradle prévia).
- A geração de APK Android exige que `ANDROID_HOME` esteja configurado.
