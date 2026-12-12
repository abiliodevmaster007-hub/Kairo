package dev.kairo.runtime;

import dev.kairo.components.api.ComponentDescriptor;
import dev.kairo.components.api.ComponentRegistry;
import dev.kairo.core.Diagnostic;
import dev.kairo.core.SourceLocation;
import dev.kairo.ir.BindingSpec;
import dev.kairo.ir.ComponentDefinition;
import dev.kairo.ir.IRDocument;
import dev.kairo.ir.NodeIR;
import dev.kairo.ir.expr.ExprNode;
import dev.kairo.ir.expr.ExpressionDependencyCollector;
import dev.kairo.ir.expr.KairoExpressionParser;
import dev.kairo.runtime.introspection.ActionMetadata;
import dev.kairo.runtime.introspection.ModelMetadata;
import dev.kairo.runtime.introspection.PropertyMetadata;
import dev.kairo.runtime.introspection.TypeResolver;
import dev.kairo.runtime.introspection.UIModelIntrospector;
import dev.kairo.state.ObservableList;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Phase 9 static validator verifying XML bindings, loop variables, custom component scopes,
 * expression return types, and Java action method signatures before rendering.
 */
public final class DeclarativeModelValidator {
    private static final class TypeScope {
        final ModelMetadata modelMetadata;
        final Map<String, Class<?>> localTypes;
        final Map<String, Class<?>> localElementTypes;
        final TypeScope parent;

        TypeScope(
                ModelMetadata modelMetadata,
                Map<String, Class<?>> localTypes,
                Map<String, Class<?>> localElementTypes,
                TypeScope parent) {
            this.modelMetadata = modelMetadata;
            this.localTypes = localTypes;
            this.localElementTypes = localElementTypes;
            this.parent = parent;
        }

        TypeScope child(Map<String, Class<?>> locals, Map<String, Class<?>> elements) {
            return new TypeScope(null, locals, elements, this);
        }

        TypeScope childWithModel(ModelMetadata childMeta, Map<String, Class<?>> locals, Map<String, Class<?>> elements) {
            return new TypeScope(childMeta, locals, elements, this);
        }

        ActionMetadata findAction(String actionName) {
            if (modelMetadata != null) {
                ActionMetadata found = modelMetadata.findAction(actionName);
                if (found != null) {
                    return found;
                }
            }
            return parent != null ? parent.findAction(actionName) : null;
        }

        Class<?> resolveRoot(String name) {
            if (localTypes.containsKey(name)) {
                return localTypes.get(name);
            }
            if (modelMetadata != null) {
                if ("state".equals(name) || "controller".equals(name)) {
                    return modelMetadata.effectiveStateClass();
                }
                PropertyMetadata prop = modelMetadata.findProperty(name);
                if (prop != null) {
                    return prop.valueType();
                }
                PropertyMetadata stateProp = modelMetadata.findStateProperty(name);
                if (stateProp != null) {
                    return stateProp.valueType();
                }
            }
            return parent != null ? parent.resolveRoot(name) : null;
        }

        Class<?> resolveElementType(String expr) {
            try {
                ExprNode ast = ExpressionEvaluator.parseCached(expr);
                if (ast instanceof ExprNode.IdentifierExpr id) {
                    if (localElementTypes.containsKey(id.name())) {
                        return localElementTypes.get(id.name());
                    }
                    if (modelMetadata != null) {
                        PropertyMetadata prop = modelMetadata.findProperty(id.name());
                        if (prop != null) return prop.elementType();
                        PropertyMetadata stateProp = modelMetadata.findStateProperty(id.name());
                        if (stateProp != null) return stateProp.elementType();
                    }
                    if (parent != null) {
                        return parent.resolveElementType(expr);
                    }
                } else if (ast instanceof ExprNode.PropertyAccessExpr propAccess) {
                    Class<?> targetType = inferType(propAccess.target(), this, null, null, null, null);
                    if (targetType != null) {
                        PropertyMetadata metaProp = findPropertyOnType(targetType, propAccess.property(), this);
                        if (metaProp != null) return metaProp.elementType();
                    }
                }
            } catch (RuntimeException ignored) {
                // Syntax errors handled earlier by IRValidator
            }
            return Object.class;
        }
    }

