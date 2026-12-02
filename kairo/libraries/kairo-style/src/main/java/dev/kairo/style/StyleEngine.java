package dev.kairo.style;

import dev.kairo.core.Diagnostic;
import dev.kairo.core.SourceLocation;
import dev.kairo.css.CssStylesheet;
import dev.kairo.ir.KairoStyleDialect;
import dev.kairo.ir.NodeIR;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Platform-neutral cascade engine for Kairo's native .kcss dialect.
 * Specificity: (IDs, classes + visual states, component types), source-order tie-break.
 * Supports chained visual states, capability-gated :hover, descendant selectors,
 * layered themes, fallback tokens with cycle protection, inline overrides, and inspector traces.
 */
public final class StyleEngine {
    public record StyleContext(
            String componentType,
            String logicalId,
            List<String> styleClasses,
            Set<VisualState> activeStates,
            List<StyleContext> ancestors
    ) {
        public static StyleContext from(NodeIR ir, Set<VisualState> states, List<StyleContext> ancestors) {
            return new StyleContext(ir.componentType(), ir.logicalId(), ir.styleClasses(), states, ancestors);
        }
    }

    private record MatchedRule(
            SelectorSpecificity specificity,
            CssStylesheet.Rule rule
    ) {}

    private enum MatchOutcome {
        MATCHED,
        MISMATCHED,
        SKIPPED_BY_CAPABILITY
    }

    private static final class CompiledSimpleSelector {
        final String requiredType;
        final String requiredId;
        final String[] requiredClasses;
        final VisualState[] requiredStates;
        final boolean requiresHover;
        final boolean invalid;
        final SelectorSpecificity specificity;

        CompiledSimpleSelector(
                String requiredType,
                String requiredId,
                String[] requiredClasses,
                VisualState[] requiredStates,
                boolean requiresHover,
                boolean invalid,
                SelectorSpecificity specificity) {
            this.requiredType = requiredType;
            this.requiredId = requiredId;
            this.requiredClasses = requiredClasses;
            this.requiredStates = requiredStates;
            this.requiresHover = requiresHover;
            this.invalid = invalid;
            this.specificity = specificity;
        }

        MatchOutcome matches(StyleContext ctx, ViewportCapabilities capabilities) {
            if (invalid) {
                return MatchOutcome.MISMATCHED;
            }
            if (requiredType != null && !requiredType.equals(ctx.componentType())) {
                return MatchOutcome.MISMATCHED;
            }
            if (requiredId != null && !requiredId.equals(ctx.logicalId())) {
                return MatchOutcome.MISMATCHED;
            }
            if (requiresHover && !capabilities.hoverSupported()) {
                return MatchOutcome.SKIPPED_BY_CAPABILITY;
            }
            if (requiredStates.length > 0) {
                Set<VisualState> active = ctx.activeStates();
                for (VisualState state : requiredStates) {
                    if (!active.contains(state)) {
                        return MatchOutcome.MISMATCHED;
                    }
                }
            }
            if (requiredClasses.length > 0) {
                List<String> actualClasses = ctx.styleClasses();
                for (String cls : requiredClasses) {
                    if (!actualClasses.contains(cls)) {
                        return MatchOutcome.MISMATCHED;
                    }
                }
            }
            return MatchOutcome.MATCHED;
        }
    }

    private static final class CompiledRule {
        final CssStylesheet.Rule rule;
        final CompiledSimpleSelector leaf;
        final CompiledSimpleSelector[] ancestorsFromImmediate; // reversed order (excluding leaf)
        final SelectorSpecificity totalSpecificity;
        final boolean invalid;

        CompiledRule(
                CssStylesheet.Rule rule,
                CompiledSimpleSelector leaf,
                CompiledSimpleSelector[] ancestorsFromImmediate,
                SelectorSpecificity totalSpecificity,
                boolean invalid) {
            this.rule = rule;
            this.leaf = leaf;
            this.ancestorsFromImmediate = ancestorsFromImmediate;
            this.totalSpecificity = totalSpecificity;
            this.invalid = invalid;
        }
    }

    private record TokenCacheKey(
            CssStylesheet stylesheet,
            ThemeRegistry registry,
            long registryVersion,
            String activeTheme,
            Map<String, String> tokens
    ) {}

    private final TokenResolver tokenResolver = new TokenResolver();
    private final ThemeRegistry defaultThemeRegistry = new ThemeRegistry();
    private final Map<CssStylesheet, CompiledRule[]> compiledRuleCache = new IdentityHashMap<>();
    private TokenCacheKey lastTokenCache;

