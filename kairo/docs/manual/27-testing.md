# Capítulo 27 — Testing

## O que é
A infraestrutura de testes unitários e de aceitação do Kairo (`kairo-testkit` — `FakeRenderer` e `TestScheduler`) que permite testar ecrãs inteiros, navegação, listas, formulários e assincronismo **100% na JVM em milissegundos, sem precisar de emulador Android nem browser**.

## Porque existe
Testes de UI tradicionais exigem emuladores lentos e instáveis. Como o Kairo isola toda a lógica de layout, estado, navegação e reconciliação no núcleo neutro, um teste JVM testa exatamente o mesmo comportamento de produção.

## Quando utilizar
Para validar regras de negócio, fluxos multi-ecrã, acessibilidade de nós, reconciliação e regressões em cada *pull request*.

## Como utilizar

### 1. Montar uma View no `FakeRenderer`
```java
ComponentRegistry registry = new ComponentRegistry();
BasicComponents.registerAll(registry);
InputComponents.registerAll(registry);

FakeRenderer renderer = new FakeRenderer();
KairoRuntime runtime = new KairoRuntime(registry, renderer);
runtime.setStrictConsistencyChecks(true);

var doc = new KairoXmlParser().parseDocument("login.xml", xml);
LoginView model = new LoginView();
runtime.mount(doc, CssStylesheet.empty(), model, LayoutConstraints.fixed(390, 844));
```

### 2. Simular eventos do utilizador
```java
KairoId emailId = findNode(runtime.currentTree(), "email").id();
KairoId submitId = findNode(runtime.currentTree(), "submit").id();

renderer.dispatchEvent(new CommonEvents.InputEvent(emailId, "dev@kairo.dev", 0, 0));
renderer.dispatchEvent(new CommonEvents.ClickEvent(submitId));

runtime.verifyRendererConsistency();
```

### 3. Testar Async deterministicamente (`TestScheduler`)
```java
TestScheduler worker = new TestScheduler();
TestScheduler ui = new TestScheduler();
FutureState<String> task = FutureState.run(scope, worker, ui, token -> "OK");
worker.runAll();
ui.runAll();
assertThat(task.value.get()).isEqualTo("OK");
```

## Exemplos práticos
Consulte `GalleryAcceptanceTest.java` e `KairoWebIntegrationTest.java` para exemplos reais completos cobrindo login, navegação no drawer, formulários responsivos, scroll em 10.000 itens e DevTools WebSocket.

## Erros comuns
- **Esquecer `BasicComponents.registerAll(registry)` no setup do teste:** sem registar os componentes, o runtime reportará componentes desconhecidos.
- **Usar `.props()` no `FakeRenderer.FakeNode`:** em `FakeNode`, `props` e `style` são campos públicos (`node.props.get("value")`), enquanto em `VirtualNode` são métodos (`vNode.props().get("value")`).

## Limitações conhecidas
- Testes em `FakeRenderer` validam patches, layout matemático, estado e consistência estrutural; aspetos visuais finais específicos de pixels nativos Android ou navegador continuam a ser verificados na camada da plataforma alvo.
