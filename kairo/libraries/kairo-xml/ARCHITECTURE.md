# `kairo-xml` — Arquitetura do Módulo

- **Responsabilidade:** Parsing de ficheiros `.xml` declarativos para `IRDocument` (`KairoXmlParser`), validação sintática com `SourceLocation` e observação resiliente em disco (`XmlDirectoryWatcher` + `XmlHotReloader`) com suporte a alterações, criações em subpastas, renomeações, `DeleteEvent` e resincronização após `OVERFLOW` ou recriação de diretórios.
- **Dependências:** `kairo-core`, `kairo-ir`.
- **Fronteira:** Núcleo neutro; produz IR e `Diagnostic.Bag` sem depender do runtime nem de renderers.
- **Notas:** Exige escaping XML padrão (`&amp;&amp;`, `&lt;`) em expressões de atributo.
