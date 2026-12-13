package com.inkleaf.notes;

/** What a text box holds, as packed into a stroke's payload. */
final class TextBox {
    static final int PLAIN = 0, BULLETS = 1, NUMBERS = 2, LETTERS = 3;

    float width = 600, size = 36;
    boolean bold, italic, underline;
    int align, list, indent;
    /** The sticky note's colour, or 0 for none. */
    int back;
    String text = "";

    String pack() {
        return width + "\t" + size + "\t" + (bold ? 1 : 0) + (italic ? 1 : 0) + (underline ? 1 : 0) + "\t" + align
                + "\t" + list + "\t" + indent + "\t" + back + "\t" + text;
    }

    static TextBox unpack(String payload) {
        TextBox t = new TextBox();
        String[] v = payload.split("\t", 8);
        if (v.length < 8) {
            t.text = payload;
            return t;
        }
        t.width = Float.parseFloat(v[0]);
        t.size = Float.parseFloat(v[1]);
        t.bold = v[2].charAt(0) == '1';
        t.italic = v[2].charAt(1) == '1';
        t.underline = v[2].charAt(2) == '1';
        t.align = Integer.parseInt(v[3]);
        t.list = Integer.parseInt(v[4]);
        t.indent = Integer.parseInt(v[5]);
        t.back = Integer.parseInt(v[6]);
        t.text = v[7];
        return t;
    }

    /** The words with their bullets, numbers or letters put in front of each line. */
    String shown() {
        if (list == PLAIN) return text;
        StringBuilder out = new StringBuilder();
        int n = 0;
        for (String line : text.split("\n", -1)) {
            if (out.length() > 0) out.append('\n');
            if (line.trim().isEmpty()) continue;
            if (list == BULLETS) out.append("•  ");
            else if (list == NUMBERS) out.append(++n).append(".  ");
            else out.append((char) ('a' + n++ % 26)).append(")  ");
            out.append(line);
        }
        return out.toString();
    }
}
