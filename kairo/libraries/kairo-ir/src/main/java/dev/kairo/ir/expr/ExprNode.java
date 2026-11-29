package dev.kairo.ir.expr;

import java.util.List;

/**
 * Abstract Syntax Tree nodes for Kairo's safe declarative binding and action expressions.
 */
public sealed interface ExprNode {
    record LiteralExpr(Object value) implements ExprNode {}

    record IdentifierExpr(String name) implements ExprNode {}

    record PropertyAccessExpr(ExprNode target, String property) implements ExprNode {}

    record UnaryExpr(String operator, ExprNode operand) implements ExprNode {}

    record BinaryExpr(String operator, ExprNode left, ExprNode right) implements ExprNode {}

    record TernaryExpr(ExprNode condition, ExprNode whenTrue, ExprNode whenFalse) implements ExprNode {}

    record CallExpr(ExprNode target, String functionName, List<ExprNode> arguments) implements ExprNode {
        public CallExpr {
            arguments = List.copyOf(arguments);
        }
    }
}
