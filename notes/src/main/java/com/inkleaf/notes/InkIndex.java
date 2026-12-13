package com.inkleaf.notes;

import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.PrintWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

/**
 * What was read from a notebook's handwriting, one line of writing per entry, so that search need not
 * read it again. Kept in files/index/, outside the notebooks. Plain Java, so it can be tested.
 */
final class InkIndex {
    private InkIndex() {
    }

    static final class Entry {
        final int page;
        /** Where the line starts, down the notebook. */
        final float top;
        /** Tells whether the writing has changed since it was read. */
        final String key;
        final String text;

        Entry(int page, float top, String key, String text) {
            this.page = page;
            this.top = top;
            this.key = key;
            this.text = text.replace('\t', ' ').replace('\n', ' ').replace('\r', ' ');
        }
    }

    /** The handwriting of a notebook as lines, page by page. */
    static List<List<Stroke>> linesOf(List<Stroke> ink, float rule) {
        List<List<Stroke>> pages = new ArrayList<>(), out = new ArrayList<>();
        for (Stroke s : ink) {
            if (!s.writing() || s.size() == 0) continue;
            int page = Book.pageOf(s);
            while (pages.size() <= page) pages.add(new ArrayList<>());
            pages.get(page).add(s);
        }
        for (List<Stroke> page : pages) out.addAll(Tidy.inLines(page, rule));
        return out;
    }

    static float top(List<Stroke> line) {
        float top = Float.MAX_VALUE;
        for (Stroke s : line) top = Math.min(top, s.bounds()[1]);
        return top;
    }

    static String key(List<Stroke> line) {
        long h = 1125899906842597L;
        for (Stroke s : line) {
            h = 31 * h + s.size();
            for (int i = 0; i < s.size(); i++) {
                h = 31 * h + Float.floatToIntBits(s.x(i));
                h = 31 * h + Float.floatToIntBits(s.y(i));
            }
        }
        return Long.toHexString(h);
    }

    static void write(File file, List<Entry> entries) throws IOException {
        File dir = file.getParentFile();
        if (dir != null) dir.mkdirs();
        File part = new File(file.getPath() + ".part");
        try (PrintWriter out = new PrintWriter(part, "UTF-8")) {
            out.println("inkread 1");
            for (Entry e : entries) out.println(e.page + "\t" + e.top + "\t" + e.key + "\t" + e.text);
            if (out.checkError()) throw new IOException("cannot write the index");
        }
        file.delete();
        if (!part.renameTo(file)) throw new IOException("cannot replace the index");
    }

    /** Whether what is written says these words, however the reader spaced them. */
    static boolean says(String text, String words) {
        String t = text.toLowerCase(), w = words.toLowerCase();
        return t.contains(w) || t.replace(" ", "").contains(w.replace(" ", ""));
    }

    static List<Entry> read(File file) {
        List<Entry> out = new ArrayList<>();
        if (!file.isFile()) return out;
        try (BufferedReader in = Files.newBufferedReader(file.toPath(), StandardCharsets.UTF_8)) {
            if (!"inkread 1".equals(in.readLine())) return out;
            for (String line = in.readLine(); line != null; line = in.readLine()) {
                String[] p = line.split("\t", 4);
                if (p.length == 4) out.add(new Entry(Integer.parseInt(p[0]), Float.parseFloat(p[1]), p[2], p[3]));
            }
        } catch (IOException | NumberFormatException damaged) {
            // Read again from the ink.
            out.clear();
        }
        return out;
    }
}
