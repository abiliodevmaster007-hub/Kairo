# Capítulo 25 — Debugging

## O que é
As ferramentas integradas de diagnóstico do Kairo: validações detalhadas (`Diagnostic.Bag`), mascaramento automático de segredos (`SecretRedactor`), Hot Reload XML/.kcss em tempo real (`XmlHotReloader`) e inspeção ao vivo via **WebSocket DevTools (`TreeInspector`)**.

## Porque existe
Encontrar rapidamente por que razão uma regra `.kcss` foi sobrescrita, qual campo `@UIState` mudou ou qual nó está a sofrer *overflow* não deveria exigir encher o código de `System.out.println` — nem pôr em risco senhas ou tokens nos logs.

## Quando utilizar
Durante desenvolvimento diário na Web, validação em testes JVM ou diagnóstico de bugs de layout e estilos.

## Como utilizar

### 1. Diagnósticos com linha exata (`Diagnostic.Bag` / `kairo inspect`)
Erros de XML, expressões `{...}`, props desconhecidas ou CSS inválido reportam ficheiro, linha, coluna, código (ex: `XML_SYNTAX`, `EXPR_UNSAFE`) e mensagem clara.

### 2. DevTools WebSocket Inspector (`/devtools`)
Ao correr `kairo web`, abra `http://localhost:3030/devtools` noutra janela:
- Veja em tempo real o estado `@UIState`, `State<T>`, `Derived<T>` e fragmentos de `<Slot>`.
- Explore a árvore virtual com coordenadas `bounds`, propriedades, políticas de overflow e janelas virtualizadas (`virtualListWindow`: `startIndex`, `endIndex`, `topSpacerHeight`, `bottomSpacerHeight`, `totalContentHeight`).
- Clique em qualquer nó com `id` para inspecionar o **Style Trace** completo (especificidade, origem e estilo final calculado).
- Acompanhe métricas de tempo por frame e estado da `OfflineSyncQueue`.

### 3. API `TreeInspector` e `XmlHotReloader` em testes e CLI
```java
TreeInspector inspector = new TreeInspector();
String jsonSnapshot = inspector.snapshotJson(runtime, renderer);
String trace = inspector.dumpStyleTraceByLogicalId(runtime, "submit");

// Hot reload programático em memória (Web / testes):
boolean xmlOk = reloader.reloadXml("home.xml", "<Screen id=\"root\"><Text value=\"Atualizado\"/></Screen>");
boolean cssOk = reloader.reloadStylesheet("app.css", ".lbl { color: #10B981; }");
```

### 4. Mascaramento estrito (`SecretRedactor`)
Qualquer propriedade ou estado cujo nome contenha `password`, `token`, `secret`, `pin`, `cvv`, `apiKey`, `bearer` (ou valores como tokens `Bearer `, `sk_live_`, `AIza`, `ghp_`, `eyJ`) é automaticamente substituído por `••••••`.

## Exemplos práticos
Ativar verificações estritas de integridade entre árvore virtual e renderer durante desenvolvimento:
```java
runtime.setStrictConsistencyChecks(true);
```

## Erros comuns
- **Procurar logs de DevTools dentro da página principal `/` da app:** por política de interface limpa, os endpoints `/devtools` e `/devtools/snapshot.json` são estritamente separados da UI da aplicação.
- **Esquecer que `TreeInspector` mascara segredos:** se vir `••••••` num campo de password no DevTools, é o comportamento de segurança esperado!

## Limitações conhecidas
- Na v1, o `/devtools` é focado em inspeção em tempo real (somente leitura) e envio de pedidos de snapshot e style trace.