    public Diagnostic.Bag validate(IRDocument document, ComponentRegistry registry, Object model) {
        Diagnostic.Bag bag = new Diagnostic.Bag();
        if (document == null) {
            return bag;
        }
        document.diagnostics().all().forEach(bag::add);
        if (model == null) {
            return bag;
        }
        ModelMetadata rootMeta = UIModelIntrospector.introspect(model);
        SourceLocation rootLoc = document.root() != null
                ? document.root().sourceLocation()
                : new SourceLocation(document.sourceFile(), 1, 1);
        for (String err : rootMeta.validationErrors()) {
            bag.error("MODEL_CONFLICTING_ANNOTATIONS", err, rootLoc);
        }
        TypeScope rootScope = new TypeScope(rootMeta, Map.of(), Map.of(), null);
        if (document.root() != null) {
            validateNode(document.root(), document, registry, rootMeta, rootScope, null, bag);
        }
        return bag;
    }

    private void validateNode(
            NodeIR node,
            IRDocument document,
            ComponentRegistry registry,
            ModelMetadata rootMeta,
            TypeScope scope,
            Map<String, String> componentEventRedirects,
            Diagnostic.Bag bag) {
        String tag = node.componentType();
        if ("slot".equalsIgnoreCase(tag) || "template".equalsIgnoreCase(tag)) {
            for (NodeIR child : node.children()) {
                validateNode(child, document, registry, rootMeta, scope, componentEventRedirects, bag);
            }
            return;
        }

        ComponentDefinition compDef = document.componentDefinitions().get(tag);
        if (compDef != null) {
            Map<String, Class<?>> compLocals = new LinkedHashMap<>();
            Map<String, Class<?>> compElemLocals = new LinkedHashMap<>();
            for (String declaredProp : compDef.declaredProps()) {
                if (declaredProp != null && !declaredProp.isBlank() && scope.resolveRoot(declaredProp) == null) {
                    compLocals.put(declaredProp, Object.class);
                }
            }
            for (Map.Entry<String, String> literalProp : node.properties().entrySet()) {
                if (!literalProp.getKey().startsWith("__")) {
                    compLocals.put(literalProp.getKey(), inferLiteralComponentPropType(literalProp.getValue()));
                }
            }
            for (BindingSpec binding : node.bindings().values()) {
                if (!"if".equals(binding.targetProperty())
                        && !"when".equals(binding.targetProperty())
                        && !"for".equals(binding.targetProperty())) {
                    Class<?> inferred = inferAndCheckExpr(
                            node, binding.targetProperty(), binding.expression(), scope, null, bag);
                    compLocals.put(binding.targetProperty(), inferred != null ? inferred : Object.class);
                }
            }
            TypeScope childScope;
            if (compDef.targetClass() != null && !compDef.targetClass().isBlank()) {
                Class<?> targetCls = loadTargetClassOrNull(compDef.targetClass().trim());
                if (targetCls != null) {
                    ModelMetadata compMeta = UIModelIntrospector.introspect(targetCls);
                    childScope = scope.childWithModel(compMeta, compLocals, compElemLocals);
                } else {
                    childScope = scope.child(compLocals, compElemLocals);
                }
            } else {
                childScope = scope.child(compLocals, compElemLocals);
            }
            Map<String, String> nextRedirects = new LinkedHashMap<>(node.eventHandlers());
            if (compDef.templateRoot() != null) {
                validateNode(
                        compDef.templateRoot(),
                        document,
                        registry,
                        rootMeta,
                        childScope,
                        nextRedirects,
                        bag
                );
            }
            for (NodeIR slotChild : node.children()) {
                validateNode(slotChild, document, registry, rootMeta, scope, componentEventRedirects, bag);
            }
            return;
        }

        BindingSpec forBinding = node.bindings().get("for");
        if (forBinding != null || "Item".equals(tag)) {
            String forExpr = forBinding != null ? forBinding.expression() : node.properties().get("for");
            if (forExpr != null && !forExpr.isBlank()) {
                Class<?> listType = inferAndCheckExpr(node, "for", forExpr, scope, Iterable.class, bag);
                if (listType != null
                        && listType != Object.class
                        && !Iterable.class.isAssignableFrom(listType)
                        && !ObservableList.class.isAssignableFrom(listType)
                        && !Collection.class.isAssignableFrom(listType)
                        && !listType.isArray()) {
                    bag.error(
                            "BIND_TYPE_MISMATCH",
                            formatDiagnostic(
                                    node, "for", "Iterable / ObservableList",
                                    TypeResolver.friendlyName(listType), forExpr,
                                    "Loop 'for' expression must evaluate to an Iterable, Collection, or ObservableList"
                            ),
                            node.sourceLocation()
                    );
                }
                Class<?> elemType = scope.resolveElementType(forExpr);
                String loopVar = node.properties().getOrDefault("__forVar", "item");
                Map<String, Class<?>> loopLocals = new LinkedHashMap<>();
                loopLocals.put(loopVar, elemType);
                loopLocals.put("index", Integer.class);
                TypeScope childScope = scope.child(loopLocals, Map.of());
                for (NodeIR child : node.children()) {
                    validateNode(child, document, registry, rootMeta, childScope, componentEventRedirects, bag);
                }
                return;
            }
        }

        ComponentDescriptor descriptor = registry.find(tag).orElse(null);

        for (BindingSpec binding : node.bindings().values()) {
            String propName = binding.targetProperty();
            Class<?> expected = resolveExpectedPropType(descriptor, propName);
            inferAndCheckExpr(node, propName, binding.expression(), scope, expected, bag);
        }

        for (Map.Entry<String, String> ev : node.eventHandlers().entrySet()) {
            String eventName = ev.getKey();
            String expr = ev.getValue();
            if (componentEventRedirects != null && componentEventRedirects.containsKey(expr)) {
                expr = componentEventRedirects.get(expr);
            }
            validateActionCall(node, eventName, expr, rootMeta, scope, bag);
        }

        for (NodeIR child : node.children()) {
            validateNode(child, document, registry, rootMeta, scope, componentEventRedirects, bag);
        }
    }

