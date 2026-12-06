package dev.kairo.style;

import dev.kairo.css.CssStylesheet;
import dev.kairo.css.KairoCssParser;
import org.junit.jupiter.api.Test;

import java.util.EnumSet;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

final class StyleEngineTest {
    private final KairoCssParser cssParser = new KairoCssParser();
    private final StyleEngine styleEngine = new StyleEngine();

    @Test
    void idSelectorOutranksTwelveClassesWithoutOverflow() {
        String source = """
                .c1.c2.c3.c4.c5.c6.c7.c8.c9.c10.c11.c12 {
                    background: #DC2626;
                }
                #submit {
                    background: #4F46E5;
                }
                Button {
                    background: #334155;
                    padding: 12;
                }
                """;
        CssStylesheet sheet = cssParser.parse(source);
        var ctx = new StyleEngine.StyleContext(
                "Button",
                "submit",
                List.of("c1", "c2", "c3", "c4", "c5", "c6", "c7", "c8", "c9", "c10", "c11", "c12"),
                EnumSet.noneOf(VisualState.class),
                List.of()
        );

        ComputedStyle computed = styleEngine.resolve(sheet, ctx, ComputedStyle.empty(), Map.of());
        assertThat(computed.get("background")).isEqualTo("#4F46E5");
        assertThat(computed.getPx("padding", 0)).isEqualTo(12.0);
    }

    @Test
    void tiesBreakBySourceOrderAndMatchChainedVisualStates() {
        String source = """
                Button.primary { background: #4F46E5; }
                Button.primary { background: #4338CA; }
                Button.primary:focused:pressed { background: #312E81; }
                Button:disabled { opacity: 0.45; }
                """;
        CssStylesheet sheet = cssParser.parse(source);
        var focusedPressed = new StyleEngine.StyleContext(
                "Button", "btn", List.of("primary"),
                EnumSet.of(VisualState.FOCUSED, VisualState.PRESSED), List.of()
        );
        ComputedStyle pressedStyle = styleEngine.resolve(sheet, focusedPressed, ComputedStyle.empty(), Map.of());
        assertThat(pressedStyle.get("background")).isEqualTo("#312E81");

        var onlyPrimary = new StyleEngine.StyleContext(
                "Button", "btn", List.of("primary"),
                EnumSet.noneOf(VisualState.class), List.of()
        );
        ComputedStyle baseStyle = styleEngine.resolve(sheet, onlyPrimary, ComputedStyle.empty(), Map.of());
        assertThat(baseStyle.get("background")).isEqualTo("#4338CA");
    }

    @Test
    void hoverSelectorIsCapabilityGatedOnTouchAndRecordedInTrace() {
        String source = """
                Button { background: #1E293B; }
                Button:hover { background: #4F46E5; }
                """;
        CssStylesheet sheet = cssParser.parse(source);
        var hoveredCtx = new StyleEngine.StyleContext(
                "Button", "cta", List.of(),
                EnumSet.of(VisualState.HOVER), List.of()
        );

        StyleResolutionResult touchResult = styleEngine.resolveWithTrace(
                sheet, hoveredCtx, ComputedStyle.empty(),
                new ThemeRegistry(), "dark", Map.of(), null, ViewportCapabilities.android(2.0)
        );
        assertThat(touchResult.style().get("background")).isEqualTo("#1E293B");
        assertThat(touchResult.trace())
                .anyMatch(e -> e.origin() == StyleTrace.Origin.CAPABILITY_SKIPPED && "Button:hover".equals(e.selectorOrLabel()));

        StyleResolutionResult pointerResult = styleEngine.resolveWithTrace(
                sheet, hoveredCtx, ComputedStyle.empty(),
                new ThemeRegistry(), "dark", Map.of(), null, ViewportCapabilities.desktopPointer(1.0)
        );
        assertThat(pointerResult.style().get("background")).isEqualTo("#4F46E5");
    }

