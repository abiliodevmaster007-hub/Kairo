package dev.kairo.runtime;

import dev.kairo.ir.expr.ExprNode;
import dev.kairo.ir.expr.KairoExpressionParser;
import dev.kairo.resources.KairoI18n;
import dev.kairo.runtime.introspection.ModelMetadata;
import dev.kairo.runtime.introspection.PropertyMetadata;
import dev.kairo.runtime.introspection.UIModelIntrospector;
import dev.kairo.state.Derived;
import dev.kairo.state.ObservableList;
import dev.kairo.state.ReactiveSource;
import dev.kairo.state.State;

import java.lang.reflect.Array;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * Full AST expression evaluator supporting nested scopes (model, KairoView/KairoScreen @UIState,
 * optional controllers, loop item/index, component props), dotted navigation, safe string/collection
 * helpers, arithmetic, comparisons, boolean logic, ternaries, two-way writable bindings,
 * and fine-grained dependency source tracking.
 */
public final class ExpressionEvaluator {
    @FunctionalInterface
    public interface ExposedObject {
        Object readProperty(String propertyName);

        default Object readProperty(String propertyName, ReadObserver observer) {
            return readProperty(propertyName);
        }
    }

    @FunctionalInterface
    public interface UIStateSourceLookup {
        ReactiveSource tokenFor(Object owner, String propertyName);
    }

    public interface WritableBinding {
        Object get();
        void set(Object value);

        @SuppressWarnings("unchecked")
        static WritableBinding fromState(State<?> state) {
            State<Object> typed = (State<Object>) state;
            return new WritableBinding() {
                @Override public Object get() { return typed.get(); }
                @Override public void set(Object value) { typed.set(value); }
            };
        }

        static WritableBinding fromField(Object owner, PropertyMetadata property) {
            return new WritableBinding() {
                @Override public Object get() { return property.readRaw(owner); }
                @Override public void set(Object value) { property.writeRaw(owner, value); }
            };
        }
    }

    public interface ReadObserver {
        void onReactiveRead(ReactiveSource source);

        default void onUncacheableRead() {}
    }

    public static final class EvaluationScope {
        private final Object model;
        private final ModelMetadata metadata;
        private final UIStateSourceLookup uiStateLookup;
        private final KairoI18n i18n;
        private final ReactiveSource i18nSource;
        private final Map<String, Object> locals;
        private final Map<String, WritableBinding> writableLocals;
        private final EvaluationScope parent;

        private EvaluationScope(
                Object model,
                ModelMetadata metadata,
                UIStateSourceLookup uiStateLookup,
                KairoI18n i18n,
                ReactiveSource i18nSource,
                Map<String, Object> locals,
                Map<String, WritableBinding> writableLocals,
                EvaluationScope parent) {
            this.model = model;
            this.metadata = metadata;
            this.uiStateLookup = uiStateLookup;
            this.i18n = i18n;
            this.i18nSource = i18nSource;
            this.locals = locals;
            this.writableLocals = writableLocals;
            this.parent = parent;
        }

        public static EvaluationScope forModel(Object model) {
            return forModel(model, null, null, null);
        }

        public static EvaluationScope forModel(Object model, UIStateSourceLookup uiStateLookup) {
            return forModel(model, uiStateLookup, null, null);
        }

        public static EvaluationScope forModel(
                Object model,
                UIStateSourceLookup uiStateLookup,
                KairoI18n i18n,
                ReactiveSource i18nSource) {
            if (model == null) {
                return new EvaluationScope(null, null, uiStateLookup, i18n, i18nSource, Map.of(), Map.of(), null);
            }
            if (model instanceof KairoRuntime.ScreenModel sm) {
                Map<String, Object> baseLocals = new LinkedHashMap<>();
                for (Map.Entry<String, Supplier<Object>> entry : sm.exposedBindings().entrySet()) {
                    baseLocals.put(entry.getKey(), entry.getValue());
                }
                return new EvaluationScope(
                        model, UIModelIntrospector.introspect(model), uiStateLookup, i18n, i18nSource, baseLocals, Map.of(), null);
            }
            return new EvaluationScope(
                    model, UIModelIntrospector.introspect(model), uiStateLookup, i18n, i18nSource, Map.of(), Map.of(), null);
        }