    private static Class<?> inferLiteralComponentPropType(String rawValue) {
        if (rawValue != null) {
            String trimmed = rawValue.trim();
            if ("true".equalsIgnoreCase(trimmed) || "false".equalsIgnoreCase(trimmed)) {
                return Boolean.class;
            }
        }
        return String.class;
    }

    private static Class<?> resolveExpectedPropType(ComponentDescriptor descriptor, String propName) {
        if ("if".equals(propName) || "when".equals(propName)
                || "visible".equals(propName) || "enabled".equals(propName) || "disabled".equals(propName)) {
            return Boolean.class;
        }
        if ("for".equals(propName)) {
            return Iterable.class;
        }
        if (descriptor != null) {
            for (ComponentDescriptor.PropertyDescriptor pd : descriptor.properties()) {
                if (pd.name().equals(propName)) {
                    return pd.type();
                }
            }
        }
        return null;
    }

    private Class<?> inferAndCheckExpr(
            NodeIR node,
            String propName,
            String expr,
            TypeScope scope,
            Class<?> expectedType,
            Diagnostic.Bag bag) {
        if (expr == null || expr.isBlank()) {
            return null;
        }
        ExprNode ast;
        try {
            ast = KairoExpressionParser.parse(expr);
        } catch (KairoExpressionParser.ExprParseException ex) {
            bag.error(ex.code(), ex.getMessage(), node.sourceLocation());
            return null;
        }

        if (ExpressionDependencyCollector.isConstantExpression(ast)) {
            bag.warning(
                    "BIND_CONSTANT_EXPR",
                    formatDiagnostic(
                            node, propName,
                            expectedType != null ? TypeResolver.friendlyName(expectedType) : "Any",
                            TypeResolver.friendlyName(inferType(ast, scope, node, propName, expr, bag)),
                            expr,
                            "Binding expression evaluates to a compile-time constant without model dependencies"
                    ),
                    node.sourceLocation()
            );
        }

        Class<?> actual = inferType(ast, scope, node, propName, expr, bag);
        if (actual != null && expectedType != null
                && expectedType != String.class
                && expectedType != Object.class
                && !TypeResolver.isCompatible(expectedType, actual)) {
            bag.error(
                    "BIND_TYPE_MISMATCH",
                    formatDiagnostic(
                            node, propName,
                            TypeResolver.friendlyName(expectedType),
                            TypeResolver.friendlyName(actual),
                            expr,
                            "Incompatible binding type"
                    ),
                    node.sourceLocation()
            );
        }
        return actual;
    }

