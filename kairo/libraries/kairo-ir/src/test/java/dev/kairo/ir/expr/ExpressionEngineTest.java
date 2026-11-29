package dev.kairo.ir.expr;

import dev.kairo.core.Diagnostic;
import dev.kairo.core.SourceLocation;
import dev.kairo.ir.BindingExpressionValidator;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

final class ExpressionEngineTest {
    @Test
    void parsesOperatorsTernariesAndDottedPathsCleanly() {
        ExprNode ast = KairoExpressionParser.parse(
                "state.loading ? \"A autenticar...\" : (state.count >= 2 && !state.blocked ? 'Ok' : 'Wait')"
        );
        assertThat(ast).isInstanceOf(ExprNode.TernaryExpr.class);
        assertThat(ExpressionDependencyCollector.dependencies(ast))
                .containsExactlyInAnyOrder("state.loading", "state.count", "state.blocked");
        assertThat(ExpressionDependencyCollector.rootIdentifiers(ast))
                .containsExactly("state");
    }

    @Test
    void detectsConstantExpressionsVsReactiveDependencies() {
        ExprNode constant = KairoExpressionParser.parse("2 + 3 * 4");
        ExprNode dynamic = KairoExpressionParser.parse("state.email != ''");

        assertThat(ExpressionDependencyCollector.isConstantExpression(constant)).isTrue();
        assertThat(ExpressionDependencyCollector.isConstantExpression(dynamic)).isFalse();
    }

    @Test
    void rejectsUnsafeConstructsAndMalformedSyntaxWithExplicitCodes() {
        BindingExpressionValidator validator = new BindingExpressionValidator();
        SourceLocation loc = new SourceLocation("test.xml", 12, 4);

        Diagnostic.Bag bag = new Diagnostic.Bag();
        validator.validate("state.email != '' && state.canSubmit", loc, bag);
        validator.validate("openUser(item.id)", loc, bag);
        assertThat(bag.hasErrors()).isFalse();

        Diagnostic.Bag unsafeBag = new Diagnostic.Bag();
        validator.validate("state.x = 1", loc, unsafeBag);
        validator.validate("System.exit(1)", loc, unsafeBag);
        validator.validate("new Object()", loc, unsafeBag);
        assertThat(unsafeBag.all())
                .hasSize(3)
                .allMatch(d -> "EXPR_UNSAFE".equals(d.code()));

        assertThatThrownBy(() -> KairoExpressionParser.parse("state.a + "))
                .isInstanceOf(KairoExpressionParser.ExprParseException.class)
                .satisfies(ex -> assertThat(((KairoExpressionParser.ExprParseException) ex).code()).isEqualTo("EXPR_SYNTAX"));
    }
}
