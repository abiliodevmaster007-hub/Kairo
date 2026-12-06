# Receita: Hot Reload no Browser e DevTools em Tempo Real

**Objetivo:** Executar a aplicação Kairo no browser com recarregamento automático de `.xml` e `.css` e inspecionar a árvore virtual e o estado reativo ao vivo através do painel `/devtools`.

---

## 1. Arrancar o servidor Web com Hot Reload

Na pasta raiz do teu projeto Kairo, executa:

```bash
kairo web --dir src/main/res/kairo --port 8080
```

Opções disponíveis no comando `kairo web`:

| Opção | Descrição | Padrão |
|---|---|---|
| `--dir <caminho>` | Pasta onde residem os ficheiros `.xml`, `.css` e recursos | Diretório atual / `src/main/res/kairo` |
| `--port <porta>` | Porta HTTP e WebSocket do servidor local | `8080` |
| `--no-watch` | Desativa o observador de ficheiros (desliga hot reload) | `false` |

---

## 2. Onde abrir a App vs. onde abrir o DevTools

- **Aplicação do utilizador:** `http://localhost:8080/`
  - Interface limpa, sem banners de debug nem logs sobrepostos.
- **Kairo DevTools (Inspector em tempo real):** `http://localhost:8080/devtools`
  - Liga-se automaticamente por WebSocket ao `KairoWebServer` e atualiza a vista sempre que ocorre uma mutação de `@UIState`, evento de input, navegação ou hot reload.
- **Snapshot JSON direto:** `http://localhost:8080/devtools/snapshot.json`
  - Útil para scripts automatizados ou comparação entre renders.

---

## 3. Fluxo de trabalho recomendado no dia a dia

1. Abre `http://localhost:8080/` numa janela do browser e `http://localhost:8080/devtools` noutra (ou lado a lado).
2. Edita o teu ficheiro `.xml` (por exemplo, muda `gap="12"` para `gap="20"`) ou `.css` (altera um token em `Theme { ... }`) e grava.
3. O observador de ficheiros recarrega a vista automaticamente preservando a sessão ativa.
4. No painel `/devtools`, verifica:
   - **Árvore Virtual (`Tree`)**: IDs lógicos, `StableKey`, propriedades atuais e janela de listas (`virtualListWindow`: `startIndex`, `endIndex`, `topSpacerHeight`, `bottomSpacerHeight`, `totalContentHeight`).
   - **Estado do Controller (`State`)**: Valores dos campos `@UIState` em tempo real (campos `sensitive="true"` ou tokens/senhas aparecem redatados como `"••••••"`).
   - **Style Trace**: Clica num nó com `id` para ver especificidade, origem e estilo final KCSS.
   - **Métricas de render**: Duração de layout e reconciliação em milissegundos.

---

## 4. Hot Reload ao vivo no Android (`kairo android-dev`)

Para testar alterações de `.xml` e `.kcss`/`.css` diretamente num emulador ou dispositivo Android USB sem recompilar o APK a cada gravação:

```bash
kairo android-dev --dir packaging/kairo-android-apk --port 18421
```

1. O CLI sobe um servidor WebSocket estritamente em `127.0.0.1`, configura `adb reverse tcp:18421 tcp:18421` e lança a `KairoMainActivity` em modo debug com um token efémero por sessão via `Intent`.
2. Cada gravação ou remoção em `src/main/res/kairo/` atualiza o `OverlayResourceLoader` na app, invalida a cache do `ResourceManager` e aplica o diff preservando `@UIState`.
3. Se gravares XML ou CSS com erro, a app mantém a última vista válida intacta, exibe o resumo colapsável no overlay de debug no topo (`Details` / `Dismiss`) e envia o diagnóstico de volta para a consola do CLI + Logcat (`KairoHotReload`).

---

## 5. Erros comuns a evitar

| Problema | Causa provável | Como resolver |
|---|---|---|
| Alterações em `.java` não aparecem após gravar | O hot reload de ficheiros observa recursos declarativos (`.xml`/`.kcss`/`.css`); alterações de código Java requerem recompilação | Reinicia o processo após compilar o `.java` (`kairo run` / restart Web). |
| Erro de sintaxe no KCSS impede atualização | Propriedade Web proibida (`z-index`, `calc()`, `float`) ou chaveta em falta | Corrige o CSS segundo o diagnóstico mostrado na consola do CLI ou no overlay Android. |
| Android não liga ao host durante `android-dev` | Dispositivo não ligado ao `adb`, build *release* (não debuggable) ou túnel `adb reverse` inativo | Confirma `adb devices`, instala build debug (`kairo apk` + `kairo run`) e volta a correr `kairo android-dev`. |
| Campos sensíveis aparecem no `/devtools` | O campo não foi marcado como `sensitive="true"` | Marca inputs secretos com `sensitive="true"` no `FormField` ou `FieldState.sensitive(true)`. |