    private void validateActionCall(
            NodeIR node,
            String eventName,
            String rawActionExpr,
            ModelMetadata rootMeta,
            TypeScope scope,
            Diagnostic.Bag bag) {
        if (rawActionExpr == null || rawActionExpr.isBlank()) {
            return;
        }
        ExprNode ast;
        try {
            ast = KairoExpressionParser.parse(rawActionExpr);
        } catch (KairoExpressionParser.ExprParseException ex) {
            bag.error(ex.code(), ex.getMessage(), node.sourceLocation());
            return;
        }

        if (ast instanceof ExprNode.CallExpr chained && isBuiltInNavigateChain(chained)) {
            validateBuiltInNavigateChain(node, eventName, rawActionExpr, chained, scope, bag);
            return;
        }

        String actionName;
        List<ExprNode> explicitArgs;
        if (ast instanceof ExprNode.IdentifierExpr id) {
            actionName = id.name();
            explicitArgs = List.of();
        } else if (ast instanceof ExprNode.CallExpr call && call.target() == null) {
            actionName = call.functionName();
            explicitArgs = call.arguments();
        } else {
            bag.error("ACTION_SYNTAX", "Invalid event handler expression '" + rawActionExpr + "'", node.sourceLocation());
            return;
        }

        ActionMetadata action = scope.findAction(actionName);
        if (action == null) {
            action = rootMeta.findAction(actionName);
        }
        if (action == null) {
            if ("navigate".equals(actionName)) {
                validateBuiltInArgCountAndTypes(node, eventName, rawActionExpr, "navigate", explicitArgs, 1, scope, bag);
                return;
            }
            if ("navigateBack".equals(actionName)) {
                validateBuiltInArgCountAndTypes(node, eventName, rawActionExpr, "navigateBack", explicitArgs, 0, scope, bag);
                return;
            }
            String ownerNames = rootMeta.stateClass() != Object.class && rootMeta.stateClass() != Void.class
                    ? rootMeta.targetClass().getSimpleName() + " or " + rootMeta.stateClass().getSimpleName()
                    : rootMeta.targetClass().getSimpleName();
            bag.error(
                    "ACTION_NOT_FOUND",
                    formatDiagnostic(node, eventName, "View action method '" + actionName + "'",
                            "Missing", rawActionExpr, "No matching action method found on " + ownerNames),
                    node.sourceLocation()
            );
            return;
        }
        if (action.issue() == ActionMetadata.Issue.PRIVATE) {
            bag.error(
                    "ACTION_PRIVATE",
                    formatDiagnostic(node, eventName, "Non-private method", "private", rawActionExpr,
                            "Action method '" + actionName + "' is private and inaccessible"),
                    node.sourceLocation()
            );
            return;
        }
        if (action.issue() == ActionMetadata.Issue.AMBIGUOUS) {
            bag.error(
                    "ACTION_AMBIGUOUS",
                    formatDiagnostic(node, eventName, "Unique method signature", "Overloaded", rawActionExpr,
                            "Action method '" + actionName + "' is overloaded and ambiguous"),
                    node.sourceLocation()
            );
            return;
        }

        Class<?>[] params = action.parameterTypes();
        if (!explicitArgs.isEmpty()) {
            if (explicitArgs.size() != params.length) {
                bag.error(
                        "ACTION_ARG_MISMATCH",
                        formatDiagnostic(node, eventName, params.length + " arg(s)", explicitArgs.size() + " arg(s)",
                                rawActionExpr, "Argument count mismatch for action '" + actionName + "'"),
                        node.sourceLocation()
                );
                return;
            }
            for (int i = 0; i < params.length; i++) {
                Class<?> argType = inferType(explicitArgs.get(i), scope, node, eventName, rawActionExpr, bag);
                if (argType != null && !TypeResolver.isCompatible(params[i], argType)) {
                    bag.error(
                            "ACTION_ARG_MISMATCH",
                            formatDiagnostic(node, eventName,
                                    TypeResolver.friendlyName(params[i]),
                                    TypeResolver.friendlyName(argType),
                                    rawActionExpr,
                                    "Incompatible argument type for action '" + actionName + "'"),
                            node.sourceLocation()
                    );
                }
            }
        } else if (params.length > 1) {
            bag.error(
                    "ACTION_ARG_MISMATCH",
                    formatDiagnostic(node, eventName, "0 or 1 parameter", params.length + " parameters",
                            rawActionExpr, "Implicit event handler '" + actionName + "' cannot require " + params.length + " parameters"),
                    node.sourceLocation()
            );
        } else if (params.length == 1) {
            Class<?> payloadType = expectedEventPayloadType(node.componentType(), eventName);
            if (payloadType != null && !TypeResolver.isCompatible(params[0], payloadType)) {
                bag.error(
                        "ACTION_ARG_MISMATCH",
                        formatDiagnostic(node, eventName,
                                TypeResolver.friendlyName(payloadType),
                                TypeResolver.friendlyName(params[0]),
                                rawActionExpr,
                                "Action parameter type is incompatible with event payload"),
                        node.sourceLocation()
                );
            }
        }
    }

