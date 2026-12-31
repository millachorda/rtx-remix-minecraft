package rtxinstaller;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Reads and writes JSON as maps, lists, strings, numbers and booleans, keeping key order and number text. */
final class Json {
    private final String text;
    private int at;

    private Json(String text) {
        this.text = text;
    }

    /** A number kept exactly as written, so a rewritten file does not change it. */
    static final class Num {
        final String text;

        Num(String text) {
            this.text = text;
        }
    }

    static Object parse(String text) {
        Json json = new Json(text.startsWith("\uFEFF") ? text.substring(1) : text);
        Object value = json.value();
        json.space();
        if (json.at != json.text.length()) throw json.error();
        return value;
    }

    @SuppressWarnings("unchecked")
    static Map<String, Object> object(Object value) {
        return (Map<String, Object>) value;
    }

    @SuppressWarnings("unchecked")
    static List<Object> list(Object value) {
        return (List<Object>) value;
    }

    private IllegalArgumentException error() {
        return new IllegalArgumentException(Tr.t("JSON no válido en la posición %s", "Invalid JSON at position %s", at));
    }

    private void space() {
        while (at < text.length() && " \t\r\n".indexOf(text.charAt(at)) >= 0) at++;
    }

    private boolean take(char c) {
        space();
        if (at < text.length() && text.charAt(at) == c) {
            at++;
            return true;
        }
        return false;
    }

    private void need(char c) {
        if (!take(c)) throw error();
    }

    private Object value() {
        space();
        if (at >= text.length()) throw error();
        char c = text.charAt(at);
        if (c == '{') {
            at++;
            Map<String, Object> map = new LinkedHashMap<>();
            if (take('}')) return map;
            do {
                space();
                String key = string();
                need(':');
                map.put(key, value());
            } while (take(','));
            need('}');
            return map;
        }
        if (c == '[') {
            at++;
            List<Object> list = new ArrayList<>();
            if (take(']')) return list;
            do list.add(value()); while (take(','));
            need(']');
            return list;
        }
        if (c == '"') return string();
        int start = at;
        while (at < text.length() && ",]} \t\r\n".indexOf(text.charAt(at)) < 0) at++;
        String word = text.substring(start, at);
        if (word.equals("true")) return Boolean.TRUE;
        if (word.equals("false")) return Boolean.FALSE;
        if (word.equals("null")) return null;
        if (!word.matches("-?\\d+(\\.\\d+)?([eE][+-]?\\d+)?")) throw error();
        return new Num(word);
    }

    private String string() {
        if (at >= text.length() || text.charAt(at++) != '"') throw error();
        StringBuilder out = new StringBuilder();
        while (at < text.length()) {
            char c = text.charAt(at++);
            if (c == '"') return out.toString();
            if (c != '\\') {
                out.append(c);
                continue;
            }
            if (at >= text.length()) break;
            char e = text.charAt(at++);
            int simple = "\"\\/bfnrt".indexOf(e);
            if (simple >= 0) {
                out.append("\"\\/\b\f\n\r\t".charAt(simple));
            } else if (e == 'u' && at + 4 <= text.length()) {
                out.append((char) Integer.parseInt(text.substring(at, at + 4), 16));
                at += 4;
            } else {
                throw error();
            }
        }
        throw error();
    }

    static String write(Object value) {
        StringBuilder out = new StringBuilder();
        write(value, out, "\n");
        return out.append('\n').toString();
    }

    private static void write(Object value, StringBuilder out, String indent) {
        String inner = indent + "  ";
        String comma = "";
        if (value instanceof Map) {
            out.append('{');
            for (Map.Entry<String, Object> entry : object(value).entrySet()) {
                out.append(comma).append(inner);
                quote(entry.getKey(), out);
                out.append(": ");
                write(entry.getValue(), out, inner);
                comma = ",";
            }
            out.append(comma.isEmpty() ? "" : indent).append('}');
        } else if (value instanceof List) {
            out.append('[');
            for (Object item : list(value)) {
                out.append(comma).append(inner);
                write(item, out, inner);
                comma = ",";
            }
            out.append(comma.isEmpty() ? "" : indent).append(']');
        } else if (value instanceof String) {
            quote((String) value, out);
        } else {
            out.append(value instanceof Num ? ((Num) value).text : String.valueOf(value));
        }
    }

    private static void quote(String value, StringBuilder out) {
        out.append('"');
        for (char c : value.toCharArray()) {
            if (c == '"' || c == '\\') out.append('\\').append(c);
            else if (c < 0x20) out.append(String.format("\\u%04x", (int) c));
            else out.append(c);
        }
        out.append('"');
    }
}