        public static EvaluationScope forSupplierMap(Map<String, Supplier<Object>> scope) {
            Map<String, Object> locals = new LinkedHashMap<>();
            if (scope != null) {
                scope.forEach(locals::put);
            }
            return new EvaluationScope(null, null, null, null, null, locals, Map.of(), null);
        }

        public EvaluationScope child(Map<String, Object> childLocals) {
            return new EvaluationScope(
                    null, null, effectiveLookup(), null, null, childLocals == null ? Map.of() : childLocals, Map.of(), this);
        }

        public EvaluationScope child(Map<String, Object> childLocals, Map<String, WritableBinding> childWritables) {
            return new EvaluationScope(
                    null,
                    null,
                    effectiveLookup(),
                    null,
                    null,
                    childLocals == null ? Map.of() : childLocals,
                    childWritables == null ? Map.of() : childWritables,
                    this
            );
        }

        public EvaluationScope childWithModel(
                Object childModel,
                Map<String, Object> childLocals,
                Map<String, WritableBinding> childWritables) {
            ModelMetadata childMeta = childModel != null ? UIModelIntrospector.introspect(childModel) : null;
            return new EvaluationScope(
                    childModel,
                    childMeta,
                    effectiveLookup(),
                    effectiveI18n(),
                    effectiveI18nSource(),
                    childLocals == null ? Map.of() : childLocals,
                    childWritables == null ? Map.of() : childWritables,
                    this
            );
        }

        private UIStateSourceLookup effectiveLookup() {
            if (uiStateLookup != null) return uiStateLookup;
            return parent != null ? parent.effectiveLookup() : null;
        }

        private KairoI18n effectiveI18n() {
            if (i18n != null) return i18n;
            return parent != null ? parent.effectiveI18n() : null;
        }

        private ReactiveSource effectiveI18nSource() {
            if (i18nSource != null) return i18nSource;
            return parent != null ? parent.effectiveI18nSource() : null;
        }

        public Object model() {
            return model != null ? model : (parent != null ? parent.model() : null);
        }

        public ModelMetadata metadata() {
            return metadata != null ? metadata : (parent != null ? parent.metadata() : null);
        }

        public boolean isNested() {
            return parent != null;
        }

        public EvaluationScope parent() {
            return parent;
        }

        public Object lookupRootRaw(String name) {
            return lookupRootRaw(name, null);
        }

        public Object lookupRootRaw(String name, ReadObserver observer) {
            if (locals.containsKey(name)) {
                Object val = locals.get(name);
                if (val instanceof Supplier<?> supplier) {
                    return supplier.get();
                }
                return val;
            }
            if (model != null) {
                if ("state".equals(name) || "controller".equals(name)) {
                    if (model instanceof KairoView<?> kv) {
                        return new KairoViewStateHandle(kv, metadata, effectiveLookup());
                    }
                    return model;
                }
                if (metadata != null) {
                    PropertyMetadata prop = metadata.findProperty(name);
                    if (prop != null) {
                        notifyPropertyRead(model, prop, effectiveLookup(), observer);
                        return prop.readRaw(model);
                    }
                    if (model instanceof KairoView<?> kv) {
                        Object stateObj = kv.state();
                        if (stateObj != null) {
                            ModelMetadata stateMeta = UIModelIntrospector.introspect(stateObj);
                            PropertyMetadata stateProp = stateMeta.findProperty(name);
                            if (stateProp != null) {
                                notifyStatePropertyRead(kv, stateObj, stateProp, effectiveLookup(), observer);
                                return stateProp.readRaw(stateObj);
                            }
                        }
                    }
                }
            }
            return parent != null ? parent.lookupRootRaw(name, observer) : null;
        }

