package dev.kairo.ir.expr;

import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Set;

/**
 * Extracts symbolic path dependencies and root identifiers from parsed Kairo ExprNodes.
 */
public final class ExpressionDependencyCollector {
    private ExpressionDependencyCollector() {}

    public static Set<String> dependencies(String expression) {
        if (expression == null || expression.isBlank()) {
            return Set.of();
        }
        ExprNode ast = KairoExpressionParser.parse(expression);
        return dependencies(ast);
    }

    public static Set<String> dependencies(ExprNode node) {
        if (node == null) {
            return Set.of();
        }
        Set<String> paths = new LinkedHashSet<>();
        collectPaths(node, paths);
        return Collections.unmodifiableSet(paths);
    }

    public static Set<String> rootIdentifiers(ExprNode node) {
        if (node == null) {
            return Set.of();
        }
        Set<String> roots = new LinkedHashSet<>();
        collectRoots(node, roots);
        return Collections.unmodifiableSet(roots);
    }

    public static boolean isConstantExpression(ExprNode node) {
        return dependencies(node).isEmpty() && !containsCall(node);
    }

    private static boolean containsCall(ExprNode node) {
        if (node == null) return false;
        if (node instanceof ExprNode.CallExpr) return true;
        if (node instanceof ExprNode.UnaryExpr u) return containsCall(u.operand());
        if (node instanceof ExprNode.BinaryExpr b) return containsCall(b.left()) || containsCall(b.right());
        if (node instanceof ExprNode.TernaryExpr t) {
            return containsCall(t.condition()) || containsCall(t.whenTrue()) || containsCall(t.whenFalse());
        }
        if (node instanceof ExprNode.PropertyAccessExpr p) return containsCall(p.target());
        return false;
    }

    private static void collectPaths(ExprNode node, Set<String> out) {
        if (node instanceof ExprNode.LiteralExpr) {
            return;
        }
        if (node instanceof ExprNode.IdentifierExpr id) {
            out.add(id.name());
            return;
        }
        if (node instanceof ExprNode.PropertyAccessExpr prop) {
            String path = tryFormatPath(prop);
            if (path != null) {
                out.add(path);
            } else {
                collectPaths(prop.target(), out);
            }
            return;
        }
        if (node instanceof ExprNode.UnaryExpr unary) {
            collectPaths(unary.operand(), out);
            return;
        }
        if (node instanceof ExprNode.BinaryExpr bin) {
            collectPaths(bin.left(), out);
            collectPaths(bin.right(), out);
            return;
        }
        if (node instanceof ExprNode.TernaryExpr ternary) {
            collectPaths(ternary.condition(), out);
            collectPaths(ternary.whenTrue(), out);
            collectPaths(ternary.whenFalse(), out);
            return;
        }
        if (node instanceof ExprNode.CallExpr call) {
            if (call.target() != null) {
                collectPaths(call.target(), out);
            }
            for (ExprNode arg : call.arguments()) {
                collectPaths(arg, out);
            }
        }
    }

    private static void collectRoots(ExprNode node, Set<String> out) {
        if (node instanceof ExprNode.IdentifierExpr id) {
            out.add(id.name());
        } else if (node instanceof ExprNode.PropertyAccessExpr prop) {
            collectRoots(prop.target(), out);
        } else if (node instanceof ExprNode.UnaryExpr u) {
            collectRoots(u.operand(), out);
        } else if (node instanceof ExprNode.BinaryExpr b) {
            collectRoots(b.left(), out);
            collectRoots(b.right(), out);
        } else if (node instanceof ExprNode.TernaryExpr t) {
            collectRoots(t.condition(), out);
            collectRoots(t.whenTrue(), out);
            collectRoots(t.whenFalse(), out);
        } else if (node instanceof ExprNode.CallExpr c) {
            if (c.target() != null) collectRoots(c.target(), out);
            for (ExprNode arg : c.arguments()) {
                collectRoots(arg, out);
            }
        }
    }

    public static String tryFormatPath(ExprNode node) {
        if (node instanceof ExprNode.IdentifierExpr id) {
            return id.name();
        }
        if (node instanceof ExprNode.PropertyAccessExpr prop) {
            String prefix = tryFormatPath(prop.target());
            return prefix != null ? prefix + "." + prop.property() : null;
        }
        return null;
    }
}
