package dev.kairo.style;

import dev.kairo.core.Diagnostic;
import dev.kairo.core.SourceLocation;
import dev.kairo.css.CssStylesheet;
import dev.kairo.ir.KairoStyleDialect;
import dev.kairo.ir.NodeIR;

import java.util.ArrayList;
import java.util.Collections;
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

    private static final class CompiledStylesheet {
        final Map<String, List<CompiledRule>> byId;
        final Map<String, List<CompiledRule>> byType;
        final Map<String, List<CompiledRule>> byClass;
        final List<CompiledRule> universalRules;
        final boolean hasDescendantRules;

        CompiledStylesheet(
                Map<String, List<CompiledRule>> byId,
                Map<String, List<CompiledRule>> byType,
                Map<String, List<CompiledRule>> byClass,
                List<CompiledRule> universalRules,
                boolean hasDescendantRules) {
            this.byId = byId;
            this.byType = byType;
            this.byClass = byClass;
            this.universalRules = universalRules;
            this.hasDescendantRules = hasDescendantRules;
        }
    }

    private record InlineDecl(String property, String rawValue) {}

    private record NodeMatchKey(
            String componentType,
            String logicalId,
            List<String> styleClasses,
            Set<VisualState> activeStates
    ) {
        static NodeMatchKey from(StyleContext ctx) {
            if (ctx == null) {
                return new NodeMatchKey(null, null, List.of(), Set.of());
            }
            List<String> classes = (ctx.styleClasses() == null || ctx.styleClasses().isEmpty())
                    ? List.of()
                    : List.copyOf(ctx.styleClasses());
            Set<VisualState> states = (ctx.activeStates() == null || ctx.activeStates().isEmpty())
                    ? Set.of()
                    : Set.copyOf(ctx.activeStates());
            return new NodeMatchKey(ctx.componentType(), ctx.logicalId(), classes, states);
        }
    }

    private static final class ResolutionCacheKey {
        final CssStylesheet stylesheet;
        final ThemeRegistry registry;
        final long registryVersion;
        final String effectiveTheme;
        final Map<String, String> runtimeOverrides;
        final ViewportCapabilities capabilities;
        final Map<String, String> inheritedParentProps;
        final NodeMatchKey targetKey;
        final List<NodeMatchKey> ancestorKeys;
        final String inlineStyle;
        final int hash;

        ResolutionCacheKey(
                CssStylesheet stylesheet,
                ThemeRegistry registry,
                long registryVersion,
                String effectiveTheme,
                Map<String, String> runtimeOverrides,
                ViewportCapabilities capabilities,
                Map<String, String> inheritedParentProps,
                NodeMatchKey targetKey,
                List<NodeMatchKey> ancestorKeys,
                String inlineStyle) {
            this.stylesheet = stylesheet;
            this.registry = registry;
            this.registryVersion = registryVersion;
            this.effectiveTheme = effectiveTheme;
            this.runtimeOverrides = runtimeOverrides;
            this.capabilities = capabilities;
            this.inheritedParentProps = inheritedParentProps;
            this.targetKey = targetKey;
            this.ancestorKeys = ancestorKeys;
            this.inlineStyle = inlineStyle;
            int h = System.identityHashCode(stylesheet);
            h = 31 * h + System.identityHashCode(registry);
            h = 31 * h + Long.hashCode(registryVersion);
            h = 31 * h + Objects.hash(effectiveTheme, runtimeOverrides, capabilities, inheritedParentProps, targetKey, ancestorKeys, inlineStyle);
            this.hash = h;
        }

        @Override
        public boolean equals(Object obj) {
            if (this == obj) return true;
            if (!(obj instanceof ResolutionCacheKey other)) return false;
            return this.stylesheet == other.stylesheet
                    && this.registry == other.registry
                    && this.registryVersion == other.registryVersion
                    && Objects.equals(this.effectiveTheme, other.effectiveTheme)
                    && Objects.equals(this.runtimeOverrides, other.runtimeOverrides)
                    && Objects.equals(this.capabilities, other.capabilities)
                    && Objects.equals(this.inheritedParentProps, other.inheritedParentProps)
                    && Objects.equals(this.targetKey, other.targetKey)
                    && Objects.equals(this.ancestorKeys, other.ancestorKeys)
                    && Objects.equals(this.inlineStyle, other.inlineStyle);
        }

        @Override
        public int hashCode() {
            return hash;
        }
    }

    private record CachedResolution(
            ComputedStyle style,
            List<StyleTrace.Entry> trace,
            Map<String, String> effectiveTokens,
            List<Diagnostic> diagnostics
    ) {
        StyleResolutionResult materialize() {
            Diagnostic.Bag bag = new Diagnostic.Bag();
            for (Diagnostic d : diagnostics) {
                bag.add(d);
            }
            return new StyleResolutionResult(style, trace, effectiveTokens, bag);
        }
    }

    private record TokenCacheKey(
            CssStylesheet stylesheet,
            ThemeRegistry registry,
            long registryVersion,
            String activeTheme,
            Map<String, String> tokens
    ) {}

    private static final int MAX_COMPILED_STYLESHEETS = 32;
    private static final int MAX_INLINE_CACHE_ENTRIES = 512;
    private static final int MAX_RESOLUTION_CACHE_ENTRIES = 2048;

    private final TokenResolver tokenResolver = new TokenResolver();
    private final ThemeRegistry defaultThemeRegistry = new ThemeRegistry();
    private final Map<CssStylesheet, CompiledStylesheet> compiledRuleCache = new IdentityHashMap<>();
    private final Map<String, List<InlineDecl>> inlineStyleCache =
            new LinkedHashMap<>(64, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<String, List<InlineDecl>> eldest) {
                    return size() > MAX_INLINE_CACHE_ENTRIES;
                }
            };
    private final Map<ResolutionCacheKey, CachedResolution> resolutionCache =
            new LinkedHashMap<>(256, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<ResolutionCacheKey, CachedResolution> eldest) {
                    return size() > MAX_RESOLUTION_CACHE_ENTRIES;
                }
            };
    private TokenCacheKey lastTokenCache;
    private long cacheHits;
    private long cacheMisses;

    public long cacheHits() {
        return cacheHits;
    }

    public long cacheMisses() {
        return cacheMisses;
    }

    public synchronized void clearCaches() {
        compiledRuleCache.clear();
        inlineStyleCache.clear();
        resolutionCache.clear();
        lastTokenCache = null;
        cacheHits = 0L;
        cacheMisses = 0L;
    }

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
        String effectiveTheme = normalizeThemeName(activeTheme, registry);
        long registryVersion = registry.version();
        Map<String, String> safeOverrides = (runtimeOverrides == null || runtimeOverrides.isEmpty())
                ? Map.of()
                : Collections.unmodifiableMap(new LinkedHashMap<>(runtimeOverrides));
        Map<String, String> inheritedProps = extractInheritedProps(parentStyle);
        String normalizedInline = (inlineStyle != null && !inlineStyle.isBlank()) ? inlineStyle : "";

        CompiledStylesheet compiledSheet = stylesheet != null ? compiledStylesheetFor(stylesheet) : null;
        NodeMatchKey targetKey = NodeMatchKey.from(target);
        List<NodeMatchKey> ancestorKeys = buildAncestorKeys(compiledSheet, target);

        ResolutionCacheKey cacheKey = new ResolutionCacheKey(
                stylesheet,
                registry,
                registryVersion,
                effectiveTheme,
                safeOverrides,
                caps,
                inheritedProps,
                targetKey,
                ancestorKeys,
                normalizedInline
        );

        synchronized (this) {
            CachedResolution cached = resolutionCache.get(cacheKey);
            if (cached != null) {
                cacheHits++;
                return cached.materialize();
            }
            cacheMisses++;
        }

        Diagnostic.Bag diagnostics = new Diagnostic.Bag();
        List<StyleTrace.Entry> trace = new ArrayList<>(4);
        Map<String, String> resolved = inheritedProps.isEmpty()
                ? new LinkedHashMap<>()
                : new LinkedHashMap<>(inheritedProps);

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

        Map<String, String> tokens = resolveTokensCached(stylesheet, registry, activeTheme, effectiveTheme, registryVersion, safeOverrides);
        List<MatchedRule> matches = new ArrayList<>(4);

        if (compiledSheet != null) {
            collectMatches(compiledSheet, target, caps, matches, trace);
        }

        if (matches.size() > 1) {
            matches.sort(Comparator
                    .comparing(MatchedRule::specificity)
                    .thenComparingInt(m -> m.rule().sourceOrder()));
        }

        for (MatchedRule match : matches) {
            Map<String, String> applied = new LinkedHashMap<>(match.rule().declarations().size());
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

        if (!normalizedInline.isEmpty()) {
            List<InlineDecl> inlineDecls = parseInlineDeclarationsCached(normalizedInline);
            if (!inlineDecls.isEmpty()) {
                Map<String, String> inlineApplied = new LinkedHashMap<>(inlineDecls.size());
                for (InlineDecl decl : inlineDecls) {
                    KairoStyleDialect.validateDeclaration(decl.property(), decl.rawValue(), SourceLocation.UNKNOWN, diagnostics);
                    String val = tokenResolver.resolve(decl.rawValue(), tokens, SourceLocation.UNKNOWN, diagnostics);
                    resolved.put(decl.property(), val);
                    inlineApplied.put(decl.property(), val);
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
        }

        ComputedStyle computedStyle = resolved.isEmpty() ? ComputedStyle.empty() : new ComputedStyle(resolved);
        List<StyleTrace.Entry> frozenTrace = trace.isEmpty() ? List.of() : List.copyOf(trace);
        CachedResolution entry = new CachedResolution(
                computedStyle,
                frozenTrace,
                tokens,
                diagnostics.all()
        );
        synchronized (this) {
            resolutionCache.put(cacheKey, entry);
        }
        return new StyleResolutionResult(computedStyle, frozenTrace, tokens, diagnostics);
    }

    private static Map<String, String> extractInheritedProps(ComputedStyle parentStyle) {
        if (parentStyle == null || parentStyle.asMap().isEmpty()) {
            return Map.of();
        }
        Map<String, String> inherited = null;
        for (var entry : parentStyle.asMap().entrySet()) {
            if (ComputedStyle.isInherited(entry.getKey())) {
                if (inherited == null) {
                    inherited = new LinkedHashMap<>(4);
                }
                inherited.put(entry.getKey(), entry.getValue());
            }
        }
        return inherited != null ? Collections.unmodifiableMap(inherited) : Map.of();
    }

    private static List<NodeMatchKey> buildAncestorKeys(CompiledStylesheet sheet, StyleContext target) {
        if (sheet == null || !sheet.hasDescendantRules || target == null
                || target.ancestors() == null || target.ancestors().isEmpty()) {
            return List.of();
        }
        List<StyleContext> ancestors = target.ancestors();
        List<NodeMatchKey> keys = new ArrayList<>(ancestors.size());
        for (int i = 0; i < ancestors.size(); i++) {
            keys.add(NodeMatchKey.from(ancestors.get(i)));
        }
        return Collections.unmodifiableList(keys);
    }

    private List<InlineDecl> parseInlineDeclarationsCached(String inlineStyle) {
        synchronized (this) {
            List<InlineDecl> cached = inlineStyleCache.get(inlineStyle);
            if (cached != null) {
                return cached;
            }
        }
        String[] parts = inlineStyle.split(";");
        List<InlineDecl> parsed = new ArrayList<>(parts.length);
        for (String statement : parts) {
            String trimmed = statement.trim();
            if (trimmed.isEmpty()) continue;
            int colon = trimmed.indexOf(':');
            if (colon > 0) {
                String prop = trimmed.substring(0, colon).trim().toLowerCase(Locale.ROOT);
                String rawVal = trimmed.substring(colon + 1).trim();
                parsed.add(new InlineDecl(prop, rawVal));
            }
        }
        List<InlineDecl> immutable = parsed.isEmpty() ? List.of() : List.copyOf(parsed);
        synchronized (this) {
            inlineStyleCache.put(inlineStyle, immutable);
        }
        return immutable;
    }

    private static String normalizeThemeName(String activeTheme, ThemeRegistry registry) {
        if (activeTheme != null && !activeTheme.isBlank()) {
            return activeTheme.trim().toLowerCase(Locale.ROOT);
        }
        return registry.activeTheme();
    }

    private Map<String, String> resolveTokensCached(
            CssStylesheet stylesheet,
            ThemeRegistry registry,
            String rawActiveTheme,
            String effectiveTheme,
            long ver,
            Map<String, String> runtimeOverrides) {
        if (runtimeOverrides != null && !runtimeOverrides.isEmpty()) {
            return registry.resolveEffectiveTokens(stylesheet, rawActiveTheme, runtimeOverrides);
        }
        synchronized (this) {
            TokenCacheKey cached = this.lastTokenCache;
            if (cached != null
                    && cached.stylesheet == stylesheet
                    && cached.registry == registry
                    && cached.registryVersion == ver
                    && Objects.equals(cached.activeTheme, effectiveTheme)) {
                return cached.tokens;
            }
        }
        Map<String, String> resolved = registry.resolveEffectiveTokens(stylesheet, rawActiveTheme, runtimeOverrides);
        synchronized (this) {
            this.lastTokenCache = new TokenCacheKey(stylesheet, registry, ver, effectiveTheme, resolved);
        }
        return resolved;
    }

    private synchronized CompiledStylesheet compiledStylesheetFor(CssStylesheet stylesheet) {
        CompiledStylesheet cached = compiledRuleCache.get(stylesheet);
        if (cached != null) {
            return cached;
        }
        if (compiledRuleCache.size() >= MAX_COMPILED_STYLESHEETS) {
            compiledRuleCache.clear();
        }
        List<CssStylesheet.Rule> rules = stylesheet.rules();
        Map<String, List<CompiledRule>> byId = new LinkedHashMap<>();
        Map<String, List<CompiledRule>> byType = new LinkedHashMap<>();
        Map<String, List<CompiledRule>> byClass = new LinkedHashMap<>();
        List<CompiledRule> universalRules = new ArrayList<>();
        boolean hasDescendant = false;

        for (int i = 0; i < rules.size(); i++) {
            CompiledRule compiled = compileRule(rules.get(i));
            if (compiled.invalid) {
                continue;
            }
            if (compiled.ancestorsFromImmediate.length > 0) {
                hasDescendant = true;
            }
            CompiledSimpleSelector leaf = compiled.leaf;
            if (leaf.requiredId != null) {
                byId.computeIfAbsent(leaf.requiredId, k -> new ArrayList<>(2)).add(compiled);
            } else if (leaf.requiredType != null) {
                byType.computeIfAbsent(leaf.requiredType, k -> new ArrayList<>(4)).add(compiled);
            } else if (leaf.requiredClasses.length > 0) {
                byClass.computeIfAbsent(leaf.requiredClasses[0], k -> new ArrayList<>(4)).add(compiled);
            } else {
                universalRules.add(compiled);
            }
        }

        CompiledStylesheet result = new CompiledStylesheet(byId, byType, byClass, universalRules, hasDescendant);
        compiledRuleCache.put(stylesheet, result);
        return result;
    }

    private static void collectMatches(
            CompiledStylesheet sheet,
            StyleContext target,
            ViewportCapabilities caps,
            List<MatchedRule> matches,
            List<StyleTrace.Entry> trace) {
        if (target == null) {
            return;
        }
        if (target.logicalId() != null && !sheet.byId.isEmpty()) {
            evaluateBucket(sheet.byId.get(target.logicalId()), target, caps, matches, trace);
        }
        if (target.componentType() != null && !sheet.byType.isEmpty()) {
            evaluateBucket(sheet.byType.get(target.componentType()), target, caps, matches, trace);
        }
        List<String> classes = target.styleClasses();
        if (classes != null && !classes.isEmpty() && !sheet.byClass.isEmpty()) {
            if (classes.size() == 1) {
                evaluateBucket(sheet.byClass.get(classes.get(0)), target, caps, matches, trace);
            } else {
                for (int i = 0; i < classes.size(); i++) {
                    String cls = classes.get(i);
                    boolean duplicate = false;
                    for (int prev = 0; prev < i; prev++) {
                        if (Objects.equals(cls, classes.get(prev))) {
                            duplicate = true;
                            break;
                        }
                    }
                    if (!duplicate) {
                        evaluateBucket(sheet.byClass.get(cls), target, caps, matches, trace);
                    }
                }
            }
        }
        if (!sheet.universalRules.isEmpty()) {
            evaluateBucket(sheet.universalRules, target, caps, matches, trace);
        }
    }

    private static void evaluateBucket(
            List<CompiledRule> bucket,
            StyleContext target,
            ViewportCapabilities caps,
            List<MatchedRule> matches,
            List<StyleTrace.Entry> trace) {
        if (bucket == null || bucket.isEmpty()) {
            return;
        }
        for (int i = 0; i < bucket.size(); i++) {
            CompiledRule compiled = bucket.get(i);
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
