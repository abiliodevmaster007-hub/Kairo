# Capítulo 03 — Project Structure

## O que é
A convenção oficial de organização de pastas e ficheiros num projeto Kairo, separando código Java, declarações XML, estilos `.kcss`, imagens locais e testes unitários.

## Porque existe
O runtime do Kairo, o `ResourceManager` e ferramentas como `kairo inspect` e `XmlDirectoryWatcher` localizam automaticamente vistas, rotas, imagens e folhas de estilo a partir de caminhos relativos normalizados.

## Quando utilizar
Ao estruturar qualquer nova aplicação Kairo ou adicionar novas rotas, fragmentos e folhas de estilo.

## Como utilizar

Estrutura padrão de uma aplicação Kairo:
```text
meu-app/
├── build.gradle.kts
├── settings.gradle.kts
├── gradle.properties
└── src/
    ├── main/
    │   ├── java/com/empresa/meuapp/
    │   │   ├── LoginView.java          # Ecrãs KairoScreen / KairoView
    │   │   ├── MainScreen.java         # Shell persistente
    │   │   └── TasksFragment.java      # Fragmentos carregados em <Slot>
    │   └── res/kairo/
    │       ├── routes.xml              # Mapa central de rotas
    │       ├── app.css (ou app.kcss)   # Tema e estilos globais
    │       ├── login.xml               # Ecrãs XML
    │       ├── main.xml
    │       ├── fragments/
    │       │   └── tasks.xml
    │       └── images/
    │           └── logo.png
    └── test/java/com/empresa/meuapp/
        └── MeuAppTest.java             # Testes JVM com FakeRenderer
```

## Exemplos práticos

### Referenciar recursos entre ficheiros
- Em `routes.xml`, `view="fragments/tasks.xml"` resolve relativamente à pasta `res/kairo/`.
- Em XML, `<Image src="images/logo.png" alt="Logótipo"/>` resolve `kairo/images/logo.png` (ou `images/logo.png`) através do `ResourceManager`.
- Num projeto Gradle multi-módulo como o repositório Kairo, `examples/login-slice` demonstra exatamente esta estrutura em funcionamento.

## Erros comuns
- **Usar caminhos com `..` ou URLs remotas (`https://...`) no atributo `src`:** o `ResourcePathValidator` rejeita por razões de segurança (`path traversal` e carregamento remoto não autorizado na v1).
- **Guardar XMLs fora de `res/kairo/` sem configurar o `Loader`:** sem um `Loader` customizado, o carregador padrão procura em `res/kairo/`.

## Limitações conhecidas
- Caminhos Windows com barra invertida (`\`), `%2e` ou prefixos de unidade (`C:\`) são explicitamente bloqueados. Use sempre `/` estilo POSIX nos atributos XML.
