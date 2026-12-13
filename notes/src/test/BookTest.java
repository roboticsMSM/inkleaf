package com.inkleaf.notes;

import java.io.File;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

public final class BookTest {
    private static int failed;

    private static void check(boolean ok, String what) {
        System.out.println((ok ? "pass  " : "FAIL  ") + what);
        if (!ok) failed++;
    }

    private static Stroke at(int page, float y) {
        Stroke s = new Stroke();
        s.add(100, page * Book.PAGE_H + y, 0.5f);
        s.add(140, page * Book.PAGE_H + y + 10, 0.5f);
        return s;
    }

    private static String pages(List<Stroke> ink) {
        StringBuilder b = new StringBuilder();
        for (Stroke s : ink) b.append(Book.pageOf(s));
        return b.toString();
    }

    public static void main(String[] args) throws Exception {
        // Words and picture names survive being written to a line and read back, whatever their length.
        for (String words : new String[]{"a", "ab", "abc", "abcd", "two words\nsecond \u00e9 line", "img1.png"}) {
            for (int tool : new int[]{Stroke.TEXT, Stroke.IMAGE}) {
                Stroke out = new Stroke();
                out.tool = tool;
                out.payload = words;
                out.add(10, 20, 0);
                out.add(30, 40, 0);
                Stroke back = Stroke.fromLine(out.toLine(), 2);
                check(back.payload.equals(words) && back.size() == 2 && back.x(1) == 30, "payload kept: " + words);
            }
        }
        List<Stroke> ink = new ArrayList<>();
        ink.add(at(0, 50));
        ink.add(at(1, 900));
        ink.add(at(2, 1700));
        Book b = Book.blank(3);
        check(pages(b.insert(ink, 1, new Book.Page())).equals("023") && b.pages.size() == 4, "a new page pushes later ink down");
        b = Book.blank(3);
        check(pages(b.remove(ink, 1)).equals("01") && b.pages.size() == 2, "removing a page removes its ink");
        b = Book.blank(3);
        List<Stroke> twice = b.duplicate(ink, 1);
        check(pages(twice).equals("0132") && b.pages.size() == 4, "duplicating a page copies its ink");
        b = Book.blank(3);
        check(pages(b.swap(ink, 0, 2)).equals("210"), "swapping pages swaps their ink");

        b = Book.blank(3);
        History h = new History();
        h.strokes.addAll(ink);
        h.commitPages(b.remove(h.strokes, 1), () -> { }, () -> { });
        check(pages(h.strokes).equals("01") && h.undo() && pages(h.strokes).equals("012") && h.redo()
                && pages(h.strokes).equals("01"), "a page change is undone and redone");

        File folder = Files.createTempDirectory("book").toFile();
        check(Book.read(folder).pages.size() == 5, "an old notebook has five ruled pages");
        b = Book.blank(2);
        b.template = "cornell";
        b.paper = 0xFFFFF8E8;
        b.cover = "hearts:2";
        b.pages.get(1).mark = true;
        b.pages.get(1).outline = "Chapter one";
        b.pages.get(1).pdf = "a.pdf";
        b.pages.get(1).pdfPage = 7;
        b.write(folder);
        Book r = Book.read(folder);
        check(r.template.equals("cornell") && r.paper == 0xFFFFF8E8 && r.cover.equals("hearts:2") && r.pages.size() == 2
                && r.pages.get(1).mark && r.pages.get(1).outline.equals("Chapter one") && r.pages.get(1).pdf.equals("a.pdf")
                && r.pages.get(1).pdfPage == 7, "book.txt round trip");

        Stroke text = new Stroke();
        text.tool = Stroke.TEXT;
        text.payload = "Hello\nworld é";
        text.add(10, 10, 0);
        text.add(300, 90, 0);
        Stroke back = Stroke.fromLine(text.toLine(), 2);
        check(back.tool == Stroke.TEXT && back.payload.equals(text.payload) && back.size() == 2, "a text box round trip");
        text.payload = "";
        check(Stroke.fromLine(text.toLine(), 2).payload.isEmpty(), "an empty payload survives");
        System.out.println(failed == 0 ? "ALL PASSED" : failed + " FAILED");
        System.exit(failed == 0 ? 0 : 1);
    }
}
