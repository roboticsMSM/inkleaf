package com.inkleaf.notes;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/** Cuts a long line into pieces small enough for the online translator, at the best place there is. */
final class Chunks {
    private Chunks() {
    }

    /** Pieces of at most {@code most} bytes (as UTF-8): after a sentence if possible, else between words. */
    static List<String> split(String line, int most) {
        List<String> out = new ArrayList<>();
        String rest = line.trim();
        while (bytes(rest) > most) {
            int fits = 0, size = 0;
            while (fits < rest.length()) {
                int point = rest.codePointAt(fits);
                int more = bytes(new String(Character.toChars(point)));
                if (size + more > most) break;
                size += more;
                fits += Character.charCount(point);
            }
            int cut = sentenceEnd(rest, fits);
            if (cut <= 0) cut = rest.lastIndexOf(' ', fits);
            if (cut <= 0) cut = fits;
            out.add(rest.substring(0, cut).trim());
            rest = rest.substring(cut).trim();
        }
        if (!rest.isEmpty()) out.add(rest);
        return out;
    }

    private static int sentenceEnd(String s, int before) {
        for (int i = Math.min(before, s.length()) - 1; i > 0; i--) {
            char c = s.charAt(i);
            if (c == '。' || (c == '.' || c == '!' || c == '?') && (i + 1 == s.length() || s.charAt(i + 1) == ' ')) {
                return i + 1;
            }
        }
        return -1;
    }

    private static int bytes(String s) {
        return s.getBytes(StandardCharsets.UTF_8).length;
    }
}
