# Curso 04 — Styling with KCSS

**Objetivo:** Estilizar aplicações com KCSS (`.css`), estruturar tokens reutilizáveis com `Theme { ... }` e compreender o que é suportado versus proibido face ao CSS Web clássico.

---

## Videoaulas

1. **Aula 4.1 — Porque KCSS e não CSS Web arbitrário** (10 min): Garantir compatibilidade 1:1 com Android e Web.
2. **Aula 4.2 — Design Tokens com `Theme` e `token(...)`** (12 min): Cores (incluindo `#AARRGGBB`), espaçamentos e raios consistentes.
3. **Aula 4.3 — Estados visuais (`:pressed`, `:focused`, `:disabled`, `:error`)** (12 min): Feedback tátil e acessível.

---

## Exemplo Prático

```css
Theme {
  color.bg: #F8FAFC;
  color.surface: #FFFFFF;
  color.primary: #2563EB;
  color.primaryDark: #1E40AF;
  color.text: #0F172A;
  color.border: #CBD5E1;
  radius.card: 12px;
}

.page-shell {
  background-color: token(color.bg);
  padding: 20px;
}

.task-card {
  background-color: token(color.surface);
  border: 1px solid token(color.border);
  border-radius: token(radius.card);
}

.action-btn {
  background-color: token(color.primary);
  color: #FFFFFF;
  border-radius: 8px;
  padding: 12px;
}

.action-btn:pressed {
  background-color: token(color.primaryDark);
}

.action-btn:disabled {
  opacity: 0.45;
}
```

---

## Exercícios

1. Substitui 4 cores repetidas num ficheiro `.css` por tokens declarados no bloco `Theme { ... }`.
2. Identifica porque `position: fixed; z-index: 999; width: calc(100% - 20px);` falha no validador KCSS e reescreve com layout Kairo (`Column`/`Row` + `padding`).

---

## Mini-Projeto do Módulo

**Sistema de Temas Claro/Escuro**: Define um conjunto de tokens visuais completos para botões primários, secundários, cartões e banners de erro.

## Ligação ao Projeto Final

Cria a folha de estilos oficial e o guia de tokens visuais do **Kairo TaskFlow**.
