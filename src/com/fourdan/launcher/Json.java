package com.fourdan.launcher;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

final class Json {
    private Json() {}

    static Object parse(String source) {
        Parser parser = new Parser(source);
        Object value = parser.value();
        parser.space();
        if (!parser.end()) throw new IllegalArgumentException("Unexpected data after JSON value at " + parser.pos);
        return value;
    }

    @SuppressWarnings("unchecked")
    static Map<String, Object> object(Object value) {
        return value instanceof Map<?, ?> map ? (Map<String, Object>) map : new LinkedHashMap<>();
    }

    @SuppressWarnings("unchecked")
    static List<Object> array(Object value) {
        return value instanceof List<?> list ? (List<Object>) list : new ArrayList<>();
    }

    static String string(Object value, String fallback) {
        return value == null ? fallback : String.valueOf(value);
    }

    static int integer(Object value, int fallback) {
        if (value instanceof Number n) return n.intValue();
        try { return value == null ? fallback : Integer.parseInt(value.toString()); }
        catch (RuntimeException ex) { return fallback; }
    }

    static long longValue(Object value, long fallback) {
        if (value instanceof Number n) return n.longValue();
        try { return value == null ? fallback : Long.parseLong(value.toString()); }
        catch (RuntimeException ex) { return fallback; }
    }

    static double decimal(Object value, double fallback) {
        if (value instanceof Number n) return n.doubleValue();
        try { return value == null ? fallback : Double.parseDouble(value.toString()); }
        catch (RuntimeException ex) { return fallback; }
    }

    static boolean bool(Object value, boolean fallback) {
        return value instanceof Boolean b ? b : fallback;
    }

    static Object get(Map<String, Object> object, String key) { return object.get(key); }
    static Map<String, Object> map(Object... pairs) {
        Map<String, Object> result = new LinkedHashMap<>();
        for (int i = 0; i + 1 < pairs.length; i += 2) result.put(String.valueOf(pairs[i]), pairs[i + 1]);
        return result;
    }

    static Object read(Path file, Object fallback) {
        try {
            if (Files.isRegularFile(file)) return parse(Files.readString(file, StandardCharsets.UTF_8));
        } catch (Exception ex) {
            System.err.println("Could not read " + file + ": " + ex.getMessage());
        }
        return fallback;
    }

    static void write(Path file, Object value) {
        try {
            Files.createDirectories(file.toAbsolutePath().getParent());
            Path parent = file.toAbsolutePath().getParent();
            Path tmp = Files.createTempFile(parent, file.getFileName().toString() + ".", ".tmp");
            try {
                Files.writeString(tmp, stringify(value), StandardCharsets.UTF_8);
                try {
                    Files.move(tmp, file, java.nio.file.StandardCopyOption.REPLACE_EXISTING,
                            java.nio.file.StandardCopyOption.ATOMIC_MOVE);
                } catch (java.nio.file.AtomicMoveNotSupportedException ex) {
                    Files.move(tmp, file, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                }
            } finally {
                Files.deleteIfExists(tmp);
            }
        } catch (IOException ex) {
            throw new IllegalStateException("Could not save " + file + ": " + ex.getMessage(), ex);
        }
    }

    static String stringify(Object value) {
        StringBuilder out = new StringBuilder(512);
        append(out, value, 0);
        return out.toString();
    }

    private static void append(StringBuilder out, Object value, int depth) {
        if (value == null) { out.append("null"); return; }
        if (value instanceof String text) { quote(out, text); return; }
        if (value instanceof Number number) {
            if ((number instanceof Double d && !Double.isFinite(d))
                    || (number instanceof Float f && !Float.isFinite(f)))
                throw new IllegalArgumentException("JSON cannot represent non-finite numbers");
            out.append(number);
            return;
        }
        if (value instanceof Boolean) { out.append(value); return; }
        if (value instanceof Map<?, ?> map) {
            out.append('{');
            boolean first = true;
            for (Map.Entry<?, ?> entry : map.entrySet()) {
                if (!first) out.append(',');
                newline(out, depth + 1);
                quote(out, String.valueOf(entry.getKey()));
                out.append(": ");
                append(out, entry.getValue(), depth + 1);
                first = false;
            }
            if (!map.isEmpty()) newline(out, depth);
            out.append('}');
            return;
        }
        if (value instanceof Collection<?> values) {
            out.append('[');
            boolean first = true;
            for (Object element : values) {
                if (!first) out.append(',');
                newline(out, depth + 1);
                append(out, element, depth + 1);
                first = false;
            }
            if (!values.isEmpty()) newline(out, depth);
            out.append(']');
            return;
        }
        if (value.getClass().isArray()) {
            List<Object> values = new ArrayList<>();
            int length = java.lang.reflect.Array.getLength(value);
            for (int i = 0; i < length; i++) values.add(java.lang.reflect.Array.get(value, i));
            append(out, values, depth);
            return;
        }
        quote(out, value.toString());
    }

    private static void newline(StringBuilder out, int depth) {
        out.append('\n').append("  ".repeat(Math.max(0, depth)));
    }

    private static void quote(StringBuilder out, String text) {
        out.append('"');
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            switch (c) {
                case '"' -> out.append("\\\"");
                case '\\' -> out.append("\\\\");
                case '\b' -> out.append("\\b");
                case '\f' -> out.append("\\f");
                case '\n' -> out.append("\\n");
                case '\r' -> out.append("\\r");
                case '\t' -> out.append("\\t");
                default -> {
                    if (c < 0x20) out.append(String.format("\\u%04x", (int) c));
                    else out.append(c);
                }
            }
        }
        out.append('"');
    }

