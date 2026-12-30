package io.github.yg.cursorpack.parser;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Minimal JSON reader for cursorpack.json (pure Java, no Android dependency). */
final class MiniJson {
    private final String s;
    private int p;

    private MiniJson(String s) { this.s = s; }

    @SuppressWarnings("unchecked")
    static Map<String, Object> parseObject(String json) {
        MiniJson j = new MiniJson(json);
        j.skip();
        Object v = j.value();
        if (!(v instanceof Map)) throw new IllegalArgumentException("根节点必须是 JSON 对象");
        return (Map<String, Object>) v;
    }

    private Object value() {
        skip();
        if (p >= s.length()) throw new IllegalArgumentException("JSON 提前结束");
        char c = s.charAt(p);
        if (c == '{') return object();
        if (c == '[') return array();
        if (c == '"') return string();
        if (c == 't' && s.startsWith("true", p)) { p += 4; return Boolean.TRUE; }
        if (c == 'f' && s.startsWith("false", p)) { p += 5; return Boolean.FALSE; }
        if (c == 'n' && s.startsWith("null", p)) { p += 4; return null; }
        return number();
    }

    private Map<String, Object> object() {
        Map<String, Object> m = new LinkedHashMap<>();
        p++; skip();
        if (p < s.length() && s.charAt(p) == '}') { p++; return m; }
        while (true) {
            skip();
            if (p >= s.length() || s.charAt(p) != '"') throw new IllegalArgumentException("需要字符串键 @" + p);
            String k = string();
            skip();
            if (p >= s.length() || s.charAt(p) != ':') throw new IllegalArgumentException("缺少冒号 @" + p);
            p++;
            m.put(k, value());
            skip();
            if (p >= s.length()) throw new IllegalArgumentException("对象未闭合");
            char c = s.charAt(p++);
            if (c == '}') return m;
            if (c != ',') throw new IllegalArgumentException("对象缺少逗号 @" + p);
        }
    }

    private List<Object> array() {
        List<Object> a = new ArrayList<>();
        p++; skip();
        if (p < s.length() && s.charAt(p) == ']') { p++; return a; }
        while (true) {
            a.add(value());
            skip();
            if (p >= s.length()) throw new IllegalArgumentException("数组未闭合");
            char c = s.charAt(p++);
            if (c == ']') return a;
            if (c != ',') throw new IllegalArgumentException("数组缺少逗号 @" + p);
        }
    }

    private String string() {
        StringBuilder b = new StringBuilder();
        p++;
        while (p < s.length()) {
            char c = s.charAt(p++);
            if (c == '"') return b.toString();
            if (c == '\\') {
                if (p >= s.length()) break;
                char e = s.charAt(p++);
                switch (e) {
                    case '"': b.append('"'); break;
                    case '\\': b.append('\\'); break;
                    case '/': b.append('/'); break;
                    case 'b': b.append('\b'); break;
                    case 'f': b.append('\f'); break;
                    case 'n': b.append('\n'); break;
                    case 'r': b.append('\r'); break;
                    case 't': b.append('\t'); break;
                    case 'u':
                        if (p + 4 > s.length()) throw new IllegalArgumentException("非法 unicode 转义");
                        b.append((char) Integer.parseInt(s.substring(p, p + 4), 16));
                        p += 4;
                        break;
                    default: throw new IllegalArgumentException("非法转义: \\" + e);
                }
            } else {
                b.append(c);
            }
        }
        throw new IllegalArgumentException("字符串未闭合");
    }

    private Object number() {
        int start = p;
        while (p < s.length() && "-+0123456789.eE".indexOf(s.charAt(p)) >= 0) p++;
        if (p == start) throw new IllegalArgumentException("非法 JSON 字符 @" + p);
        String t = s.substring(start, p);
        if (t.indexOf('.') < 0 && t.indexOf('e') < 0 && t.indexOf('E') < 0) {
            try { return Long.parseLong(t); } catch (NumberFormatException ignored) {}
        }
        return Double.parseDouble(t);
    }

    private void skip() {
        while (p < s.length() && Character.isWhitespace(s.charAt(p))) p++;
    }
}
