package com.inkleaf.notes;

import java.util.Locale;

/**
 * Works out a sum written as text, as read from handwriting: "12.5 x 4 =" gives 50. Plain Java.
 */
final class Sums {
    private final String s;
    private int at;

    private Sums(String s) {
        this.s = s;
    }

    /** The answer, or null when the text is not a sum this can do. */
    static String answer(String text) {
        if (text == null) return null;
        String t = text.trim();
        // Only the last side of an equals sign: "a = 3 + 4 =" asks for 3 + 4.
        while (t.endsWith("=") || t.endsWith("?")) t = t.substring(0, t.length() - 1).trim();
        t = t.substring(t.lastIndexOf('=') + 1);
        // What a reader makes of a hand-drawn times or divide sign.
        t = t.replace('×', '*').replace('÷', '/').replace('−', '-').replace('·', '*')
                .replace("√", "r").replace("π", "p").replace(" ", "");
        t = t.replaceAll("(?<=[0-9)%])[xX](?=[0-9(rp])", "*");
        // A sum has something to do; a lone number or a word is not one.
        if (!t.matches("[0-9.,+\\-*/^%()rp]+") || !t.matches(".*[+\\-*/^%r].*") || !t.matches(".*[0-9p].*")) {
            return null;
        }
        Sums sums = new Sums(t.replace(",", ""));
        try {
            double v = sums.sum();
            if (sums.at != sums.s.length() || Double.isNaN(v) || Double.isInfinite(v)) return null;
            return show(v);
        } catch (IllegalArgumentException notASum) {
            return null;
        }
    }

    static String show(double v) {
        if (v == Math.rint(v) && Math.abs(v) < 1e15) return String.valueOf((long) v);
        String out = String.format(Locale.US, "%.10g", v);
        if (out.contains("e")) return out;
        return out.replaceAll("0+$", "").replaceAll("\\.$", "");
    }

    private boolean take(char c) {
        if (at < s.length() && s.charAt(at) == c) {
            at++;
            return true;
        }
        return false;
    }

    private double sum() {
        double v = product();
        while (true) {
            if (take('+')) v += percentOf(v);
            else if (take('-')) v -= percentOf(v);
            else return v;
        }
    }

    /** "200 + 10%" means a tenth of 200 more, as a calculator takes it. */
    private double percentOf(double whole) {
        int from = at;
        double v = product();
        boolean bare = s.substring(from, at).matches("[0-9.]+%");
        return bare ? whole * v : v;
    }

    private double product() {
        double v = power();
        while (true) {
            if (take('*')) v *= power();
            else if (take('/')) v /= power();
            else if (at < s.length() && (s.charAt(at) == '(' || s.charAt(at) == 'p' || s.charAt(at) == 'r')) v *= power();
            else return v;
        }
    }

    private double power() {
        if (take('-')) return -power();
        if (take('+')) return power();
        double v = thing();
        while (take('%')) v /= 100;
        if (take('^')) v = Math.pow(v, power());
        return v;
    }

    private double thing() {
        if (take('(')) {
            double v = sum();
            if (!take(')')) throw new IllegalArgumentException("open bracket");
            return v;
        }
        if (take('r')) return Math.sqrt(thing());
        if (take('p')) return Math.PI;
        int from = at;
        while (at < s.length() && (Character.isDigit(s.charAt(at)) || s.charAt(at) == '.')) at++;
        if (from == at) throw new IllegalArgumentException("a number was expected");
        return Double.parseDouble(s.substring(from, at));
    }
}