        public WritableBinding lookupWritableBinding(String name) {
            if (writableLocals.containsKey(name)) {
                return writableLocals.get(name);
            }
            if (locals.containsKey(name) && locals.get(name) instanceof State<?> s) {
                return WritableBinding.fromState(s);
            }
            if (model != null && metadata != null) {
                PropertyMetadata prop = metadata.findProperty(name);
                WritableBinding binding = toWritableBinding(model, prop);
                if (binding != null) {
                    return binding;
                }
                if (model instanceof KairoView<?> kv && kv.state() != null) {
                    Object stateObj = kv.state();
                    PropertyMetadata stateProp = UIModelIntrospector.introspect(stateObj).findProperty(name);
                    WritableBinding stateBinding = toWritableBinding(stateObj, stateProp);
                    if (stateBinding != null) {
                        return stateBinding;
                    }
                }
            }
            return parent != null ? parent.lookupWritableBinding(name) : null;
        }

        public State<?> lookupWritableState(String name) {
            if (locals.containsKey(name) && locals.get(name) instanceof State<?> s) {
                return s;
            }
            if (model != null && metadata != null) {
                PropertyMetadata prop = metadata.findProperty(name);
                if (prop != null) {
                    State<?> s = prop.readWritableState(model);
                    if (s != null) return s;
                }
                if (model instanceof KairoView<?> kv && kv.state() != null) {
                    PropertyMetadata stateProp = UIModelIntrospector.introspect(kv.state()).findProperty(name);
                    if (stateProp != null) {
                        State<?> s = stateProp.readWritableState(kv.state());
                        if (s != null) return s;
                    }
                }
            }
            return parent != null ? parent.lookupWritableState(name) : null;
        }
    }

    private record KairoViewStateHandle(
            KairoView<?> view,
            ModelMetadata viewMetadata,
            UIStateSourceLookup uiStateLookup) implements ExposedObject {

        @Override
        public Object readProperty(String propertyName) {
            return readProperty(propertyName, null);
        }

        @Override
        public Object readProperty(String propertyName, ReadObserver observer) {
            Object stateObj = view.state();
            if (stateObj != null) {
                ModelMetadata stateMeta = UIModelIntrospector.introspect(stateObj);
                PropertyMetadata stateProp = stateMeta.findProperty(propertyName);
                if (stateProp != null) {
                    notifyStatePropertyRead(view, stateObj, stateProp, uiStateLookup, observer);
                    return stateProp.readRaw(stateObj);
                }
                Object resolved = ExpressionEvaluator.readRawProperty(stateObj, propertyName, observer);
                if (resolved != PROPERTY_MISSING) {
                    if (observer != null) {
                        observer.onReactiveRead(view.stateSource());
                    }
                    return resolved;
                }
            }
            if (viewMetadata != null) {
                PropertyMetadata prop = viewMetadata.findProperty(propertyName);
                if (prop != null) {
                    notifyPropertyRead(view, prop, uiStateLookup, observer);
                    return prop.readRaw(view);
                }
            }
            return null;
        }
    }

    private static void notifyPropertyRead(
            Object owner,
            PropertyMetadata prop,
            UIStateSourceLookup uiStateLookup,
            ReadObserver observer) {
        if (observer == null || prop == null) {
            return;
        }
        if (prop.uiState() && uiStateLookup != null) {
            ReactiveSource token = uiStateLookup.tokenFor(owner, prop.name());
            if (token != null) {
                observer.onReactiveRead(token);
            }
        } else if (prop.computedMethod()) {
            observer.onUncacheableRead();
        }
    }

    private static void notifyStatePropertyRead(
            KairoView<?> view,
            Object stateObj,
            PropertyMetadata stateProp,
            UIStateSourceLookup uiStateLookup,
            ReadObserver observer) {
        if (observer == null || stateProp == null) {
            return;
        }
        if (stateProp.uiState() && uiStateLookup != null) {
            ReactiveSource token = uiStateLookup.tokenFor(stateObj, stateProp.name());
            if (token != null) {
                observer.onReactiveRead(token);
            }
        } else if (stateProp.computedMethod()) {
            observer.onUncacheableRead();
        } else if (!stateProp.reactive()) {
            // Immutable record state or POJO property updated via KairoView.setState(UnaryOperator)
            observer.onReactiveRead(view.stateSource());
        }
    }

