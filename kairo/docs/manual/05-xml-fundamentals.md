# Capítulo 05 — XML Fundamentals

## O que é
O XML do Kairo é uma linguagem de marcação declarativa, estritamente validada por parser SAX seguro, usada para descrever a hierarquia da UI, as ligações reativas `{expressao}` e os eventos de interação.

## Porque existe
Permite visualizar a estrutura exata do ecrã sem código Java aninhado e garante que a árvore de UI é estática, analisável por ferramentas (`inspect`) e protegida contra injeção de código ou ataques XXE.

## Quando utilizar
Para definir todo e qualquer `Screen`, `Fragment`, `routes.xml` e `<component>` reutilizável.

## Como utilizar

### Regras essenciais de sintaxe
1. Todo o documento deve ter **um único elemento raiz** (`<Screen>`, `<Fragment>`, `<Routes>` ou `<component>`).
2. Todas as tags abertas devem ser fechadas (`<Text .../>` ou `<Text ...>conteúdo</Text>`).
3. Atributos de evento (`onClick`, `onChange`, `onInput`, `onSubmit`, `onScroll`, `onFocus`) recebem o nome do método Java ou chamada parametrizada.
4. Ligações de dados usam `{expressao}` (ou `{{ expressao }}` por retrocompatibilidade).

### Gramática permitida nas expressões `{...}`
O avaliador de expressões do Kairo suporta exclusivamente:
- Identificadores simples e cadeias com ponto: `{email}`, `{user.name}`, `{item.title}`
- Literais: `"texto"`, `'texto'`, `42`, `true`, `false`, `null`
- Operadores: `!`, `-`, `+`, `*`, `/`, `<`, `<=`, `>`, `>=`, `==`, `!=`, `&&`, `||`
- Ternário: `{loading ? 'A carregar...' : 'Entrar'}`
- Chamadas seguras de métodos/ações e traduções: `{t('login.submit')}`, `{deleteTask(item.id)}`

## Exemplos práticos

```xml
<Screen id="profile" target="com.exemplo.ProfileView" class="page">
  <Column gap="12" padding="20">
    <Text id="title" value="Olá, {userName}"/>
    <Text id="status" if="{statusMessage != ''}">{statusMessage}</Text>
    <Button id="saveBtn" enabled="{!saving}" onClick="save">
      {saving ? "A guardar..." : "Guardar Alterações"}
    </Button>
  </Column>
</Screen>
```

## Erros comuns
- **Usar `<!DOCTYPE ...>` ou `<!ENTITY ...>` no cabeçalho XML:** é rejeitado imediatamente com erro `XML_SYNTAX` por proteção XXE.
- **Usar `&&` sem escape XML:** em XML puro, o carácter `&` tem significado reservado! Escreva `&amp;&amp;` dentro de atributos XML (ex: `if="{loggedIn &amp;&amp; isAdmin}"`), ou coloque a condição num método booleano Java como `public boolean canEdit()`.
- **Colocar atribuições `=` ou `;` dentro de `{...}`:** o código imperativo não é permitido em templates; é bloqueado com `EXPR_UNSAFE`.

## Limitações conhecidas
- Não são permitidas construções `new Tipo()`, lambdas Java nem chamadas a `System.*` ou `Class.*` dentro do XML. Toda a lógica imperativa pertence à classe Java alvo (`target`).
