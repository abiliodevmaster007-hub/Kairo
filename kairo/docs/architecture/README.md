# Kairo Contributor Manual — Arquitetura Interna

Bem-vindo ao **Kairo Contributor Manual**. Este manual destina-se a quem pretende **desenvolver, manter ou estender o próprio framework Kairo** (e não apenas criar aplicações com ele).

> **Separação fundamental de públicos**
> - **Queres criar aplicações *com* Kairo?** Vai ao [Kairo Developer Manual](../manual/README.md), ao [Cookbook](../cookbook/README.md) ou à [Kairo Academy](../../academy/README.md).
> - **Queres modificar o Runtime, adicionar widgets ao catálogo oficial, suportar novas plataformas ou evitar regressões?** Estás no sítio certo.

---

## Perguntas que este Manual responde

1. **Como está organizado o código-fonte e o grafo de dependências?** → [Visão Geral & Guias de Contribuição](./overview.md)
2. **Como funciona o `KairoRuntime` e a introspeção segura?** → [Arquitetura do Runtime](./runtime.md)
3. **Como funciona a Virtual UI Tree, Layout e `RenderPatch`?** → [Arquitetura de Rendering](./rendering.md)
4. **Como funciona o sistema de reatividade sem *glitches*?** → [Arquitetura de Reatividade](./reactivity.md)
5. **Porque foram tomadas determinadas decisões técnicas?** → [ADRs — Architecture Decision Records](./decisions/README.md)

## Documentos por Módulo

Cada biblioteca em `/kairo/libraries/<modulo>/` e ferramenta em `/kairo/tools/kairo-cli/` possui o seu próprio `ARCHITECTURE.md` detalhando responsabilidades, dependências reais e regras de fronteira.

## Verificação Obrigatória Antes de Qualquer PR

```bash
./gradlew :tests:architecture-tests:test   # Verifica regras ArchUnit (zero imports de plataforma nos módulos neutros)
./gradlew test                              # Executa todos os testes unitários e GalleryAcceptanceTest
./gradlew :tools:kairo-cli:run --args="doctor --dir ."
```