    private static WritableBinding toWritableBinding(Object owner, PropertyMetadata prop) {
        if (owner == null || prop == null || prop.stateless()) {
            return null;
        }
        State<?> state = prop.readWritableState(owner);
        if (state != null) {
            return WritableBinding.fromState(state);
        }
        if (prop.writableField()) {
            return WritableBinding.fromField(owner, prop);
        }
        return null;
    }

    static final Object PROPERTY_MISSING = new Object();
    private static final ConcurrentHashMap<String, ExprNode> AST_CACHE = new ConcurrentHashMap<>();
    private final AtomicLong evaluationCount = new AtomicLong();

    public static ExprNode parseCached(String expression) {
        return AST_CACHE.computeIfAbsent(expression.trim(), KairoExpressionParser::parse);
    }

    public long evaluationCount() {
        return evaluationCount.get();
    }

    public void resetEvaluationCount() {
        evaluationCount.set(0L);
    }

    public Object evaluate(String expression, Map<String, Supplier<Object>> scope) {
        if (expression == null || expression.isBlank()) return "";
        Object result = evaluateWithObserver(expression, EvaluationScope.forSupplierMap(scope), null);
        return result == null ? "" : result;
    }

    public Object evaluate(String expression, EvaluationScope scope) {
        return evaluateWithObserver(expression, scope, null);
    }

    public Object evaluate(String expression, EvaluationScope scope, Consumer<ReactiveSource> readObserver) {
        ReadObserver adapted = readObserver == null ? null : readObserver::accept;
        return evaluateWithObserver(expression, scope, adapted);
    }

    public Object evaluateWithObserver(String expression, EvaluationScope scope, ReadObserver observer) {
        if (expression == null || expression.isBlank()) return "";
        evaluationCount.incrementAndGet();
        ExprNode ast = parseCached(expression);
        return evalNode(ast, scope, observer);
    }

    Object evaluateAst(ExprNode ast, EvaluationScope scope) {
        return evalNode(ast, scope, null);
    }

    public WritableBinding resolveWritableBinding(String expression, EvaluationScope scope) {
        if (expression == null || expression.isBlank() || scope == null) {
            return null;
        }
        ExprNode ast = parseCached(expression);
        if (ast instanceof ExprNode.IdentifierExpr id) {
            WritableBinding direct = scope.lookupWritableBinding(id.name());
            if (direct != null) return direct;
            Object raw = scope.lookupRootRaw(id.name(), null);
            return raw instanceof State<?> s ? WritableBinding.fromState(s) : null;
        }
        if (ast instanceof ExprNode.PropertyAccessExpr prop) {
            if (prop.target() instanceof ExprNode.IdentifierExpr rootId
                    && ("state".equals(rootId.name()) || "controller".equals(rootId.name()))) {
                Object model = scope.model();
                if (model instanceof KairoView<?> kv) {
                    Object stateObj = kv.state();
                    if (stateObj != null) {
                        PropertyMetadata stateProp = UIModelIntrospector.introspect(stateObj).findProperty(prop.property());
                        WritableBinding stateBinding = toWritableBinding(stateObj, stateProp);
                        if (stateBinding != null) {
                            return stateBinding;
                        }
                    }
                }
                if (model != null) {
                    PropertyMetadata viewProp = UIModelIntrospector.introspect(model).findProperty(prop.property());
                    WritableBinding viewBinding = toWritableBinding(model, viewProp);
                    if (viewBinding != null) {
                        return viewBinding;
                    }
                }
                return null;
            }
            Object rawTarget = evalRawTarget(prop.target(), scope, null);
            if (rawTarget == null) {
                return null;
            }
            PropertyMetadata targetProp = UIModelIntrospector.introspect(rawTarget).findProperty(prop.property());
            WritableBinding targetBinding = toWritableBinding(rawTarget, targetProp);
            if (targetBinding != null) {
                return targetBinding;
            }
            Object rawMember = readRawProperty(rawTarget, prop.property(), null);
            if (rawMember != PROPERTY_MISSING && rawMember instanceof State<?> s) {
                return WritableBinding.fromState(s);
            }
        }
        return null;
    }

