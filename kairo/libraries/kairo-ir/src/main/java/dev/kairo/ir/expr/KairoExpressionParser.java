package dev.kairo.ir.expr;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Lexer and recursive-descent parser for Kairo's safe declarative expressions.
 * Supports literals, identifiers, dotted property access, safe helper calls,
 * arithmetic, comparisons, boolean logic, unary !/-, and ternary cond ? a : b.
 * Rejects imperative/reflective constructs with EXPR_UNSAFE and malformed syntax with EXPR_SYNTAX.
 */
public final class KairoExpressionParser {
    private static final Set<String> FORBIDDEN_IDENTIFIERS = Set.of(
            "runtime", "system", "class", "processbuilder", "thread",
            "reflect", "methodhandles", "classloader"
    );
    private static final Set<String> FORBIDDEN_CALLS = Set.of(
            "getruntime", "exec", "exit", "forname", "getclass", "invoke",
            "newinstance", "setaccessible", "loadlibrary", "load"
    );

    public static final class ExprParseException extends RuntimeException {
        private static final long serialVersionUID = 1L;
        private final String code;

        public ExprParseException(String code, String message) {
            super(message);
            this.code = code;
        }

        public String code() {
            return code;
        }
    }

    private enum TokenType {
        IDENT, STRING, NUMBER, BOOLEAN, NULL,
        BANG, MINUS, PLUS, STAR, SLASH,
        LT, LE, GT, GE, EQ, NE, AND, OR,
        QUESTION, COLON, DOT, COMMA, LPAREN, RPAREN,
        EOF
    }

    private record Token(TokenType type, String lexeme, Object literal, int position) {}

    private KairoExpressionParser() {}

    public static ExprNode parse(String expression) {
        if (expression == null || expression.isBlank()) {
            throw new ExprParseException("EXPR_EMPTY", "Binding expression cannot be empty");
        }
        String trimmed = expression.trim();
        List<Token> tokens = tokenize(trimmed);
        Parser parser = new Parser(trimmed, tokens);
        ExprNode node = parser.parseTernary();
        if (parser.peek().type() != TokenType.EOF) {
            throw new ExprParseException(
                    "EXPR_SYNTAX",
                    "Unexpected token '" + parser.peek().lexeme() + "' in Kairo expression '" + trimmed + "'"
            );
        }
        return node;
    }

