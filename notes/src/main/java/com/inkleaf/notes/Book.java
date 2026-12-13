package com.inkleaf.notes;

import java.io.File;
import java.io.IOException;
import java.io.PrintWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

/**
 * What a notebook is made of besides its ink: the pages, their paper, bookmarks and outline, and the
 * cover. Kept in book.txt beside ink.txt; a notebook without one is plain ruled paper.
 */
final class Book {
    static final float PAGE_W = 1200, PAGE_H = 1780;
    /** Notebooks made before there were pages to count had five. */
    static final int BEFORE = 5;

    static final class Page {
        /** Empty: the notebook's own template. */
        String template = "";
        boolean mark;
        String outline = "";
        /** A PDF kept in the notebook's folder, and which of its pages lies under this one. */
        String pdf = "";
        int pdfPage;

        Page copy() {
            Page p = new Page();
            p.template = template;
            p.outline = outline;
            p.mark = mark;
            p.pdf = pdf;
            p.pdfPage = pdfPage;
            return p;
        }
    }

    final List<Page> pages = new ArrayList<>();
    String template = "ruled", cover = "";
    int paper = 0xFFFFFFFF;
    /** Where the notebook's files are. */
    File folder;

    static Book blank(int count) {
        Book b = new Book();
        for (int i = 0; i < count; i++) b.pages.add(new Page());
        return b;
    }

    static Book read(File folder) {
        Book made = readFile(folder);
        made.folder = folder;
        return made;
    }

    private static Book readFile(File folder) {
        File f = new File(folder, "book.txt");
        if (!f.exists()) return blank(BEFORE);
        Book b = new Book();
        try {
            for (String line : Files.readAllLines(f.toPath(), StandardCharsets.UTF_8)) {
                int eq = line.indexOf('=');
                if (eq < 0) continue;
                String key = line.substring(0, eq), value = line.substring(eq + 1);
                if (key.equals("template")) b.template = value;
                else if (key.equals("cover")) b.cover = value;
                else if (key.equals("paper")) b.paper = (int) Long.parseLong(value, 16);
                else if (key.equals("page")) {
                    String[] v = value.split("\t", -1);
                    Page p = new Page();
                    p.template = v[0];
                    p.mark = v[1].equals("1");
                    p.pdf = v[2];
                    p.pdfPage = Integer.parseInt(v[3]);
                    p.outline = v[4];
                    b.pages.add(p);
                }
            }
        } catch (IOException | RuntimeException damaged) {
            // Fall back to plain pages; the ink is kept in its own file and is not touched.
            b = blank(BEFORE);
        }
        if (b.pages.isEmpty()) b.pages.add(new Page());
        return b;
    }

    void write(File folder) throws IOException {
        File temp = new File(folder, "book.txt.tmp");
        try (PrintWriter out = new PrintWriter(temp, "UTF-8")) {
            out.println("template=" + template);
            out.println("cover=" + cover);
            out.println("paper=" + Integer.toHexString(paper));
            for (Page p : pages) {
                out.println("page=" + p.template + '\t' + (p.mark ? '1' : '0') + '\t' + p.pdf + '\t' + p.pdfPage
                        + '\t' + p.outline.replace('\t', ' ').replace('\n', ' '));
            }
            if (out.checkError()) throw new IOException("write error");
        }
        if (!temp.renameTo(new File(folder, "book.txt"))) throw new IOException("cannot replace book.txt");
    }

    String templateOf(int page) {
        String own = pages.get(page).template;
        return own.isEmpty() ? template : own;
    }

    // ---- Which page ink is on, and what happens to it when pages move ----

    static int pageOf(Stroke s) {
        float[] b = s.bounds();
        return (int) Math.max(0, (b[1] + b[3]) / 2 / PAGE_H);
    }

    /** The ink after a change of page order: {@code to[old page]} is its new page, or -1 if removed. */
    static List<Stroke> moved(List<Stroke> ink, int[] to) {
        List<Stroke> out = new ArrayList<>();
        for (Stroke s : ink) {
            int from = Math.min(pageOf(s), to.length - 1);
            if (to[from] < 0) continue;
            out.add(to[from] == from ? s : s.moved(1, 0, 0, 0, (to[from] - from) * PAGE_H));
        }
        return out;
    }

    List<Stroke> insert(List<Stroke> ink, int at, Page page) {
        int[] to = new int[pages.size()];
        for (int i = 0; i < to.length; i++) to[i] = i < at ? i : i + 1;
        List<Stroke> out = moved(ink, to);
        pages.add(at, page);
        return out;
    }

    List<Stroke> remove(List<Stroke> ink, int at) {
        int[] to = new int[pages.size()];
        for (int i = 0; i < to.length; i++) to[i] = i < at ? i : i == at ? -1 : i - 1;
        List<Stroke> out = moved(ink, to);
        pages.remove(at);
        if (pages.isEmpty()) pages.add(new Page());
        return out;
    }

    List<Stroke> duplicate(List<Stroke> ink, int at) {
        List<Stroke> copies = new ArrayList<>();
        for (Stroke s : ink) if (pageOf(s) == at) copies.add(s.moved(1, 0, 0, 0, PAGE_H));
        Page page = pages.get(at).copy();
        page.outline = "";
        List<Stroke> out = insert(ink, at + 1, page);
        out.addAll(copies);
        return out;
    }

    List<Stroke> swap(List<Stroke> ink, int a, int b) {
        int[] to = new int[pages.size()];
        for (int i = 0; i < to.length; i++) to[i] = i == a ? b : i == b ? a : i;
        List<Stroke> out = moved(ink, to);
        java.util.Collections.swap(pages, a, b);
        return out;
    }
}
