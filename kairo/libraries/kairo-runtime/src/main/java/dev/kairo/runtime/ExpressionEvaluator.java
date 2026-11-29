package dev.kairo.runtime;

import dev.kairo.ir.expr.ExprNode;
import dev.kairo.ir.expr.KairoExpressionParser;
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
 * Full AST expression evaluator supporting nested scopes (model, KairoView state, loop item/index,
 * component props), dotted navigation, safe string/collection helpers, arithmetic, comparisons,
 * boolean logic, ternaries, and dependency source tracking.
 */
public final class ExpressionEvaluator {
    @FunctionalInterface
    public interface ExposedObject {
        Object readProperty(String propertyName);
    }

    public static final class EvaluationScope {
        private final Object model;
        private final ModelMetadata metadata;
        private final Map<String, Object> locals;
        private final Map<String, State<?>> writableLocals;
        private final EvaluationScope parent;

        private EvaluationScope(
                Object model,
                ModelMetadata metadata,
                Map<String, Object> locals,
                Map<String, State<?>> writableLocals,
                EvaluationScope parent) {
            this.model = model;
            this.metadata = metadata;
            this.locals = locals;
            this.writableLocals = writableLocals;
            this.parent = parent;
        }

        public static EvaluationScope forModel(Object model) {
            if (model == null) {
                return new EvaluationScope(null, null, Map.of(), Map.of(), null);
            }
            if (model instanceof KairoRuntime.ScreenModel sm) {
                Map<String, Object> baseLocals = new LinkedHashMap<>();
                for (Map.Entry<String, Supplier<Object>> entry : sm.exposedBindings().entrySet()) {
                    baseLocals.put(entry.getKey(), entry.getValue());
                }
                return new EvaluationScope(model, UIModelIntrospector.introspect(model), baseLocals, Map.of(), null);
            }
            return new EvaluationScope(model, UIModelIntrospector.introspect(model), Map.of(), Map.of(), null);
        }

        public static EvaluationScope forSupplierMap(Map<String, Supplier<Object>> scope) {
            Map<String, Object> locals = new LinkedHashMap<>();
            if (scope != null) {
                scope.forEach(locals::put);
            }
            return new EvaluationScope(null, null, locals, Map.of(), null);
        }

        public EvaluationScope child(Map<String, Object> childLocals) {
            return new EvaluationScope(null, null, childLocals == null ? Map.of() : childLocals, Map.of(), this);
        }

        public EvaluationScope child(Map<String, Object> childLocals, Map<String, State<?>> childWritables) {
            return new EvaluationScope(
                    null,
                    null,
                    childLocals == null ? Map.of() : childLocals,
                    childWritables == null ? Map.of() : childWritables,
                    this
            );
        }

        public Object model() {
            return model != null ? model : (parent != null ? parent.model() : null);
        }

        public boolean isNested() {
            return parent != null;
        }

        public Object lookupRootRaw(String name) {
            if (locals.containsKey(name)) {
                Object val = locals.get(name);
                if (val instanceof Supplier<?> supplier) {
                    return supplier.get();
                }
                return val;
            }
            if (model != null) {
                if ("state".equals(name)) {
                    if (model instanceof KairoView<?> kv) {
                        return new KairoViewStateHandle(kv, metadata);
                    }
                    return model;
                }
                if (metadata != null) {
                    PropertyMetadata prop = metadata.findProperty(name);
                    if (prop != null) {
                        return prop.readRaw(model);
                    }
                    if (model instanceof KairoView<?> kv && kv.state() != null) {
                        ModelMetadata stateMeta = UIModelIntrospector.introspect(kv.state());
                        PropertyMetadata stateProp = stateMeta.findProperty(name);
                        if (stateProp != null) {
                            return stateProp.readRaw(kv.state());
                        }
                    }
                }
            }
            return parent != null ? parent.lookupRootRaw(name) : null;
        }

        public State<?> lookupWritableState(String name) {
            if (writableLocals.containsKey(name)) {
                return writableLocals.get(name);
            }
            if (locals.containsKey(name) && locals.get(name) instanceof State<?> s) {
                return s;
            }
            if (model != null && metadata != null) {
                PropertyMetadata prop = metadata.findProperty(name);
                if (prop != null && prop.writableState()) {
                    return prop.readWritableState(model);
                }
            }
            return parent != null ? parent.lookupWritableState(name) : null;
        }
    }

    private record KairoViewStateHandle(KairoView<?> view, ModelMetadata viewMetadata) implements ExposedObject {
        @Override
        public Object readProperty(String propertyName) {
            Object stateObj = view.state();
            if (stateObj != null) {
                Object resolved = ExpressionEvaluator.readRawProperty(stateObj, propertyName);
                if (resolved != PROPERTY_MISSING) {
                    return resolved;
                }
            }
            if (viewMetadata != null) {
                PropertyMetadata prop = viewMetadata.findProperty(propertyName);
                if (prop != null) {
                    return prop.readRaw(view);
                }
            }
            return null;
        }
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
        Object result = evaluate(expression, EvaluationScope.forSupplierMap(scope), null);
        return result == null ? "" : result;
    }