    public State<?> resolveWritableState(String expression, EvaluationScope scope) {
        if (expression == null || expression.isBlank() || scope == null) {
            return null;
        }
        ExprNode ast = parseCached(expression);
        if (ast instanceof ExprNode.IdentifierExpr id) {
            State<?> direct = scope.lookupWritableState(id.name());
            if (direct != null) return direct;
            Object raw = scope.lookupRootRaw(id.name());
            return raw instanceof State<?> s ? s : null;
        }
        if (ast instanceof ExprNode.PropertyAccessExpr prop) {
            Object rawTarget = evalRawTarget(prop.target(), scope, null);
            Object rawMember = readRawProperty(rawTarget, prop.property(), null);
            if (rawMember != PROPERTY_MISSING && rawMember instanceof State<?> s) {
                return s;
            }
        }
        return null;
    }

    private Object evalRawTarget(ExprNode node, EvaluationScope scope, ReadObserver observer) {
        if (node instanceof ExprNode.IdentifierExpr id) {
            Object raw = scope.lookupRootRaw(id.name(), observer);
            if (observer != null && raw instanceof ReactiveSource rs) {
                observer.onReactiveRead(rs);
            }
            if (raw instanceof State<?> || raw instanceof Derived<?>) {
                return unwrap(raw, observer);
            }
            return raw;
        }
        return evalNode(node, scope, observer);
    }

    private Object evalNode(ExprNode node, EvaluationScope scope, ReadObserver observer) {
        if (node instanceof ExprNode.LiteralExpr lit) {
            return lit.value();
        }
        if (node instanceof ExprNode.IdentifierExpr id) {
            return unwrap(scope.lookupRootRaw(id.name(), observer), observer);
        }
        if (node instanceof ExprNode.PropertyAccessExpr prop) {
            Object target = evalRawTarget(prop.target(), scope, observer);
            if (target == null) {
                return null;
            }
            Object rawMember = readRawProperty(target, prop.property(), observer);
            if (rawMember == PROPERTY_MISSING) {
                return null;
            }
            return unwrap(rawMember, observer);
        }
        if (node instanceof ExprNode.UnaryExpr unary) {
            Object val = evalNode(unary.operand(), scope, observer);
            if ("!".equals(unary.operator())) {
                return !asBoolean(val);
            }
            if ("-".equals(unary.operator())) {
                if (val instanceof Long l) return -l;
                if (val instanceof Integer i) return -i;
                if (val instanceof Number n) return -n.doubleValue();
                return 0;
            }
            return val;
        }
        if (node instanceof ExprNode.BinaryExpr bin) {
            return evalBinary(bin, scope, observer);
        }
        if (node instanceof ExprNode.TernaryExpr ternary) {
            Object cond = evalNode(ternary.condition(), scope, observer);
            return asBoolean(cond)
                    ? evalNode(ternary.whenTrue(), scope, observer)
                    : evalNode(ternary.whenFalse(), scope, observer);
        }
        if (node instanceof ExprNode.CallExpr call) {
            return evalCall(call, scope, observer);
        }
        return null;
    }

    private Object evalBinary(ExprNode.BinaryExpr bin, EvaluationScope scope, ReadObserver observer) {
        String op = bin.operator();
        if ("&&".equals(op)) {
            return asBoolean(evalNode(bin.left(), scope, observer))
                    && asBoolean(evalNode(bin.right(), scope, observer));
        }
        if ("||".equals(op)) {
            return asBoolean(evalNode(bin.left(), scope, observer))
                    || asBoolean(evalNode(bin.right(), scope, observer));
        }
        Object left = evalNode(bin.left(), scope, observer);
        Object right = evalNode(bin.right(), scope, observer);
        return switch (op) {
            case "==" -> valuesEqual(left, right);
            case "!=" -> !valuesEqual(left, right);
            case "+" -> addValues(left, right);
            case "-" -> subtractValues(left, right);
            case "*" -> multiplyValues(left, right);
            case "/" -> divideValues(left, right);
            case "<" -> compareValues(left, right) < 0;
            case "<=" -> compareValues(left, right) <= 0;
            case ">" -> compareValues(left, right) > 0;
            case ">=" -> compareValues(left, right) >= 0;
            default -> null;
        };
    }