    public ComputedStyle resolve(
            CssStylesheet stylesheet,
            StyleContext target,
            ComputedStyle parentStyle,
            Map<String, String> themeOverrides) {
        return resolveWithTrace(
                stylesheet,
                target,
                parentStyle,
                defaultThemeRegistry,
                defaultThemeRegistry.activeTheme(),
                themeOverrides,
                null,
                ViewportCapabilities.DEFAULT
        ).style();
    }

    public ComputedStyle resolve(
            CssStylesheet stylesheet,
            StyleContext target,
            ComputedStyle parentStyle,
            ThemeRegistry themeRegistry,
            String activeTheme,
            Map<String, String> runtimeOverrides,
            String inlineStyle,
            ViewportCapabilities capabilities) {
        return resolveWithTrace(
                stylesheet,
                target,
                parentStyle,
                themeRegistry,
                activeTheme,
                runtimeOverrides,
                inlineStyle,
                capabilities
        ).style();
    }

    public StyleResolutionResult resolveWithTrace(
            CssStylesheet stylesheet,
            StyleContext target,
            ComputedStyle parentStyle,
            ThemeRegistry themeRegistry,
            String activeTheme,
            Map<String, String> runtimeOverrides,
            String inlineStyle,
            ViewportCapabilities capabilities) {
        ViewportCapabilities caps = capabilities != null ? capabilities : ViewportCapabilities.DEFAULT;
        ThemeRegistry registry = themeRegistry != null ? themeRegistry : defaultThemeRegistry;
        Diagnostic.Bag diagnostics = new Diagnostic.Bag();
        List<StyleTrace.Entry> trace = new ArrayList<>();
        Map<String, String> resolved = new LinkedHashMap<>();

        if (parentStyle != null && !parentStyle.asMap().isEmpty()) {
            Map<String, String> inheritedProps = new LinkedHashMap<>();
            for (var entry : parentStyle.asMap().entrySet()) {
                if (ComputedStyle.isInherited(entry.getKey())) {
                    resolved.put(entry.getKey(), entry.getValue());
                    inheritedProps.put(entry.getKey(), entry.getValue());
                }
            }
            if (!inheritedProps.isEmpty()) {
                trace.add(new StyleTrace.Entry(
                        StyleTrace.Origin.INHERITED_PARENT,
                        "<parent-typography>",
                        SelectorSpecificity.ZERO,
                        -1,
                        SourceLocation.UNKNOWN,
                        inheritedProps
                ));
            }
        }

        Map<String, String> tokens = resolveTokensCached(stylesheet, registry, activeTheme, runtimeOverrides);
        List<MatchedRule> matches = new ArrayList<>();

        if (stylesheet != null) {
            CompiledRule[] compiledRules = compiledRulesFor(stylesheet);
            for (CompiledRule compiled : compiledRules) {
                MatchOutcome outcome = matchCompiledRule(compiled, target, caps);
                if (outcome == MatchOutcome.MATCHED) {
                    matches.add(new MatchedRule(compiled.totalSpecificity, compiled.rule));
                } else if (outcome == MatchOutcome.SKIPPED_BY_CAPABILITY) {
                    CssStylesheet.Rule rule = compiled.rule;
                    trace.add(new StyleTrace.Entry(
                            StyleTrace.Origin.CAPABILITY_SKIPPED,
                            rule.selector(),
                            compiled.totalSpecificity,
                            rule.sourceOrder(),
                            rule.location(),
                            rule.declarations()
                    ));
                }
            }
        }

        matches.sort(Comparator
                .comparing(MatchedRule::specificity)
                .thenComparingInt(m -> m.rule().sourceOrder()));

        for (MatchedRule match : matches) {
            Map<String, String> applied = new LinkedHashMap<>();
            for (var decl : match.rule().declarations().entrySet()) {
                String value = tokenResolver.resolve(decl.getValue(), tokens, match.rule().location(), diagnostics);
                resolved.put(decl.getKey(), value);
                applied.put(decl.getKey(), value);
            }
            trace.add(new StyleTrace.Entry(
                    StyleTrace.Origin.STYLESHEET_RULE,
                    match.rule().selector(),
                    match.specificity(),
                    match.rule().sourceOrder(),
                    match.rule().location(),
                    applied
            ));
        }

        if (inlineStyle != null && !inlineStyle.isBlank()) {
            Map<String, String> inlineApplied = new LinkedHashMap<>();
            for (String statement : inlineStyle.split(";")) {
                String trimmed = statement.trim();
                if (trimmed.isEmpty()) continue;
                int colon = trimmed.indexOf(':');
                if (colon > 0) {
                    String prop = trimmed.substring(0, colon).trim().toLowerCase(Locale.ROOT);
                    String rawVal = trimmed.substring(colon + 1).trim();
                    KairoStyleDialect.validateDeclaration(prop, rawVal, SourceLocation.UNKNOWN, diagnostics);
                    String val = tokenResolver.resolve(rawVal, tokens, SourceLocation.UNKNOWN, diagnostics);
                    resolved.put(prop, val);
                    inlineApplied.put(prop, val);
                }
            }
            if (!inlineApplied.isEmpty()) {
                trace.add(new StyleTrace.Entry(
                        StyleTrace.Origin.INLINE_STYLE,
                        "<inline style>",
                        new SelectorSpecificity(Integer.MAX_VALUE, 0, 0),
                        Integer.MAX_VALUE,
                        SourceLocation.UNKNOWN,
                        inlineApplied
                ));
            }
        }

        return new StyleResolutionResult(new ComputedStyle(resolved), List.copyOf(trace), tokens, diagnostics);
    }