    private static List<Token> tokenize(String input) {
        List<Token> tokens = new ArrayList<>();
        int i = 0;
        int len = input.length();
        while (i < len) {
            char c = input.charAt(i);
            if (Character.isWhitespace(c)) {
                i++;
                continue;
            }
            if (c == ';') {
                throw new ExprParseException("EXPR_UNSAFE", "Semicolon ';' is forbidden in binding expression: '" + input + "'");
            }
            if (c == '\'' || c == '"') {
                char quote = c;
                int start = i++;
                StringBuilder sb = new StringBuilder();
                boolean closed = false;
                while (i < len) {
                    char ch = input.charAt(i++);
                    if (ch == '\\' && i < len) {
                        char esc = input.charAt(i++);
                        switch (esc) {
                            case 'n' -> sb.append('\n');
                            case 't' -> sb.append('\t');
                            case 'r' -> sb.append('\r');
                            case '\\' -> sb.append('\\');
                            case '\'' -> sb.append('\'');
                            case '"' -> sb.append('"');
                            default -> sb.append(esc);
                        }
                    } else if (ch == quote) {
                        closed = true;
                        break;
                    } else {
                        sb.append(ch);
                    }
                }
                if (!closed) {
                    throw new ExprParseException("EXPR_SYNTAX", "Unterminated string literal in expression: '" + input + "'");
                }
                tokens.add(new Token(TokenType.STRING, input.substring(start, i), sb.toString(), start));
                continue;
            }

            if (c == '-' && i + 1 < len && input.charAt(i + 1) == '>') {
                throw new ExprParseException("EXPR_UNSAFE", "Lambda syntax '->' is forbidden in binding expression: '" + input + "'");
            }
            if (c == ':' && i + 1 < len && input.charAt(i + 1) == ':') {
                throw new ExprParseException("EXPR_UNSAFE", "Method reference '::' is forbidden in binding expression: '" + input + "'");
            }
            if (c == '=') {
                if (i + 1 < len && input.charAt(i + 1) == '=') {
                    tokens.add(new Token(TokenType.EQ, "==", null, i));
                    i += 2;
                    continue;
                }
                throw new ExprParseException("EXPR_UNSAFE", "Assignment '=' is forbidden in binding expression: '" + input + "'");
            }
            if (c == '!') {
                if (i + 1 < len && input.charAt(i + 1) == '=') {
                    tokens.add(new Token(TokenType.NE, "!=", null, i));
                    i += 2;
                } else {
                    tokens.add(new Token(TokenType.BANG, "!", null, i));
                    i++;
                }
                continue;
            }
            if (c == '<') {
                if (i + 1 < len && input.charAt(i + 1) == '=') {
                    tokens.add(new Token(TokenType.LE, "<=", null, i));
                    i += 2;
                } else {
                    tokens.add(new Token(TokenType.LT, "<", null, i));
                    i++;
                }
                continue;
            }
            if (c == '>') {
                if (i + 1 < len && input.charAt(i + 1) == '=') {
                    tokens.add(new Token(TokenType.GE, ">=", null, i));
                    i += 2;
                } else {
                    tokens.add(new Token(TokenType.GT, ">", null, i));
                    i++;
                }
                continue;
            }
            if (c == '&' && i + 1 < len && input.charAt(i + 1) == '&') {
                tokens.add(new Token(TokenType.AND, "&&", null, i));
                i += 2;
                continue;
            }
            if (c == '|' && i + 1 < len && input.charAt(i + 1) == '|') {
                tokens.add(new Token(TokenType.OR, "||", null, i));
                i += 2;
                continue;
            }
            switch (c) {
                case '+' -> { tokens.add(new Token(TokenType.PLUS, "+", null, i++)); continue; }
                case '-' -> { tokens.add(new Token(TokenType.MINUS, "-", null, i++)); continue; }
                case '*' -> { tokens.add(new Token(TokenType.STAR, "*", null, i++)); continue; }
                case '/' -> { tokens.add(new Token(TokenType.SLASH, "/", null, i++)); continue; }
                case '?' -> { tokens.add(new Token(TokenType.QUESTION, "?", null, i++)); continue; }
                case ':' -> { tokens.add(new Token(TokenType.COLON, ":", null, i++)); continue; }
                case '.' -> { tokens.add(new Token(TokenType.DOT, ".", null, i++)); continue; }
                case ',' -> { tokens.add(new Token(TokenType.COMMA, ",", null, i++)); continue; }
                case '(' -> { tokens.add(new Token(TokenType.LPAREN, "(", null, i++)); continue; }
                case ')' -> { tokens.add(new Token(TokenType.RPAREN, ")", null, i++)); continue; }
                default -> {}
            }

            if (Character.isDigit(c)) {
                int start = i;
                boolean isDecimal = false;
                while (i < len && Character.isDigit(input.charAt(i))) {
                    i++;
                }
                if (i < len && input.charAt(i) == '.' && i + 1 < len && Character.isDigit(input.charAt(i + 1))) {
                    isDecimal = true;
                    i++;
                    while (i < len && Character.isDigit(input.charAt(i))) {
                        i++;
                    }
                }
                String numStr = input.substring(start, i);
                try {
                    Number num = isDecimal ? Double.valueOf(numStr) : Long.valueOf(numStr);
                    tokens.add(new Token(TokenType.NUMBER, numStr, num, start));
                } catch (NumberFormatException ex) {
                    throw new ExprParseException("EXPR_SYNTAX", "Invalid numeric literal '" + numStr + "'");
                }
                continue;
            }

            if (isIdentStart(c)) {
                int start = i++;
                while (i < len && isIdentPart(input.charAt(i))) {
                    i++;
                }
                String ident = input.substring(start, i);
                String lower = ident.toLowerCase(Locale.ROOT);
                if ("new".equals(ident) || FORBIDDEN_IDENTIFIERS.contains(lower)) {
                    throw new ExprParseException(
                            "EXPR_UNSAFE",
                            "Unsafe or imperative identifier '" + ident + "' in binding expression: '" + input + "'"
                    );
                }
                if ("true".equals(ident)) {
                    tokens.add(new Token(TokenType.BOOLEAN, ident, Boolean.TRUE, start));
                } else if ("false".equals(ident)) {
                    tokens.add(new Token(TokenType.BOOLEAN, ident, Boolean.FALSE, start));
                } else if ("null".equals(ident)) {
                    tokens.add(new Token(TokenType.NULL, ident, null, start));
                } else {
                    tokens.add(new Token(TokenType.IDENT, ident, ident, start));
                }
                continue;
            }

            throw new ExprParseException(
                    "EXPR_SYNTAX",
                    "Unexpected character '" + c + "' in Kairo expression '" + input + "'"
            );
        }
        tokens.add(new Token(TokenType.EOF, "", null, len));
        return tokens;
    }

    private static boolean isIdentStart(char c) {
        return Character.isLetter(c) || c == '_';
    }

    private static boolean isIdentPart(char c) {
        return Character.isLetterOrDigit(c) || c == '_';
    }

    private static final class Parser {
        private final String raw;
        private final List<Token> tokens;
        private int cursor;

        Parser(String raw, List<Token> tokens) {
            this.raw = raw;
            this.tokens = tokens;
        }

        Token peek() {
            return tokens.get(cursor);
        }

        Token advance() {
            Token current = tokens.get(cursor);
            if (current.type() != TokenType.EOF) {
                cursor++;
            }
            return current;
        }

        boolean match(TokenType type) {
            if (peek().type() == type) {
                advance();
                return true;
            }
            return false;
        }

        Token expect(TokenType type, String message) {
            if (peek().type() == type) {
                return advance();
            }
            throw new ExprParseException("EXPR_SYNTAX", message + " in expression '" + raw + "'");
        }