    private static final class Parser {
        private final String source;
        private int pos;
        Parser(String source) { this.source = source == null ? "" : source; }
        boolean end() { return pos >= source.length(); }
        void space() {
            while (!end()) {
                char c = source.charAt(pos);
                if (c == ' ' || c == '\t' || c == '\r' || c == '\n') pos++;
                else break;
            }
        }

        Object value() {
            space();
            if (end()) throw error("Expected value");
            char c = source.charAt(pos);
            return switch (c) {
                case '{' -> objectValue();
                case '[' -> arrayValue();
                case '"' -> stringValue();
                case 't' -> literal("true", Boolean.TRUE);
                case 'f' -> literal("false", Boolean.FALSE);
                case 'n' -> literal("null", null);
                default -> numberValue();
            };
        }

        private Map<String, Object> objectValue() {
            pos++;
            Map<String, Object> result = new LinkedHashMap<>();
            space();
            if (take('}')) return result;
            while (true) {
                space();
                if (end() || source.charAt(pos) != '"') throw error("Expected object key");
                String key = stringValue();
                space();
                if (!take(':')) throw error("Expected ':'");
                result.put(key, value());
                space();
                if (take('}')) return result;
                if (!take(',')) throw error("Expected ',' or '}'");
            }
        }

        private List<Object> arrayValue() {
            pos++;
            List<Object> result = new ArrayList<>();
            space();
            if (take(']')) return result;
            while (true) {
                result.add(value());
                space();
                if (take(']')) return result;
                if (!take(',')) throw error("Expected ',' or ']'");
            }
        }

        private String stringValue() {
            pos++;
            StringBuilder result = new StringBuilder();
            while (!end()) {
                char c = source.charAt(pos++);
                if (c == '"') return result.toString();
                if (c < 0x20) throw error("Unescaped control character in string");
                if (c != '\\') { result.append(c); continue; }
                if (end()) throw error("Unfinished escape");
                char escaped = source.charAt(pos++);
                switch (escaped) {
                    case '"', '\\', '/' -> result.append(escaped);
                    case 'b' -> result.append('\b');
                    case 'f' -> result.append('\f');
                    case 'n' -> result.append('\n');
                    case 'r' -> result.append('\r');
                    case 't' -> result.append('\t');
                    case 'u' -> {
                        if (pos + 4 > source.length()) throw error("Short unicode escape");
                        try { result.append((char) Integer.parseInt(source.substring(pos, pos + 4), 16)); }
                        catch (NumberFormatException ex) { throw error("Invalid unicode escape"); }
                        pos += 4;
                    }
                    default -> throw error("Unknown escape");
                }
            }
            throw error("Unclosed string");
        }

        private Object numberValue() {
            int start = pos;
            take('-');
            if (take('0')) {
                if (!end() && isDigit(source.charAt(pos))) throw error("Leading zero in number");
            } else {
                if (end() || source.charAt(pos) < '1' || source.charAt(pos) > '9')
                    throw error("Invalid number");
                while (!end() && isDigit(source.charAt(pos))) pos++;
            }
            if (take('.')) {
                if (end() || !isDigit(source.charAt(pos))) throw error("Missing fraction digits");
                while (!end() && isDigit(source.charAt(pos))) pos++;
            }
            if (take('e') || take('E')) {
                if (!end() && (source.charAt(pos) == '+' || source.charAt(pos) == '-')) pos++;
                if (end() || !isDigit(source.charAt(pos))) throw error("Missing exponent digits");
                while (!end() && isDigit(source.charAt(pos))) pos++;
            }
            String number = source.substring(start, pos);
            try {
                if (!number.contains(".") && !number.contains("e") && !number.contains("E")) return Long.parseLong(number);
                double parsed = Double.parseDouble(number);
                if (!Double.isFinite(parsed)) throw error("Number is outside the supported range");
                return parsed;
            } catch (NumberFormatException ex) { throw error("Invalid number"); }
        }

        private static boolean isDigit(char c) { return c >= '0' && c <= '9'; }

        private Object literal(String text, Object value) {
            if (!source.startsWith(text, pos)) throw error("Invalid token");
            pos += text.length();
            return value;
        }

        private boolean take(char c) {
            if (!end() && source.charAt(pos) == c) { pos++; return true; }
            return false;
        }

        private IllegalArgumentException error(String message) {
            return new IllegalArgumentException(message + " at character " + pos);
        }
    }
}
