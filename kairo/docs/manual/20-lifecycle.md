# Capítulo 20 — Lifecycle

## O que é
O sistema de ciclo de vida (`kairo-lifecycle` + hooks de `KairoView`/`KairoRuntime`) define exatamente quando um ecrã é inicializado, exibido na navegação, ocultado ou destruído, garantindo limpeza automática de subscrições e tarefas assíncronas.

## Porque existe
Mais de metade dos *crashes* e fugas de memória em aplicações móveis ocorrem porque um *listener* ou tarefa assíncrona tenta atualizar um ecrã que já foi fechado. No Kairo, o `LifecycleScope` garante descarte hierárquico e determinístico.

## Quando utilizar
Sempre que precisar de registar traduções iniciais, subscrever listeners externos, ler argumentos de rota ou iniciar operações ao entrar num ecrã.

## Como utilizar

### Hooks disponíveis em `KairoView<S>` / `KairoScreen`
1. **`onInitialize()`**: executado **uma única vez** quando a instância da View é inicializada pelo runtime. Ideal para `LoginI18n.registerDefaults(i18n())` e configuração estática.
2. **`onEnter(NavigationArgs args)`**: executado estritamente ao entrar na rota (via `start`, `to`, `toView`, `replace`, `clearAndTo` ou `back`). **Nunca** corre em simples `recompute()` de estado.
3. **`onExit()`**: executado quando a View ou o Fragmento sai do ecrã ou é substituído no `<Slot>`. Ideal para remover listeners manuais (como `i18n().removeLocaleListener(...)`).

### Contrato de `LifecycleScope`
Qualquer `Disposable` registado via `lifecycleScope.ownForMount(...)` é descartado automaticamente em `unmount()`, e qualquer nó condicional ocultado (`if="false"`) tem o seu `LifecycleScope` filho destruído no momento da remoção.

## Exemplos práticos
```java
@Override
protected void onInitialize() {
    LoginI18n.registerDefaults(i18n());
    i18n().addLocaleListener(localeListener);
}

@Override
protected void onEnter(NavigationArgs args) {
    selectedId = args.getString("id", "default");
}

@Override
protected void onExit() {
    i18n().removeLocaleListener(localeListener);
}
```

## Erros comuns
- **Aceder a `navigate()` ou `i18n()` com expectativa de estado partilhado dentro do construtor:** a injeção do runtime acontece imediatamente antes de `onInitialize()`. Mova lógica de setup para `onInitialize()`.
- **Fazer chamadas de rede dentro de getters ligados no XML:** getters podem ser avaliados em cada render pass; dispare trabalho assíncrono apenas em `onEnter` ou handlers de eventos.

## Limitações conhecidas
- Ao navegar para trás (`back()`) com fragmentos em `<Slot>`, o fragmento substituído recebe `onExit()` e uma nova entrada restaura/re-invoca `onEnter`.