    private Map<String, String> resolveTokensCached(
            CssStylesheet stylesheet,
            ThemeRegistry registry,
            String activeTheme,
            Map<String, String> runtimeOverrides) {
        if (runtimeOverrides != null && !runtimeOverrides.isEmpty()) {
            return registry.resolveEffectiveTokens(stylesheet, activeTheme, runtimeOverrides);
        }
        String effectiveTheme = (activeTheme != null && !activeTheme.isBlank())
                ? activeTheme.trim().toLowerCase(Locale.ROOT)
                : registry.activeTheme();
        long ver = registry.version();
        TokenCacheKey cached = this.lastTokenCache;
        if (cached != null
                && cached.stylesheet == stylesheet
                && cached.registry == registry
                && cached.registryVersion == ver
                && Objects.equals(cached.activeTheme, effectiveTheme)) {
            return cached.tokens;
        }
        Map<String, String> resolved = registry.resolveEffectiveTokens(stylesheet, activeTheme, runtimeOverrides);
        this.lastTokenCache = new TokenCacheKey(stylesheet, registry, ver, effectiveTheme, resolved);
        return resolved;
    }

    private CompiledRule[] compiledRulesFor(CssStylesheet stylesheet) {
        CompiledRule[] cached = compiledRuleCache.get(stylesheet);
        if (cached != null) {
            return cached;
        }
        if (compiledRuleCache.size() >= 32) {
            compiledRuleCache.clear();
        }
        List<CssStylesheet.Rule> rules = stylesheet.rules();
        CompiledRule[] compiled = new CompiledRule[rules.size()];
        for (int i = 0; i < rules.size(); i++) {
            compiled[i] = compileRule(rules.get(i));
        }
        compiledRuleCache.put(stylesheet, compiled);
        return compiled;
    }

    private static MatchOutcome matchCompiledRule(
            CompiledRule compiled,
            StyleContext target,
            ViewportCapabilities capabilities) {
        if (compiled.invalid) {
            return MatchOutcome.MISMATCHED;
        }
        MatchOutcome leafOutcome = compiled.leaf.matches(target, capabilities);
        if (leafOutcome != MatchOutcome.MATCHED) {
            return leafOutcome;
        }
        CompiledSimpleSelector[] ancSelectors = compiled.ancestorsFromImmediate;
        if (ancSelectors.length == 0) {
            return MatchOutcome.MATCHED;
        }
        List<StyleContext> targetAncestors = target.ancestors();
        int ancestorCursor = targetAncestors.size() - 1;
        for (int i = 0; i < ancSelectors.length; i++) {
            CompiledSimpleSelector req = ancSelectors[i];
            boolean found = false;
            while (ancestorCursor >= 0) {
                MatchOutcome outcome = req.matches(targetAncestors.get(ancestorCursor), capabilities);
                ancestorCursor--;
                if (outcome == MatchOutcome.SKIPPED_BY_CAPABILITY) {
                    return MatchOutcome.SKIPPED_BY_CAPABILITY;
                }
                if (outcome == MatchOutcome.MATCHED) {
                    found = true;
                    break;
                }
            }
            if (!found) {
                return MatchOutcome.MISMATCHED;
            }
        }
        return MatchOutcome.MATCHED;
    }

