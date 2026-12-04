# Curso 03 — XML and Components

**Objetivo:** Dominar a sintaxe declarativa XML do Kairo, as políticas de filhos (`SINGLE`, `MULTIPLE`, `NONE`) e o catálogo base de componentes de layout e input.

---

## Videoaulas

1. **Aula 3.1 — Regras do XML Turbinado** (12 min): Expressões `{...}`, escape `&amp;&amp;` e diretiva `if="{...}"`.
2. **Aula 3.2 — Sistema de Layout: `Column`, `Row`, `Box`, `Stack` e `Scroll`** (15 min): Alinhamento, espaçamento (`gap`, `padding`) e a regra de filho único do `Scroll`.
3. **Aula 3.3 — Componentes de Texto, Media e Ação** (12 min): `Text`, `Button`, `Image` (`src` e `alt` obrigatórios), `Card`, `Divider`, `Progress`.

---

## Exemplo Prático

```xml
<Screen id="catalogPreview" target="com.academy.CatalogPreviewScreen">
  <Scroll axis="vertical">
    <Column gap="14" padding="16">
      <Card padding="16" elevation="2">
        <Row gap="12" align="center">
          <Image src="images/kairo_emblem.png" alt="Logótipo Kairo"/>
          <Column gap="4">
            <Text heading="true" value="Módulo 3 — Componentes"/>
            <Text value="Composição previsível em Android e Web"/>
          </Column>
        </Row>
      </Card>

      <Divider/>

      <Input label="Título rápido"
             placeholder="Escreve algo..."
             value="{draft}"
             onChange="onDraftChanged"/>

      <Progress if="{draft != ''}" indeterminate="true"/>
    </Column>
  </Scroll>
</Screen>
```

---

## Exercícios

1. Corrige um `<Scroll>` que tenha dois `<Text>` diretos envolvendo-os num `<Column>`.
2. Cria um cartão (`<Card>`) com duas colunas alinhadas lado a lado usando `<Row>` e `<Column>`.

---

## Mini-Projeto do Módulo

**Ecrã de Resumo de Perfil**: Combina `Image`, `Card`, `Row`, `Column`, `Divider` e `Button` num layout responsivo.

## Ligação ao Projeto Final

Constrói o layout estrutural inicial da vista de criação de tarefas e cartões de resumo do **Kairo TaskFlow**.