    private Object evalCall(ExprNode.CallExpr call, EvaluationScope scope, ReadObserver observer) {
        if (call.target() == null) {
            if ("t".equals(call.functionName())) {
                KairoI18n i18n = scope != null ? scope.effectiveI18n() : null;
                ReactiveSource i18nSrc = scope != null ? scope.effectiveI18nSource() : null;
                if (observer != null) {
                    if (i18nSrc != null) {
                        observer.onReactiveRead(i18nSrc);
                    } else {
                        observer.onUncacheableRead();
                    }
                }
                if (call.arguments().isEmpty()) {
                    return "";
                }
                Object rawKey = evalNode(call.arguments().get(0), scope, observer);
                String key = rawKey == null ? "" : String.valueOf(rawKey);
                if (i18n == null) {
                    return key;
                }
                if (call.arguments().size() == 1) {
                    return i18n.t(key);
                }
                Object[] fmtArgs = new Object[call.arguments().size() - 1];
                for (int i = 1; i < call.arguments().size(); i++) {
                    fmtArgs[i - 1] = evalNode(call.arguments().get(i), scope, observer);
                }
                return i18n.t(key, fmtArgs);
            }
            Object val = scope != null ? scope.lookupRootRaw(call.functionName(), observer) : null;
            if (val != null) {
                return unwrap(val, observer);
            }
            return null;
        }
        Object target = evalNode(call.target(), scope, observer);
        if (target == null) {
            return null;
        }
        Object[] args = new Object[call.arguments().size()];
        for (int i = 0; i < call.arguments().size(); i++) {
            args[i] = evalNode(call.arguments().get(i), scope, observer);
        }
        String fn = call.functionName();
        if (target instanceof String s) {
            return switch (fn) {
                case "isEmpty" -> s.isEmpty();
                case "isBlank" -> s.isBlank();
                case "length" -> s.length();
                case "trim" -> s.trim();
                case "toLowerCase" -> s.toLowerCase();
                case "toUpperCase" -> s.toUpperCase();
                case "contains" -> args.length == 1 && args[0] != null && s.contains(String.valueOf(args[0]));
                case "startsWith" -> args.length == 1 && args[0] != null && s.startsWith(String.valueOf(args[0]));
                case "endsWith" -> args.length == 1 && args[0] != null && s.endsWith(String.valueOf(args[0]));
                default -> throw new SecurityException("Unsafe or unknown String helper '" + fn + "'");
            };
        }
        if (target instanceof ObservableList<?> ol) {
            if (observer != null) observer.onReactiveRead(ol);
            return switch (fn) {
                case "size" -> ol.size();
                case "isEmpty" -> ol.isEmpty();
                default -> throw new SecurityException("Unsafe or unknown ObservableList helper '" + fn + "'");
            };
        }
        if (target instanceof Collection<?> col) {
            return switch (fn) {
                case "size" -> col.size();
                case "isEmpty" -> col.isEmpty();
                case "contains" -> args.length == 1 && col.contains(args[0]);
                default -> throw new SecurityException("Unsafe or unknown Collection helper '" + fn + "'");
            };
        }
        if (target instanceof Map<?, ?> map) {
            return switch (fn) {
                case "size" -> map.size();
                case "isEmpty" -> map.isEmpty();
                case "containsKey" -> args.length == 1 && map.containsKey(args[0]);
                default -> throw new SecurityException("Unsafe or unknown Map helper '" + fn + "'");
            };
        }
        throw new SecurityException("Method call '" + fn + "' is not permitted on " + target.getClass().getSimpleName());
    }

    public static Object readRawProperty(Object target, String propertyName) {
        return readRawProperty(target, propertyName, null);
    }

