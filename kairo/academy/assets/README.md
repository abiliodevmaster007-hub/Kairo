# Assets & Recursos Pedagógicos — Kairo Academy

Esta pasta destina-se aos recursos locais usados nos cursos, roteiros de vídeo e projetos da **Kairo Academy**.

## Convenções de Organização Recomendadas

- `assets/slides/` — Roteiros e diagramas de apoio às videoaulas (arquitetura XML + KCSS + Java, ciclo de vida de `FutureState`, fluxo reativo).
- `assets/starter-packs/` — Templates iniciais descarregáveis para cada módulo antes do código resolvido.
- `assets/media/` — Imagens locais (`.png`, `.svg`) usadas nos exemplos `<Image src="..." alt="..."/>`.

## Regras para Imagens e Recursos no Kairo

O `ResourceManager` e o `ResourcePathValidator` impõem regras estritas de segurança:
1. Todos os caminhos devem ser **relativos e locais** (ex.: `images/kairo_emblem.png`).
2. Nunca uses `..` (*path traversal*) nem esquemas remotos (`http://`, `https://`, `file://`) no atributo `src` de recursos empacotados localmente.
3. Todo o `<Image>` exige `src` **e** `alt` preenchidos para acessibilidade em Android e Web.
