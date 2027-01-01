package tv.wanban.service.market;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Minimal pure-Java JSON reader for the market manifests (C-01 source format v1 / v2).
 *
 * <p>Why not {@code org.json}: manifest parsing must run on background threads and be
 * unit-testable on the JVM without Android stubs. Only the subset the protocol uses is
 * supported: object, array, string (with escapes), integer, decimal, boolean, null.
 * Output types: {@code Map<String,Object>} (insertion ordered), {@code List<Object>},
 * {@code String}, {@code Long}, {@code Double}, {@code Boolean}, {@code null}.
 */
public final class MiniJson {
    public static final class ParseException extends Exception {
        public ParseException(String message) { super(message); }
    }

    private final String text;
    private int pos;
    private int depth;

    private MiniJson(String text) { this.text = text; }

    public static Object parse(String json) throws ParseException {
        if (json == null) throw new ParseException("empty json");
        int start = 0;
        if (!json.isEmpty() && json.charAt(0) == '\uFEFF') start = 1;
        MiniJson reader = new MiniJson(json);
        reader.pos = start;
        reader.skipSpace();
        Object value = reader.value();
        reader.skipSpace();
        if (reader.pos != json.length()) throw reader.error("trailing content");
        return value;
    }

    /** Convenience for the common top-level object case. */
    public static Map<String, Object> parseObject(String json) throws ParseException {
        Object value = parse(json);
        if (!(value instanceof Map)) throw new ParseException("top level is not an object");
        @SuppressWarnings("unchecked") Map<String, Object> map = (Map<String, Object>) value;
        return map;
    }

    private Object value() throws ParseException {
        if (++depth > 64) throw error("nesting too deep");
        try {
            if (pos >= text.length()) throw error("unexpected end");
            char ch = text.charAt(pos);
            switch (ch) {
                case '{': return object();
                case '[': return array();
                case '"': return string();
                case 't': literal("true"); return Boolean.TRUE;
                case 'f': literal("false"); return Boolean.FALSE;
                case 'n': literal("null"); return null;
                default: return number();
            }
        } finally {
            depth--;
        }
    }

    private Map<String, Object> object() throws ParseException {
        Map<String, Object> out = new LinkedHashMap<String, Object>();
        pos++; // {
        skipSpace();
        if (peek('}')) { pos++; return out; }
        while (true) {
            skipSpace();
            if (!peek('"')) throw error("object key must be a string");
            String key = string();
            skipSpace();
            expect(':');
            skipSpace();
            out.put(key, value());
            skipSpace();
            if (peek(',')) { pos++; continue; }
            expect('}');
            return out;
        }
    }

    private List<Object> array() throws ParseException {
        List<Object> out = new ArrayList<Object>();
        pos++; // [
        skipSpace();
        if (peek(']')) { pos++; return out; }
        while (true) {
            skipSpace();
            out.add(value());
            skipSpace();
            if (peek(',')) { pos++; continue; }
            expect(']');
            return out;
        }
    }

    private String string() throws ParseException {
        expect('"');
        StringBuilder out = new StringBuilder();
        while (pos < text.length()) {
            char ch = text.charAt(pos++);
            if (ch == '"') return out.toString();
            if (ch == '\\') {
                if (pos >= text.length()) throw error("unterminated escape");
                char esc = text.charAt(pos++);
                switch (esc) {
                    case '"': out.append('"'); break;
                    case '\\': out.append('\\'); break;
                    case '/': out.append('/'); break;
                    case 'b': out.append('\b'); break;
                    case 'f': out.append('\f'); break;
                    case 'n': out.append('\n'); break;
                    case 'r': out.append('\r'); break;
                    case 't': out.append('\t'); break;
                    case 'u':
                        if (pos + 4 > text.length()) throw error("bad unicode escape");
                        try {
                            out.append((char) Integer.parseInt(text.substring(pos, pos + 4), 16));
                        } catch (NumberFormatException bad) {
                            throw error("bad unicode escape");
                        }
                        pos += 4;
                        break;
                    default: throw error("unknown escape \\" + esc);
                }
            } else if (ch < 0x20) {
                throw error("control character in string");
            } else {
                out.append(ch);
            }
        }
        throw error("unterminated string");
    }