        ExprNode parseTernary() {
            ExprNode cond = parseOr();
            if (match(TokenType.QUESTION)) {
                ExprNode whenTrue = parseTernary();
                expect(TokenType.COLON, "Expected ':' in ternary expression");
                ExprNode whenFalse = parseTernary();
                return new ExprNode.TernaryExpr(cond, whenTrue, whenFalse);
            }
            return cond;
        }

        ExprNode parseOr() {
            ExprNode left = parseAnd();
            while (match(TokenType.OR)) {
                ExprNode right = parseAnd();
                left = new ExprNode.BinaryExpr("||", left, right);
            }
            return left;
        }

        ExprNode parseAnd() {
            ExprNode left = parseEquality();
            while (match(TokenType.AND)) {
                ExprNode right = parseEquality();
                left = new ExprNode.BinaryExpr("&&", left, right);
            }
            return left;
        }

        ExprNode parseEquality() {
            ExprNode left = parseComparison();
            while (peek().type() == TokenType.EQ || peek().type() == TokenType.NE) {
                String op = advance().lexeme();
                ExprNode right = parseComparison();
                left = new ExprNode.BinaryExpr(op, left, right);
            }
            return left;
        }

        ExprNode parseComparison() {
            ExprNode left = parseAdditive();
            while (peek().type() == TokenType.LT
                    || peek().type() == TokenType.LE
                    || peek().type() == TokenType.GT
                    || peek().type() == TokenType.GE) {
                String op = advance().lexeme();
                ExprNode right = parseAdditive();
                left = new ExprNode.BinaryExpr(op, left, right);
            }
            return left;
        }

        ExprNode parseAdditive() {
            ExprNode left = parseMultiplicative();
            while (peek().type() == TokenType.PLUS || peek().type() == TokenType.MINUS) {
                String op = advance().lexeme();
                ExprNode right = parseMultiplicative();
                left = new ExprNode.BinaryExpr(op, left, right);
            }
            return left;
        }

        ExprNode parseMultiplicative() {
            ExprNode left = parseUnary();
            while (peek().type() == TokenType.STAR || peek().type() == TokenType.SLASH) {
                String op = advance().lexeme();
                ExprNode right = parseUnary();
                left = new ExprNode.BinaryExpr(op, left, right);
            }
            return left;
        }

        ExprNode parseUnary() {
            if (peek().type() == TokenType.BANG || peek().type() == TokenType.MINUS) {
                String op = advance().lexeme();
                return new ExprNode.UnaryExpr(op, parseUnary());
            }
            return parsePostfix();
        }

        ExprNode parsePostfix() {
            ExprNode expr = parsePrimary();
            while (true) {
                if (match(TokenType.DOT)) {
                    Token member = expect(TokenType.IDENT, "Expected property or method name after '.'");
                    String name = member.lexeme();
                    if (FORBIDDEN_CALLS.contains(name.toLowerCase(Locale.ROOT))) {
                        throw new ExprParseException(
                                "EXPR_UNSAFE",
                                "Unsafe member '" + name + "' in binding expression: '" + raw + "'"
                        );
                    }
                    if (match(TokenType.LPAREN)) {
                        List<ExprNode> args = parseArgs();
                        expr = new ExprNode.CallExpr(expr, name, args);
                    } else {
                        expr = new ExprNode.PropertyAccessExpr(expr, name);
                    }
                } else if (expr instanceof ExprNode.IdentifierExpr id && match(TokenType.LPAREN)) {
                    if (FORBIDDEN_CALLS.contains(id.name().toLowerCase(Locale.ROOT))) {
                        throw new ExprParseException(
                                "EXPR_UNSAFE",
                                "Unsafe function '" + id.name() + "' in binding expression: '" + raw + "'"
                        );
                    }
                    List<ExprNode> args = parseArgs();
                    expr = new ExprNode.CallExpr(null, id.name(), args);
                } else {
                    break;
                }
            }
            return expr;
        }

        List<ExprNode> parseArgs() {
            List<ExprNode> args = new ArrayList<>();
            if (!match(TokenType.RPAREN)) {
                do {
                    args.add(parseTernary());
                } while (match(TokenType.COMMA));
                expect(TokenType.RPAREN, "Expected ')' after argument list");
            }
            return args;
        }

        ExprNode parsePrimary() {
            Token t = peek();
            return switch (t.type()) {
                case STRING, NUMBER, BOOLEAN, NULL -> {
                    advance();
                    yield new ExprNode.LiteralExpr(t.literal());
                }
                case IDENT -> {
                    advance();
                    yield new ExprNode.IdentifierExpr(t.lexeme());
                }
                case LPAREN -> {
                    advance();
                    ExprNode inner = parseTernary();
                    expect(TokenType.RPAREN, "Expected closing ')'");
                    yield inner;
                }
                default -> throw new ExprParseException(
                        "EXPR_SYNTAX",
                        "Invalid Kairo binding expression '" + raw + "' near '" + t.lexeme() + "'"
                );
            };
        }
    }
}