    private static boolean isBuiltInNavigateChain(ExprNode.CallExpr call) {
        return call.target() instanceof ExprNode.CallExpr rootCall
                && rootCall.target() == null
                && "navigate".equals(rootCall.functionName())
                && rootCall.arguments().isEmpty();
    }

    private void validateBuiltInNavigateChain(
            NodeIR node,
            String eventName,
            String rawActionExpr,
            ExprNode.CallExpr call,
            TypeScope scope,
            Diagnostic.Bag bag) {
        String method = call.functionName();
        switch (method) {
            case "to", "toView", "replace", "replaceView", "clearAndTo", "clearAndToView" ->
                    validateBuiltInArgCountAndTypes(node, eventName, rawActionExpr, "navigate()." + method, call.arguments(), 1, scope, bag);
            case "back", "clear", "popToRoot" ->
                    validateBuiltInArgCountAndTypes(node, eventName, rawActionExpr, "navigate()." + method, call.arguments(), 0, scope, bag);
            default -> bag.error(
                    "ACTION_NOT_FOUND",
                    formatDiagnostic(node, eventName, "Supported NavigationController method",
                            method, rawActionExpr, "Unsupported navigation method '" + method + "'"),
                    node.sourceLocation()
            );
        }
    }

    private void validateBuiltInArgCountAndTypes(
            NodeIR node,
            String eventName,
            String rawActionExpr,
            String actionLabel,
            List<ExprNode> args,
            int expectedCount,
            TypeScope scope,
            Diagnostic.Bag bag) {
        if (args.size() != expectedCount) {
            bag.error(
                    "ACTION_ARG_MISMATCH",
                    formatDiagnostic(node, eventName, expectedCount + " arg(s)", args.size() + " arg(s)",
                            rawActionExpr, "Argument count mismatch for action '" + actionLabel + "'"),
                    node.sourceLocation()
            );
            return;
        }
        if (expectedCount == 1) {
            Class<?> argType = inferType(args.get(0), scope, node, eventName, rawActionExpr, bag);
            if (argType != null && !TypeResolver.isCompatible(String.class, argType)) {
                bag.error(
                        "ACTION_ARG_MISMATCH",
                        formatDiagnostic(node, eventName, "String", TypeResolver.friendlyName(argType),
                                rawActionExpr, "Incompatible argument type for action '" + actionLabel + "'"),
                        node.sourceLocation()
                );
            }
        }
    }

    private static Class<?> expectedEventPayloadType(String componentType, String eventName) {
        if ("onInput".equals(eventName)) return String.class;
        if ("onChange".equals(eventName)) {
            if ("Checkbox".equals(componentType) || "Switch".equals(componentType)) {
                return Boolean.class;
            }
            if ("Input".equals(componentType) || "TextArea".equals(componentType) || "Select".equals(componentType)) {
                return String.class;
            }
        }
        return null;
    }