    private Object number() throws ParseException {
        int start = pos;
        if (peek('-')) pos++;
        int digits = pos;
        while (pos < text.length() && Character.isDigit(text.charAt(pos))) pos++;
        if (pos == digits) throw error("unexpected character");
        boolean decimal = false;
        if (peek('.')) {
            decimal = true;
            pos++;
            int frac = pos;
            while (pos < text.length() && Character.isDigit(text.charAt(pos))) pos++;
            if (pos == frac) throw error("bad number");
        }
        if (peek('e') || peek('E')) {
            decimal = true;
            pos++;
            if (peek('+') || peek('-')) pos++;
            int exp = pos;
            while (pos < text.length() && Character.isDigit(text.charAt(pos))) pos++;
            if (pos == exp) throw error("bad number");
        }
        String raw = text.substring(start, pos);
        try {
            if (!decimal) return Long.valueOf(raw);
            return Double.valueOf(raw);
        } catch (NumberFormatException bad) {
            throw error("bad number " + raw);
        }
    }

    private void literal(String word) throws ParseException {
        if (!text.startsWith(word, pos)) throw error("unexpected token");
        pos += word.length();
    }

    private void skipSpace() {
        while (pos < text.length()) {
            char ch = text.charAt(pos);
            if (ch == ' ' || ch == '\t' || ch == '\n' || ch == '\r') pos++;
            else break;
        }
    }

    private boolean peek(char ch) { return pos < text.length() && text.charAt(pos) == ch; }

    private void expect(char ch) throws ParseException {
        if (!peek(ch)) throw error("expected '" + ch + "'");
        pos++;
    }

    private ParseException error(String message) {
        return new ParseException(message + " at offset " + pos);
    }

    /** Serialize JSON values for offline snapshots, preserving structured input declarations. */
    public static String stringify(Object value) {
        if (value == null) return "null";
        if (value instanceof String) {
            StringBuilder out = new StringBuilder("\"");
            for (char ch : ((String) value).toCharArray()) {
                switch (ch) {
                    case '"': out.append("\\\""); break;
                    case '\\': out.append("\\\\"); break;
                    case '\n': out.append("\\n"); break;
                    case '\r': out.append("\\r"); break;
                    case '\t': out.append("\\t"); break;
                    default:
                        if (ch < 32) out.append(String.format(java.util.Locale.US, "\\u%04x", (int) ch));
                        else out.append(ch);
                }
            }
            return out.append('"').toString();
        }
        if (value instanceof Boolean || value instanceof Number) return value.toString();
        StringBuilder out = new StringBuilder(value instanceof Map ? "{" : "[");
        boolean first = true;
        if (value instanceof Map) {
            for (Map.Entry<?, ?> e : ((Map<?, ?>) value).entrySet()) {
                if (!first) out.append(','); first = false;
                out.append(stringify(e.getKey().toString())).append(':').append(stringify(e.getValue()));
            }
            return out.append('}').toString();
        }
        if (value instanceof Iterable) {
            for (Object item : (Iterable<?>) value) {
                if (!first) out.append(','); first = false; out.append(stringify(item));
            }
            return out.append(']').toString();
        }
        throw new IllegalArgumentException("Not a JSON value");
    }

    /* ---------------- typed helpers used by manifest readers ---------------- */

    public static String str(Map<String, Object> map, String key, String fallback) {
        Object value = map == null ? null : map.get(key);
        return value instanceof String ? (String) value : fallback;
    }

    public static int integer(Map<String, Object> map, String key, int fallback) {
        Object value = map == null ? null : map.get(key);
        if (value instanceof Number) return ((Number) value).intValue();
        return fallback;
    }

    public static long number(Map<String, Object> map, String key, long fallback) {
        Object value = map == null ? null : map.get(key);
        if (value instanceof Number) return ((Number) value).longValue();
        return fallback;
    }

    public static boolean bool(Map<String, Object> map, String key, boolean fallback) {
        Object value = map == null ? null : map.get(key);
        return value instanceof Boolean ? (Boolean) value : fallback;
    }

    @SuppressWarnings("unchecked")
    public static Map<String, Object> obj(Map<String, Object> map, String key) {
        Object value = map == null ? null : map.get(key);
        return value instanceof Map ? (Map<String, Object>) value : null;
    }

    @SuppressWarnings("unchecked")
    public static List<Object> list(Map<String, Object> map, String key) {
        Object value = map == null ? null : map.get(key);
        return value instanceof List ? (List<Object>) value : null;
    }

    public static List<String> strings(List<Object> raw) {
        List<String> out = new ArrayList<String>();
        if (raw == null) return out;
        for (Object item : raw) if (item instanceof String) out.add((String) item);
        return out;
    }
}