    public static Object readRawProperty(Object target, String propertyName, ReadObserver observer) {
        if (target == null || propertyName == null) {
            return PROPERTY_MISSING;
        }
        if (target instanceof ExposedObject exposed) {
            return exposed.readProperty(propertyName, observer);
        }
        if (target instanceof Map<?, ?> map) {
            return map.containsKey(propertyName) ? map.get(propertyName) : PROPERTY_MISSING;
        }
        if (target instanceof ObservableList<?> ol) {
            if ("size".equals(propertyName)) return ol.size();
            if ("isEmpty".equals(propertyName)) return ol.isEmpty();
            return PROPERTY_MISSING;
        }
        if (target instanceof Collection<?> col) {
            if ("size".equals(propertyName)) return col.size();
            if ("isEmpty".equals(propertyName)) return col.isEmpty();
            return PROPERTY_MISSING;
        }
        if (target instanceof String s) {
            if ("length".equals(propertyName)) return s.length();
            if ("isEmpty".equals(propertyName)) return s.isEmpty();
            if ("isBlank".equals(propertyName)) return s.isBlank();
            return PROPERTY_MISSING;
        }
        if (target.getClass().isArray() && "length".equals(propertyName)) {
            return Array.getLength(target);
        }
        ModelMetadata meta = UIModelIntrospector.introspect(target);
        PropertyMetadata prop = meta.findProperty(propertyName);
        if (prop != null) {
            return prop.readRaw(target);
        }
        return PROPERTY_MISSING;
    }

    private static Object unwrap(Object value, ReadObserver observer) {
        Object cur = value;
        while (cur instanceof State<?> || cur instanceof Derived<?> || cur instanceof Supplier<?>) {
            if (cur instanceof State<?> s) {
                if (observer != null) observer.onReactiveRead(s);
                cur = s.get();
            } else if (cur instanceof Derived<?> d) {
                if (observer != null) observer.onReactiveRead(d);
                cur = d.get();
            } else if (cur instanceof Supplier<?> sup) {
                cur = sup.get();
            }
        }
        return cur;
    }

    private static boolean valuesEqual(Object left, Object right) {
        if (left == right) return true;
        if (left == null || right == null) return false;
        if (left instanceof Number a && right instanceof Number b) {
            return Double.compare(a.doubleValue(), b.doubleValue()) == 0;
        }
        return Objects.equals(left, right);
    }

    private static Object addValues(Object left, Object right) {
        if (left instanceof String || right instanceof String) {
            return (left == null ? "" : left.toString()) + (right == null ? "" : right.toString());
        }
        if (left instanceof Number a && right instanceof Number b) {
            if (a instanceof Double || a instanceof Float || b instanceof Double || b instanceof Float) {
                return a.doubleValue() + b.doubleValue();
            }
            return a.longValue() + b.longValue();
        }
        return String.valueOf(left) + String.valueOf(right);
    }

    private static Object subtractValues(Object left, Object right) {
        if (left instanceof Number a && right instanceof Number b) {
            if (a instanceof Double || a instanceof Float || b instanceof Double || b instanceof Float) {
                return a.doubleValue() - b.doubleValue();
            }
            return a.longValue() - b.longValue();
        }
        return 0L;
    }

    private static Object multiplyValues(Object left, Object right) {
        if (left instanceof Number a && right instanceof Number b) {
            if (a instanceof Double || a instanceof Float || b instanceof Double || b instanceof Float) {
                return a.doubleValue() * b.doubleValue();
            }
            return a.longValue() * b.longValue();
        }
        return 0L;
    }

    private static Object divideValues(Object left, Object right) {
        if (left instanceof Number a && right instanceof Number b) {
            double divisor = b.doubleValue();
            if (divisor == 0.0) return 0.0;
            return a.doubleValue() / divisor;
        }
        return 0.0;
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    private static int compareValues(Object left, Object right) {
        if (left instanceof Number a && right instanceof Number b) {
            return Double.compare(a.doubleValue(), b.doubleValue());
        }
        if (left instanceof Comparable c && right != null && left.getClass().isInstance(right)) {
            return c.compareTo(right);
        }
        if (left == null && right == null) return 0;
        if (left == null) return -1;
        if (right == null) return 1;
        return String.valueOf(left).compareTo(String.valueOf(right));
    }

    public static boolean asBoolean(Object value) {
        if (value instanceof Boolean b) return b;
        if (value instanceof Number n) return n.doubleValue() != 0.0;
        if (value instanceof String s) return Boolean.parseBoolean(s);
        return value != null;
    }
}
