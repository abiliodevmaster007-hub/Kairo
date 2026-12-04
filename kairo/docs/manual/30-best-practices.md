# Capítulo 30 — Best Practices

## O que é
Um compêndio objetivo de boas práticas, recomendações arquiteturais, antipadrões a evitar e a lista consolidada das limitações conhecidas da versão v1 do Kairo.

## Porque existe
Transforma erros típicos de principiantes em regras claras e verificáveis para equipas que adotam Kairo em produção.

## Quando utilizar
Como lista de verificação em revisões de código (*code review*) e antes de avançar com novos ecrãs para produção.

## Como utilizar (Checklist de Boas Práticas)

### XML & Layout
- Use IDs lógicos semânticos (`id="btnSubmit"`) em todos os elementos importantes para facilitar CSS, DevTools Style Trace e testes.
- Prefira classes `.kcss` com tokens (`token(color.primary)`) em vez de repetir cores hexadecimais `style="background: ..."` no XML.
- Use `<List>` com `key="{item.id}"` para qualquer lista variável/longa em vez de `<Scroll><Column>`.
- Escreva `&amp;&amp;` ou um método booleano Java para condições compostas em `if="..."`.

### Java & Estado
- Prefira `@UIState` para UI direta, `@Stateless` para auxiliares não-visuais e `State<T>` / `Derived<T>` para estado partilhado complexo.
- Mantenha construtores das Views leves e sem chamadas de rede; use `onInitialize()` e `onEnter(NavigationArgs)`.
- Use `FutureState` ligado ao `LifecycleScope` para operações assíncronas e `OfflineSyncQueue` para ações que exigem entrega offline garantida.
- Nunca manipule diretamente objetos gráficos de plataforma (`android.view.View`, DOM) dentro das Views da aplicação.

### Segurança & Qualidade
- Marque sempre campos sensíveis com `type="password"` ou `sensitive="true"` em `<FormField>`.
- Corra `kairo inspect` e testes com `FakeRenderer` (`verifyRendererConsistency()`) em CI.

## Exemplos práticos
Antes de concluir qualquer funcionalidade:
1. Rode `kairo inspect <dir>` para validar XML e `.kcss`.
2. Valide em ecrãs estreitos (`360x711`) e largos (`1280x800`) no `FakeRenderer` ou em `/devtools`.
3. Confirme que não há dados sensíveis expostos no `TreeInspector`.

## Erros comuns (Resumo de Antipadrões)
- Usar CSS web proibido (`display: grid`, `position: fixed`, `!important`, `calc()`).
- Usar `key="{index}"` em listas mutáveis.
- Usar URLs `https://` diretamente em `<Image src="...">`.
- Criar métodos de ação `private` ou sobrecarregados com o mesmo nome.

## Limitações conhecidas da v1 (Resumo Oficial)
1. **Alvos v1:** Android (API 26+) e Kairo Web. iOS e Desktop Skia ficam para v2.
2. **Sem imagens remotas diretas:** `<Image>` lê apenas recursos locais via `ResourceManager`.
3. **Sem `RichText` nem `Dialog` nativo separado:** compose modais declarativamente com `<Stack>` e `if="{...}"`.
4. **Sem `@keyframes` nem `display: grid`:** use layout por `Column`/`Row` e estilos `.kcss` determinísticos.
5. **Sem reflexão nem `eval()` arbitrário:** todas as expressões e componentes seguem contratos estáticos seguros.
