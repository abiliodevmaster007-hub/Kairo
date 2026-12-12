package dev.kairo.extension.runtime;

import dev.kairo.api.extension.ExtensionException;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Self-contained RFC-8259 JSON parser (zero third-party dependencies, Android ART safe).
 */
final class SimpleJsonParser {
    private final String input;
    private final int length;
    private int pos;

    private SimpleJsonParser(String input) {
        this.input = input != null ? input : "";
        this.length = this.input.length();
    }

    static Object parse(String json) {
        if (json == null) {
            throw new ExtensionException("JSON input cannot be null");
        }
        SimpleJsonParser parser = new SimpleJsonParser(json);
        parser.skipWhitespace();
        Object value = parser.readValue();
        parser.skipWhitespace();
        if (parser.pos < parser.length) {
            throw parser.error("Unexpected trailing character '" + parser.input.charAt(parser.pos) + "'");
        }
        return value;
    }

    @SuppressWarnings("unchecked")
    static Map<String, Object> parseObject(String json) {
        Object parsed = parse(json);
        if (!(parsed instanceof Map<?, ?>)) {
            throw new ExtensionException("Expected top-level JSON object in extension.json");
        }
        return (Map<String, Object>) parsed;
    }

    private Object readValue() {
        skipWhitespace();
        if (pos >= length) {
            throw error("Unexpected end of JSON input");
        }
        char ch = input.charAt(pos);
        return switch (ch) {
            case '{' -> readObject();
            case '[' -> readArray();
            case '"' -> readString();
            case 't', 'f' -> readBoolean();
            case 'n' -> readNull();
            default -> {
                if (ch == '-' || (ch >= '0' && ch <= '9')) {
                    yield readNumber();
                }
                throw error("Unexpected character '" + ch + "'");
            }
        };
    }

    private Map<String, Object> readObject() {
        expect('{');
        Map<String, Object> map = new LinkedHashMap<>();
        skipWhitespace();
        if (peek('}')) {
            pos++;
            return Collections.unmodifiableMap(map);
        }
        while (true) {
            skipWhitespace();
            if (!peek('"')) {
                throw error("Expected object key string");
            }
            String key = readString();
            skipWhitespace();
            expect(':');
            Object val = readValue();
            map.put(key, val);
            skipWhitespace();
            if (peek(',')) {
                pos++;
                continue;
            }
            if (peek('}')) {
                pos++;
                break;
            }
            throw error("Expected ',' or '}' in JSON object");
        }
        return Collections.unmodifiableMap(map);
    }

    private List<Object> readArray() {
        expect('[');
        List<Object> list = new ArrayList<>();
        skipWhitespace();
        if (peek(']')) {
            pos++;
            return Collections.unmodifiableList(list);
        }
        while (true) {
            list.add(readValue());
            skipWhitespace();
            if (peek(',')) {
                pos++;
                continue;
            }
            if (peek(']')) {
                pos++;
                break;
            }
            throw error("Expected ',' or ']' in JSON array");
        }
        return Collections.unmodifiableList(list);
    }

    private String readString() {
        expect('"');
        StringBuilder sb = new StringBuilder();
        while (pos < length) {
            char ch = input.charAt(pos++);
            if (ch == '"') {
                return sb.toString();
            }
            if (ch == '\\') {
                if (pos >= length) {
                    throw error("Unterminated escape sequence in string");
                }
                char esc = input.charAt(pos++);
                switch (esc) {
                    case '"': sb.append('"'); break;
                    case '\\': sb.append('\\'); break;
                    case '/': sb.append('/'); break;
                    case 'b': sb.append('\b'); break;
                    case 'f': sb.append('\f'); break;
                    case 'n': sb.append('\n'); break;
                    case 'r': sb.append('\r'); break;
                    case 't': sb.append('\t'); break;
                    case 'u':
                        if (pos + 4 > length) {
                            throw error("Invalid unicode escape in string");
                        }
                        String hex = input.substring(pos, pos + 4);
                        pos += 4;
                        try {
                            sb.append((char) Integer.parseInt(hex, 16));
                        } catch (NumberFormatException ex) {
                            throw error("Invalid unicode escape \\u" + hex);
                        }
                        break;
                    default:
                        throw error("Invalid escape '\\" + esc + "'");
                }
            } else if (ch < 0x20) {
                throw error("Unescaped control character in string");
            } else {
                sb.append(ch);
            }
        }
        throw error("Unterminated JSON string");
    }

    private Boolean readBoolean() {
        if (input.startsWith("true", pos)) {
            pos += 4;
            return Boolean.TRUE;
        }
        if (input.startsWith("false", pos)) {
            pos += 5;
            return Boolean.FALSE;
        }
        throw error("Invalid boolean literal");
    }

    private Object readNull() {
        if (input.startsWith("null", pos)) {
            pos += 4;
            return null;
        }
        throw error("Invalid null literal");
    }

    private Number readNumber() {
        int start = pos;
        if (input.charAt(pos) == '-') {
            pos++;
        }
        if (pos >= length || !isDigit(input.charAt(pos))) {
            throw error("Invalid number");
        }
        while (pos < length && isDigit(input.charAt(pos))) {
            pos++;
        }
        boolean isFloat = false;
        if (pos < length && input.charAt(pos) == '.') {
            isFloat = true;
            pos++;
            if (pos >= length || !isDigit(input.charAt(pos))) {
                throw error("Invalid fractional number");
            }
            while (pos < length && isDigit(input.charAt(pos))) {
                pos++;
            }
        }
        if (pos < length && (input.charAt(pos) == 'e' || input.charAt(pos) == 'E')) {
            isFloat = true;
            pos++;
            if (pos < length && (input.charAt(pos) == '+' || input.charAt(pos) == '-')) {
                pos++;
            }
            if (pos >= length || !isDigit(input.charAt(pos))) {
                throw error("Invalid exponent in number");
            }
            while (pos < length && isDigit(input.charAt(pos))) {
                pos++;
            }
        }
        String raw = input.substring(start, pos);
        try {
            return isFloat ? Double.valueOf(raw) : Long.valueOf(raw);
        } catch (NumberFormatException ex) {
            throw error("Invalid number literal '" + raw + "'");
        }
    }

    private void skipWhitespace() {
        while (pos < length) {
            char ch = input.charAt(pos);
            if (ch == ' ' || ch == '\t' || ch == '\n' || ch == '\r') {
                pos++;
            } else {
                break;
            }
        }
    }

    private boolean peek(char expected) {
        return pos < length && input.charAt(pos) == expected;
    }

    private void expect(char expected) {
        if (pos >= length || input.charAt(pos) != expected) {
            throw error("Expected '" + expected + "'");
        }
        pos++;
    }

    private static boolean isDigit(char ch) {
        return ch >= '0' && ch <= '9';
    }

    private ExtensionException error(String message) {
        return new ExtensionException(message + " at index " + pos);
    }
}
