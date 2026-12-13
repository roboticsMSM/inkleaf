package com.inkleaf.notes;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Just enough JSON for notebook files, with no Android in it so the PC tests can run it: objects are
 * maps, arrays are lists, numbers are doubles.
 */
final class Json {
    private final String s;
    private int at;

    private Json(String s) {
        this.s = s;
    }

    static Object parse(String text) {
        Json j = new Json(text.startsWith("﻿") ? text.substring(1) : text);
        Object out = j.value(0);
        j.space();
        if (j.at < j.s.length()) throw j.bad("something after the end");
        return out;
    }

    private IllegalArgumentException bad(String why) {
        int line = 1;
        for (int i = 0; i < at && i < s.length(); i++) if (s.charAt(i) == '\n') line++;
        return new IllegalArgumentException("line " + line + ": " + why);
    }

    private void space() {
        while (at < s.length() && " \t\r\n".indexOf(s.charAt(at)) >= 0) at++;
    }

    private char peek() {
        space();
        if (at >= s.length()) throw bad("ends too soon");
        return s.charAt(at);
    }

    private Object value(int depth) {
        if (depth > 40) throw bad("nested too deeply");
        char c = peek();
        if (c == '{') {
            at++;
            Map<String, Object> map = new LinkedHashMap<>();
            while (peek() != '}') {
                if (peek() != '"') throw bad("a name in quotes was expected");
                String key = string();
                if (peek() != ':') throw bad("':' was expected");
                at++;
                map.put(key, value(depth + 1));
                if (peek() == ',') at++;
                else if (peek() != '}') throw bad("',' or '}' was expected");
            }
            at++;
            return map;
        }
        if (c == '[') {
            at++;
            List<Object> list = new ArrayList<>();
            while (peek() != ']') {
                list.add(value(depth + 1));
                if (peek() == ',') at++;
                else if (peek() != ']') throw bad("',' or ']' was expected");
            }
            at++;
            return list;
        }
        if (c == '"') return string();
        if (s.startsWith("true", at)) {
            at += 4;
            return Boolean.TRUE;
        }
        if (s.startsWith("false", at)) {
            at += 5;
            return Boolean.FALSE;
        }
        if (s.startsWith("null", at)) {
            at += 4;
            return null;
        }
        int from = at;
        while (at < s.length() && "+-0123456789.eE".indexOf(s.charAt(at)) >= 0) at++;
        try {
            return Double.valueOf(s.substring(from, at));
        } catch (NumberFormatException ex) {
            throw bad("not a value");
        }
    }

    private String string() {
        StringBuilder out = new StringBuilder();
        at++;
        while (true) {
            if (at >= s.length()) throw bad("a quote is not closed");
            char c = s.charAt(at++);
            if (c == '"') return out.toString();
            if (c != '\\') {
                out.append(c);
                continue;
            }
            if (at >= s.length()) throw bad("a quote is not closed");
            char e = s.charAt(at++);
            if (e == 'n') out.append('\n');
            else if (e == 't') out.append('\t');
            else if (e == 'r') out.append('\r');
            else if (e == 'b') out.append('\b');
            else if (e == 'f') out.append('\f');
            else if (e == 'u' && at + 4 <= s.length()) {
                out.append((char) Integer.parseInt(s.substring(at, at + 4), 16));
                at += 4;
            } else out.append(e);
        }
    }

    static String write(Object value) {
        StringBuilder out = new StringBuilder();
        write(out, value, 0);
        return out.toString();
    }

    private static void write(StringBuilder out, Object v, int depth) {
        if (v instanceof Map) {
            out.append('{');
            boolean first = true;
            for (Map.Entry<?, ?> e : ((Map<?, ?>) v).entrySet()) {
                out.append(first ? "\n" : ",\n");
                first = false;
                indent(out, depth + 1);
                quote(out, String.valueOf(e.getKey()));
                out.append(": ");
                write(out, e.getValue(), depth + 1);
            }
            if (!first) {
                out.append('\n');
                indent(out, depth);
            }
            out.append('}');
        } else if (v instanceof List) {
            out.append('[');
            boolean first = true;
            for (Object o : (List<?>) v) {
                out.append(first ? "\n" : ",\n");
                first = false;
                indent(out, depth + 1);
                write(out, o, depth + 1);
            }
            if (!first) {
                out.append('\n');
                indent(out, depth);
            }
            out.append(']');
        } else if (v instanceof String) {
            quote(out, (String) v);
        } else if (v instanceof Number) {
            double d = ((Number) v).doubleValue();
            if (d == Math.rint(d) && Math.abs(d) < 1e15) out.append((long) d);
            else out.append(d);
        } else {
            out.append(v);
        }
    }

    private static void indent(StringBuilder out, int depth) {
        for (int i = 0; i < depth; i++) out.append("  ");
    }

    private static void quote(StringBuilder out, String s) {
        out.append('"');
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '"' || c == '\\') out.append('\\').append(c);
            else if (c == '\n') out.append("\\n");
            else if (c == '\t') out.append("\\t");
            else if (c < 0x20) out.append(String.format("\\u%04x", (int) c));
            else out.append(c);
        }
        out.append('"');
    }
}