    @Test
    void layeredThemesSupportFallbackTokensAndDetectCycles() {
        String source = """
                Theme {
                    --accent: #4F46E5;
                    --accent-alias: token(--accent);
                    --cycle-a: token(--cycle-b);
                    --cycle-b: token(--cycle-a);
                }
                Theme light {
                    --surface: #FFFFFF;
                }
                Theme dark {
                    --surface: #09090B;
                }
                Screen {
                    background: token(--surface);
                    color: token(--missing-text, #E4E4E7);
                    border-color: token(--cycle-a, #888888);
                }
                Button {
                    background: token(--accent-alias);
                }
                """;
        CssStylesheet sheet = cssParser.parse(source);
        ThemeRegistry registry = new ThemeRegistry();
        var screenCtx = new StyleEngine.StyleContext("Screen", "root", List.of(), EnumSet.noneOf(VisualState.class), List.of());

        registry.setActiveTheme("dark");
        StyleResolutionResult dark = styleEngine.resolveWithTrace(
                sheet, screenCtx, ComputedStyle.empty(), registry, null, Map.of(), null, ViewportCapabilities.DEFAULT
        );
        assertThat(dark.style().get("background")).isEqualTo("#09090B");
        assertThat(dark.style().get("color")).isEqualTo("#E4E4E7");
        assertThat(dark.style().get("border-color")).isEqualTo("#888888");
        assertThat(dark.diagnostics().hasErrors()).isTrue();
        assertThat(dark.diagnostics().all()).anyMatch(d -> "STYLE_TOKEN_CYCLE".equals(d.code()));

        registry.setActiveTheme("light");
        StyleResolutionResult light = styleEngine.resolveWithTrace(
                sheet, screenCtx, ComputedStyle.empty(), registry, null, Map.of(), null, ViewportCapabilities.DEFAULT
        );
        assertThat(light.style().get("background")).isEqualTo("#FFFFFF");
    }

    @Test
    void inheritsOnlyTypographyAndResolvesDescendantInlineAndEdgeInsets() {
        String source = """
                .login-page Text#title { font-size: 22; }
                """;
        CssStylesheet sheet = cssParser.parse(source);

        ComputedStyle parentStyle = new ComputedStyle(Map.of(
                "color", "#FAFAFA",
                "font-family", "Inter",
                "background", "#111115",
                "padding", "24"
        ));

        var ancestor = new StyleEngine.StyleContext("Screen", "login", List.of("login-page"), EnumSet.noneOf(VisualState.class), List.of());
        var childCtx = new StyleEngine.StyleContext("Text", "title", List.of(), EnumSet.noneOf(VisualState.class), List.of(ancestor));

        StyleResolutionResult res = styleEngine.resolveWithTrace(
                sheet, childCtx, parentStyle, new ThemeRegistry(), "dark",
                Map.of(), "color: #4F46E5; margin: 8 16 12 20", ViewportCapabilities.DEFAULT
        );

        assertThat(res.style().get("font-family")).isEqualTo("Inter");
        assertThat(res.style().get("background")).isNull();
        assertThat(res.style().get("padding")).isNull();
        assertThat(res.style().getPx("font-size", 0)).isEqualTo(22.0);
        // Inline overrides inherited color
        assertThat(res.style().get("color")).isEqualTo("#4F46E5");

        ComputedStyle.EdgeInsets margin = res.style().getInsets("margin");
        assertThat(margin).isEqualTo(new ComputedStyle.EdgeInsets(8, 16, 12, 20));
        assertThat(margin.horizontal()).isEqualTo(36.0);
    }