    private static CompiledRule compileRule(CssStylesheet.Rule rule) {
        String trimmed = rule.selector() != null ? rule.selector().trim() : "";
        if (trimmed.isEmpty()) {
            return new CompiledRule(rule, compileSimple(""), new CompiledSimpleSelector[0], SelectorSpecificity.ZERO, true);
        }
        List<String> parts = splitWhitespace(trimmed);
        if (parts.isEmpty()) {
            return new CompiledRule(rule, compileSimple(""), new CompiledSimpleSelector[0], SelectorSpecificity.ZERO, true);
        }
        CompiledSimpleSelector leaf = compileSimple(parts.get(parts.size() - 1));
        SelectorSpecificity total = leaf.specificity;
        boolean invalid = leaf.invalid;
        CompiledSimpleSelector[] ancestorsReversed = new CompiledSimpleSelector[parts.size() - 1];
        for (int i = parts.size() - 2, outIdx = 0; i >= 0; i--, outIdx++) {
            CompiledSimpleSelector anc = compileSimple(parts.get(i));
            ancestorsReversed[outIdx] = anc;
            total = total.add(anc.specificity);
            if (anc.invalid) {
                invalid = true;
            }
        }
        return new CompiledRule(rule, leaf, ancestorsReversed, total, invalid);
    }

    private static List<String> splitWhitespace(String text) {
        List<String> parts = new ArrayList<>(4);
        int len = text.length();
        int i = 0;
        while (i < len) {
            while (i < len && Character.isWhitespace(text.charAt(i))) {
                i++;
            }
            if (i >= len) {
                break;
            }
            int start = i;
            while (i < len && !Character.isWhitespace(text.charAt(i))) {
                i++;
            }
            parts.add(text.substring(start, i));
        }
        return parts;
    }

    private static CompiledSimpleSelector compileSimple(String simple) {
        if (simple == null || simple.isEmpty()) {
            return new CompiledSimpleSelector(null, null, new String[0], new VisualState[0], false, true, SelectorSpecificity.ZERO);
        }
        int firstColon = simple.indexOf(':');
        String basePart = firstColon >= 0 ? simple.substring(0, firstColon) : simple;

        List<VisualState> stateList = new ArrayList<>(2);
        boolean requiresHover = false;
        if (firstColon >= 0) {
            int pos = firstColon + 1;
            int len = simple.length();
            while (pos <= len) {
                int nextColon = simple.indexOf(':', pos);
                String rawPseudo = nextColon >= 0 ? simple.substring(pos, nextColon) : simple.substring(pos);
                String pseudo = rawPseudo.trim().toUpperCase(Locale.ROOT);
                if (pseudo.isEmpty()) {
                    return new CompiledSimpleSelector(null, null, new String[0], new VisualState[0], false, true, SelectorSpecificity.ZERO);
                }
                try {
                    VisualState st = VisualState.valueOf(pseudo);
                    if (st == VisualState.HOVER) {
                        requiresHover = true;
                    }
                    stateList.add(st);
                } catch (IllegalArgumentException ex) {
                    return new CompiledSimpleSelector(null, null, new String[0], new VisualState[0], false, true, SelectorSpecificity.ZERO);
                }
                if (nextColon < 0) {
                    break;
                }
                pos = nextColon + 1;
            }
        }

        String requiredType = null;
        String requiredId = null;
        List<String> requiredClasses = new ArrayList<>(2);

        int cursor = 0;
        int len = basePart.length();
        while (cursor < len) {
            char marker = basePart.charAt(cursor);
            if (marker == '#' || marker == '.') {
                cursor++;
                int end = cursor;
                while (end < len && basePart.charAt(end) != '#' && basePart.charAt(end) != '.') {
                    end++;
                }
                String name = basePart.substring(cursor, end);
                if (name.isEmpty()) {
                    return new CompiledSimpleSelector(null, null, new String[0], new VisualState[0], false, true, SelectorSpecificity.ZERO);
                }
                if (marker == '#') {
                    if (requiredId != null && !requiredId.equals(name)) {
                        return new CompiledSimpleSelector(null, null, new String[0], new VisualState[0], false, true, SelectorSpecificity.ZERO);
                    }
                    requiredId = name;
                } else {
                    requiredClasses.add(name);
                }
                cursor = end;
            } else {
                int end = cursor;
                while (end < len && basePart.charAt(end) != '#' && basePart.charAt(end) != '.') {
                    end++;
                }
                requiredType = basePart.substring(cursor, end);
                cursor = end;
            }
        }

        int typesCount = requiredType != null ? 1 : 0;
        int idsCount = requiredId != null ? 1 : 0;
        SelectorSpecificity spec = new SelectorSpecificity(idsCount, requiredClasses.size() + stateList.size(), typesCount);
        return new CompiledSimpleSelector(
                requiredType,
                requiredId,
                requiredClasses.toArray(new String[0]),
                stateList.toArray(new VisualState[0]),
                requiresHover,
                false,
                spec
        );
    }
}
