# Capítulo 18 — Resources

## O que é
O sistema de recursos e localização (`kairo-resources`) gere o carregamento seguro e com cache LRU limitada de ficheiros locais (`ResourceManager`) e a tradução multi-idioma em runtime (`KairoI18n`).

## Porque existe
Impede vulnerabilidades de *path traversal* (`../../etc/passwd`) e carregamento de URLs remotos não controlados em imagens, enquanto permite alternar o idioma da aplicação inteira instantaneamente sem reiniciar ecrãs.

## Quando utilizar
Para carregar imagens locais (`<Image>` / `<TopBarLogo>`), XMLs, ficheiros `.kcss` e textos traduzidos em múltiplos idiomas.

## Como utilizar

### 1. Recursos Locais (`ResourceManager`)
```java
ResourceManager rm = new ResourceManager(
    ResourceManager.inMemoryBuilder()
        .putText("images/logo.svg", "<svg .../>", "image/svg+xml")
        .build()
);
// Ou diretamente a partir de um Map UTF-8 (ótimo para testes):
ResourceManager quickRm = ResourceManager.inMemory(Map.of(
    "kairo/app.css", ".title { color: #FFFFFF; }"
));
// Ou a partir do classpath:
ResourceManager classpathRm = new ResourceManager(
    ResourceManager.Loader.classpath(MyApp.class.getClassLoader(), "kairo")
);
```
No XML:
```xml
<Image src="images/kairo_emblem.png" alt="Emblema Kairo" fit="contain"/>
```

Em sessões de desenvolvimento com Hot Reload (ex.: Android via `OverlayResourceLoader`), uma camada mutável em memória sobrepõe os recursos editados ao vivo tanto pela chave canónica (`"routes.xml"`) como com o prefixo empacotado (`"kairo/routes.xml"`), restaurando automaticamente o recurso de base (*fallback*) quando o ficheiro é apagado e invalidando variantes via `resourceManager.invalidateVariants(path)`.

Em sessões de desenvolvimento com Hot Reload (ex.: Android via `OverlayResourceLoader`), uma camada mutável em memória sobrepõe os recursos editados ao vivo tanto pela chave canónica (`"routes.xml"`) como com o prefixo empacotado (`"kairo/routes.xml"`), restaurando automaticamente o recurso de base (*fallback*) quando o ficheiro é apagado e invalidando variantes via `resourceManager.invalidateVariants(path)`.

### 2. Internacionalização (`KairoI18n`)
Registe pacotes de traduções no `onInitialize()`:
```java
i18n().addTranslations(KairoI18n.PORTUGUESE, Map.of(
    "login.submit", "Entrar",
    "welcome.user", "Bem-vindo, {0}!"
));
i18n().addTranslations(KairoI18n.ENGLISH, Map.of(
    "login.submit", "Sign in",
    "welcome.user", "Welcome, {0}!"
));
```
No XML, invoque `{t('login.submit')}` ou `{t('welcome.user', userName)}`.  
Para mudar o idioma em tempo real a partir de qualquer botão:
```java
i18n().setLanguage("en"); // Alterna imediatamente todos os ecrãs e fragmentos ativos
```

## Exemplos práticos
Em `examples/login-slice`, `LoginI18n.registerDefaults(i18n())` partilha o mesmo `KairoI18n` gerido pelo `KairoRuntime`, permitindo mudar entre **Português** e **English** no ecrã de Login, na `TopBar` e no `ProfileFragment`.

## Erros comuns
- **Passar `https://...` ou `file://...` no `src` de `<Image>`:** o `ResourcePathValidator` rejeita qualquer esquema remoto por contrato de segurança da v1.
- **Criar uma instância separada de `new KairoI18n()` dentro de cada View:** use sempre o método protegido `i18n()` herdado de `KairoView` / `KairoScreen`, que partilha a instância única do `KairoRuntime`.

## Limitações conhecidas
- Carregamento direto de imagens por URL HTTP em `<Image src="...">` é deliberadamente proibido na v1 (descarregue previamente via `FutureState` para cache local se precisar).
- Cache padrão do `ResourceCache` é limitada (LRU) para evitar crescimento descontrolado de memória em dispositivos móveis.