    @Test
    void cachesRepeatedResolutionsAndIgnoresNonInheritedParentChanges() {
        styleEngine.clearCaches();
        CssStylesheet sheet = cssParser.parse("""
                Theme { --ink: #F8FAFC; }
                .label { color: token(--ink); font-size: 16px; }
                """);
        ThemeRegistry registry = new ThemeRegistry();
        var ctx = new StyleEngine.StyleContext(
                "Text", "title", List.of("label"), EnumSet.noneOf(VisualState.class), List.of()
        );

        ComputedStyle parentA = new ComputedStyle(Map.of("background", "#111111", "padding", "12", "font-family", "Inter"));
        ComputedStyle parentB = new ComputedStyle(Map.of("background", "#222222", "padding", "24", "font-family", "Inter"));
        ComputedStyle parentInheritedChanged = new ComputedStyle(Map.of("background", "#222222", "font-family", "Roboto"));

        StyleResolutionResult first = styleEngine.resolveWithTrace(
                sheet, ctx, parentA, registry, "dark", Map.of(), "font-weight: bold", ViewportCapabilities.DEFAULT
        );
        StyleResolutionResult second = styleEngine.resolveWithTrace(
                sheet, ctx, parentB, registry, "dark", Map.of(), "font-weight: bold", ViewportCapabilities.DEFAULT
        );
        StyleResolutionResult third = styleEngine.resolveWithTrace(
                sheet, ctx, parentInheritedChanged, registry, "dark", Map.of(), "font-weight: bold", ViewportCapabilities.DEFAULT
        );

        assertThat(first.style().get("font-family")).isEqualTo("Inter");
        assertThat(second.style()).isEqualTo(first.style());
        assertThat(third.style().get("font-family")).isEqualTo("Roboto");
        assertThat(styleEngine.cacheHits()).isEqualTo(1L);
        assertThat(styleEngine.cacheMisses()).isEqualTo(2L);
    }

    @Test
    void invalidatesDescendantBucketsAndHandlesDuplicateClassesWithoutDuplicateTrace() {
        CssStylesheet sheet = cssParser.parse("""
                .card Text.headline { color: #38BDF8; }
                Text.headline.accent { font-weight: bold; }
                Text#mainTitle.headline:focused { background: #1E293B; }
                """);

        var cardAncestor = new StyleEngine.StyleContext(
                "Box", "cardBox", List.of("card"), EnumSet.noneOf(VisualState.class), List.of()
        );
        var plainAncestor = new StyleEngine.StyleContext(
                "Box", "plainBox", List.of("plain"), EnumSet.noneOf(VisualState.class), List.of()
        );
        var inCardTarget = new StyleEngine.StyleContext(
                "Text", "mainTitle", List.of("headline", "accent", "headline"),
                EnumSet.of(VisualState.FOCUSED), List.of(cardAncestor)
        );
        var outsideCardTarget = new StyleEngine.StyleContext(
                "Text", "mainTitle", List.of("headline", "accent", "headline"),
                EnumSet.of(VisualState.FOCUSED), List.of(plainAncestor)
        );

        StyleResolutionResult insideRes = styleEngine.resolveWithTrace(
                sheet, inCardTarget, ComputedStyle.empty(),
                new ThemeRegistry(), "dark", Map.of(), null, ViewportCapabilities.DEFAULT
        );
        StyleResolutionResult outsideRes = styleEngine.resolveWithTrace(
                sheet, outsideCardTarget, ComputedStyle.empty(),
                new ThemeRegistry(), "dark", Map.of(), null, ViewportCapabilities.DEFAULT
        );

        assertThat(insideRes.style().get("color")).isEqualTo("#38BDF8");
        assertThat(insideRes.style().get("font-weight")).isEqualTo("bold");
        assertThat(insideRes.style().get("background")).isEqualTo("#1E293B");
        assertThat(outsideRes.style().get("color")).isNull();
        assertThat(outsideRes.style().get("font-weight")).isEqualTo("bold");
        assertThat(outsideRes.style().get("background")).isEqualTo("#1E293B");
        long headlineTraces = insideRes.trace().stream()
                .filter(e -> "Text.headline.accent".equals(e.selectorOrLabel()))
                .count();
        assertThat(headlineTraces).isEqualTo(1L);
    }
}