    private static Class<?> inferType(
            ExprNode ast,
            TypeScope scope,
            NodeIR node,
            String propName,
            String fullExpr,
            Diagnostic.Bag bag) {
        if (ast instanceof ExprNode.LiteralExpr lit) {
            return lit.value() == null ? Object.class : lit.value().getClass();
        }
        if (ast instanceof ExprNode.IdentifierExpr id) {
            Class<?> resolved = scope.resolveRoot(id.name());
            if (resolved == null && bag != null && node != null) {
                bag.error(
                        "BIND_UNKNOWN_PROPERTY",
                        formatDiagnostic(node, propName, "Declared property", "Missing '" + id.name() + "'",
                                fullExpr, "Unknown identifier '" + id.name() + "'"),
                        node.sourceLocation()
                );
            }
            return resolved;
        }
        if (ast instanceof ExprNode.PropertyAccessExpr prop) {
            Class<?> targetType = inferType(prop.target(), scope, node, propName, fullExpr, bag);
            if (targetType == null || targetType == Object.class) {
                return Object.class;
            }
            PropertyMetadata member = findPropertyOnType(targetType, prop.property(), scope);
            if (member == null) {
                if (bag != null && node != null) {
                    bag.error(
                            "BIND_UNKNOWN_PROPERTY",
                            formatDiagnostic(node, propName, "Property '" + prop.property() + "' on " + targetType.getSimpleName(),
                                    "Missing", fullExpr,
                                    "Property '" + prop.property() + "' does not exist on " + targetType.getSimpleName()),
                            node.sourceLocation()
                    );
                }
                return null;
            }
            return member.valueType();
        }
        if (ast instanceof ExprNode.UnaryExpr u) {
            if ("!".equals(u.operator())) {
                inferType(u.operand(), scope, node, propName, fullExpr, bag);
                return Boolean.class;
            }
            return inferType(u.operand(), scope, node, propName, fullExpr, bag);
        }
        if (ast instanceof ExprNode.BinaryExpr bin) {
            Class<?> left = inferType(bin.left(), scope, node, propName, fullExpr, bag);
            Class<?> right = inferType(bin.right(), scope, node, propName, fullExpr, bag);
            return switch (bin.operator()) {
                case "&&", "||", "==", "!=", "<", "<=", ">", ">=" -> Boolean.class;
                case "+" -> (left == String.class || right == String.class) ? String.class : unifyNumeric(left, right);
                case "-", "*", "/" -> unifyNumeric(left, right);
                default -> Object.class;
            };
        }
        if (ast instanceof ExprNode.TernaryExpr t) {
            inferType(t.condition(), scope, node, propName, fullExpr, bag);
            Class<?> whenTrue = inferType(t.whenTrue(), scope, node, propName, fullExpr, bag);
            Class<?> whenFalse = inferType(t.whenFalse(), scope, node, propName, fullExpr, bag);
            if (whenTrue != null && whenTrue == whenFalse) return whenTrue;
            return Object.class;
        }
        if (ast instanceof ExprNode.CallExpr c) {
            if (c.target() != null) {
                inferType(c.target(), scope, node, propName, fullExpr, bag);
            }
            for (ExprNode arg : c.arguments()) {
                inferType(arg, scope, node, propName, fullExpr, bag);
            }
            return switch (c.functionName()) {
                case "isEmpty", "isBlank", "contains", "startsWith", "endsWith", "containsKey" -> Boolean.class;
                case "length", "size" -> Integer.class;
                case "trim", "toLowerCase", "toUpperCase", "t" -> String.class;
                default -> Object.class;
            };
        }
        return Object.class;
    }

    private static Class<?> unifyNumeric(Class<?> left, Class<?> right) {
        if (left == Double.class || right == Double.class || left == Float.class || right == Float.class) {
            return Double.class;
        }
        return Long.class;
    }

    private static Class<?> loadTargetClassOrNull(String fqcn) {
        try {
            ClassLoader cl = Thread.currentThread().getContextClassLoader();
            return Class.forName(fqcn, false, cl != null ? cl : DeclarativeModelValidator.class.getClassLoader());
        } catch (ClassNotFoundException ex) {
            return null;
        }
    }

    private static PropertyMetadata findPropertyOnType(Class<?> targetType, String propName, TypeScope scope) {
        ModelMetadata targetMeta = UIModelIntrospector.introspect(targetType);
        PropertyMetadata found = targetMeta.findProperty(propName);
        if (found != null) return found;
        if (scope.modelMetadata != null && targetType == scope.modelMetadata.stateClass()) {
            return scope.modelMetadata.findStateProperty(propName);
        }
        return null;
    }

    private static String formatDiagnostic(
            NodeIR node,
            String property,
            String expected,
            String received,
            String expression,
            String summary) {
        SourceLocation loc = node.sourceLocation();
        String idPart = node.logicalId() != null ? " id=\"" + node.logicalId() + "\"" : "";
        return summary + "\n"
                + "File: " + loc.file() + "\n"
                + "Line: " + loc.line() + "\n"
                + "Element: <" + node.componentType() + idPart + ">\n"
                + "Property: " + property + "\n"
                + "Expected: " + expected + "\n"
                + "Received: " + received + "\n"
                + "Expression: " + expression;
    }
}
