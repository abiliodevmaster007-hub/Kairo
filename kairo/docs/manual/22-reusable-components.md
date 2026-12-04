# Capítulo 22 — Reusable Components

## O que é
Os **Componentes Reutilizáveis Declarativos** permitem definir novos blocos de UI em XML através de `<component name="MeuCard">`, parametrizados com propriedades e pontos de projeção `<slot>`, sem precisar de escrever código customizado no renderer.

## Porque existe
Evita copiar e colar o mesmo conjunto de `<Card>`, `<Row>` e `<Text>` em dezenas de ecrãs, garantindo que melhorias visuais ou correções são propagadas para toda a aplicação a partir de uma única definição.

## Quando utilizar
Sempre que o mesmo padrão visual (cartão de estatística, cabeçalho de secção, item de utilizador, banner de aviso) aparecer em mais de dois lugares.

## Como utilizar

### 1. Definir o componente no XML
```xml
<component name="StatCard">
  <Card class="stat-card" elevation="1">
    <Text class="stat-label" value="{label}"/>
    <Text class="stat-value" value="{amount}"/>
    <slot/>
  </Card>
</component>
```

### 2. Instanciar em qualquer lugar do documento
```xml
<Row gap="12">
  <StatCard label="Sessões Ativas" amount="{activeCount}">
    <Progress value="0.8" max="1.0"/>
  </StatCard>
  <StatCard label="Pendentes" amount="{pendingCount}"/>
</Row>
```

### Isolamento de eventos e slots nomeados
Cada instância expandida recebe escopo isolado de atributos e eventos pelo `KairoRuntime`, além de suportar projeção de `<slot name="actions"/>` quando precisar de múltiplas zonas de conteúdo.

## Exemplos práticos
Pode importar componentes de ficheiros XML externos declarando imports no documento ou definindo `<component>` no topo do módulo raiz antes do `<Screen>`.

## Erros comuns
- **Definir recursão infinita entre componentes (`A` chama `B` que chama `A`):** o validador semântico deteta ciclos de expansão e reporta erro de diagnóstico antes de montar a árvore.
- **Confundir `<slot/>` (projeção em componentes reutilizáveis) com `<Slot name="content"/>` (zona de fragmentos de navegação):** use minúscula `<slot/>` dentro de `<component>` e `<Slot name="..."/>` em rotas de `Screen`.

## Limitações conhecidas
- Na v1, componentes definidos via `<component>` são expandidos para primitivas padrão registadas no `ComponentRegistry`; para widgets com renderização completamente nova (ex: mapa nativo), é necessário registar um `ComponentDescriptor` e mapeá-lo no renderer.