    public Object evaluate(String expression, EvaluationScope scope) {
        return evaluate(expression, scope, null);
    }

    public Object evaluate(String expression, EvaluationScope scope, Consumer<ReactiveSource> readObserver) {
        if (expression == null || expression.isBlank()) return "";
        evaluationCount.incrementAndGet();
        ExprNode ast = parseCached(expression);
        return evalNode(ast, scope, readObserver);
    }

    Object evaluateAst(ExprNode ast, EvaluationScope scope) {
        return evalNode(ast, scope, null);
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
            Object rawMember = readRawProperty(rawTarget, prop.property());
            if (rawMember != PROPERTY_MISSING && rawMember instanceof State<?> s) {
                return s;
            }
        }
        return null;
    }

    private Object evalRawTarget(ExprNode node, EvaluationScope scope, Consumer<ReactiveSource> readObserver) {
        if (node instanceof ExprNode.IdentifierExpr id) {
            Object raw = scope.lookupRootRaw(id.name());
            if (readObserver != null && raw instanceof ReactiveSource rs) {
                readObserver.accept(rs);
            }
            if (raw instanceof State<?> || raw instanceof Derived<?>) {
                return unwrap(raw, readObserver);
            }
            return raw;
        }
        return evalNode(node, scope, readObserver);
    }

    private Object evalNode(ExprNode node, EvaluationScope scope, Consumer<ReactiveSource> readObserver) {
        if (node instanceof ExprNode.LiteralExpr lit) {
            return lit.value();
        }
        if (node instanceof ExprNode.IdentifierExpr id) {
            return unwrap(scope.lookupRootRaw(id.name()), readObserver);
        }
        if (node instanceof ExprNode.PropertyAccessExpr prop) {
            Object target = evalRawTarget(prop.target(), scope, readObserver);
            if (target == null) {
                return null;
            }
            Object rawMember = readRawProperty(target, prop.property());
            if (rawMember == PROPERTY_MISSING) {
                return null;
            }
            return unwrap(rawMember, readObserver);
        }
        if (node instanceof ExprNode.UnaryExpr unary) {
            Object val = evalNode(unary.operand(), scope, readObserver);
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
            return evalBinary(bin, scope, readObserver);
        }
        if (node instanceof ExprNode.TernaryExpr ternary) {
            Object cond = evalNode(ternary.condition(), scope, readObserver);
            return asBoolean(cond)
                    ? evalNode(ternary.whenTrue(), scope, readObserver)
                    : evalNode(ternary.whenFalse(), scope, readObserver);
        }
        if (node instanceof ExprNode.CallExpr call) {
            return evalCall(call, scope, readObserver);
        }
        return null;
    }

    private Object evalBinary(ExprNode.BinaryExpr bin, EvaluationScope scope, Consumer<ReactiveSource> readObserver) {
        String op = bin.operator();
        if ("&&".equals(op)) {
            return asBoolean(evalNode(bin.left(), scope, readObserver))
                    && asBoolean(evalNode(bin.right(), scope, readObserver));
        }
        if ("||".equals(op)) {
            return asBoolean(evalNode(bin.left(), scope, readObserver))
                    || asBoolean(evalNode(bin.right(), scope, readObserver));
        }
        Object left = evalNode(bin.left(), scope, readObserver);
        Object right = evalNode(bin.right(), scope, readObserver);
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

    private Object evalCall(ExprNode.CallExpr call, EvaluationScope scope, Consumer<ReactiveSource> readObserver) {
        if (call.target() == null) {
            // Bare zero-arg helper method on view/model if exposed as property or no-arg helper
            Object val = scope.lookupRootRaw(call.functionName());
            if (val != null) {
                return unwrap(val, readObserver);
            }
            return null;
        }
        Object target = evalNode(call.target(), scope, readObserver);
        if (target == null) {
            return null;
        }
        Object[] args = new Object[call.arguments().size()];
        for (int i = 0; i < call.arguments().size(); i++) {
            args[i] = evalNode(call.arguments().get(i), scope, readObserver);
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
            if (readObserver != null) readObserver.accept(ol);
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
        if (target == null || propertyName == null) {
            return PROPERTY_MISSING;
        }
        if (target instanceof ExposedObject exposed) {
            return exposed.readProperty(propertyName);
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

    private static Object unwrap(Object value, Consumer<ReactiveSource> readObserver) {
        Object cur = value;
        while (cur instanceof State<?> || cur instanceof Derived<?> || cur instanceof Supplier<?>) {
            if (cur instanceof State<?> s) {
                if (readObserver != null) readObserver.accept(s);
                cur = s.get();
            } else if (cur instanceof Derived<?> d) {
                if (readObserver != null) readObserver.accept(d);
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
