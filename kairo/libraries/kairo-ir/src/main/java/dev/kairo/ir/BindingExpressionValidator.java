package dev.kairo.ir;

import dev.kairo.core.Diagnostic;
import dev.kairo.core.SourceLocation;
import dev.kairo.ir.expr.KairoExpressionParser;

/**
 * Validates binding expressions against Kairo's safe expression AST grammar (no eval, no arbitrary Java).
 * Supports identifiers, !flag, dotted paths, operators (==, !=, &&, ||, <, >, <=, >=, +, -, *, /),
 * ternaries (cond ? a : b), literals, and safe calls.
 */
public final class BindingExpressionValidator {
    public void validate(String expression, SourceLocation location, Diagnostic.Bag diagnostics) {
        if (expression == null || expression.isBlank()) {
            diagnostics.error("EXPR_EMPTY", "Binding expression cannot be empty", location);
            return;
        }
        try {
            KairoExpressionParser.parse(expression);
        } catch (KairoExpressionParser.ExprParseException ex) {
            diagnostics.error(ex.code(), ex.getMessage(), location);
        }
    }
}
