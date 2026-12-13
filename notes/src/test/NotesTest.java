package com.inkleaf.notes;

import java.io.File;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public final class NotesTest {
    private static int failures;

    private static void check(boolean ok, String what) {
        System.out.println((ok ? "pass  " : "FAIL  ") + what);
        if (!ok) failures++;
    }

    private static Stroke line(float x0, float y0, float x1, float y1) {
        Stroke s = new Stroke();
        s.add(x0, y0, 1);
        s.add(x1, y1, 1);
        return s;
    }

    private static void claude() {
        Claude.Model sonnet = Claude.model(null);
        check(sonnet.id.equals("claude-sonnet-5-5"), "Sonnet is the model at first");
        check(Math.abs(Claude.dollars(sonnet, 1_000_000, 100_000) - 3.0) < 1e-9, "Sonnet's price");
        check(Math.abs(Claude.dollars(Claude.model("claude-opus-5-5"), 1000, 1000) - 0.024) < 1e-9, "Opus's price");
        check(Claude.model("claude-haiku-5-5-20261001").name.startsWith("Haiku"), "a dated id is the same model");
        check(Claude.spent("2026-12", 0.5, "2026-12") == 0.5 && Claude.spent("2026-11", 0.5, "2026-12") == 0,
                "the total starts again with the month");
        check(Claude.money(0.022).equals("2.2 US cents") && Claude.money(1.5).equals("$1.50")
                && Claude.money(0.0001).equals("under 1 US cent"), "money is written plainly");
        double guess = Claude.guess(sonnet, 1060, 1573);
        check(guess > 0.01 && guess < 0.03, "a page costs a few cents: " + guess);
        check(Claude.TASKS.length == 6 && !Claude.prompt(5).isEmpty(), "every task has its words");
        check(Office.of("Notes.DOCX") != null && Office.of("a.pptx") != null && Office.of("a.pdf") == null,
                "Office files are known by their ending");
    }

    public static void main(String[] args) throws Exception {
        claude();
        Library library = new Library(Files.createTempDirectory("inkleaf").toFile());
        Library.Item book = library.create("Geography");
        check(library.list(Library.Shelf.ALL).size() == 1 && book.name.equals("Geography"), "a new notebook is listed");

        List<Stroke> strokes = new ArrayList<>();
        Stroke s = new Stroke();
        s.color = 0xFFB3261E;
        s.weight = 1.6f;
        for (int i = 0; i < 30; i++) s.add(100 + i * 6, 300 + i, 1);
        strokes.add(s);
        Library.writeInk(book.ink(), strokes);
        Stroke back = Library.readInk(book.ink()).get(0);
        check(back.color == s.color && back.weight == s.weight && back.size() == 30, "colour and thickness are saved");

        Stroke tidy = Tidy.tidy(strokes, 64).get(0);
        check(tidy.color == s.color && tidy.weight == s.weight && tidy.tidied, "Tidy keeps colour and thickness");

        List<Stroke> real = new ArrayList<>();
        for (String line : new File("notes/src/test/fixtures/printed_sloped.txt").exists() ? Files.readAllLines(new File("notes/src/test/fixtures/printed_sloped.txt").toPath()) : new ArrayList<String>()) {
            String[] p = line.split(" ", 2);
            real.add(Stroke.fromLine(p[0] + " " + Stroke.NAVY + " 1.0 " + p[1], 1));
        }
        check(real.isEmpty() || Tidy.lineCount(real, 64) == 1 && Tidy.wordCount(real, 64) == 4, "printed writing sample (not published): one line, four words");

        List<Stroke> apart = new ArrayList<>();
        for (float y : new float[]{192, 290, 1850}) apart.add(line(200, y, 600, y));
        List<Stroke> evened = Tidy.tidy(apart, 64);
        float first = evened.get(0).bounds()[1], second = evened.get(1).bounds()[1], third = evened.get(2).bounds()[1];
        check(second - first <= 128 && Math.abs(third - 1850) <= 192, "one big gap is not copied onto close lines");

        List<Stroke> pair = new ArrayList<>();
        pair.add(line(200, 320, 600, 320));
        pair.add(line(200, 448, 600, 448));
        List<Stroke> kept = Tidy.tidy(pair, 64);
        check(Math.abs(kept.get(0).bounds()[1] - 320) <= 64 && Math.abs(kept.get(1).bounds()[1] - 448) <= 64,
                "two normally spaced lines stay where they are");

        Stroke long1 = line(100, 100, 500, 100);
        long1.color = 0xFF2E7D32;
        long1.tidied = true;
        List<Stroke> halves = long1.erase(300, 60, 300, 140, 20);
        check(halves != null && halves.size() == 2 && halves.get(0).color == 0xFF2E7D32 && halves.get(1).tidied,
                "rubbing the middle of a line leaves two pieces in the same ink");
        check(halves.get(0).bounds()[2] < 281 && halves.get(0).bounds()[2] > 275 && halves.get(1).bounds()[0] > 319
                && halves.get(1).bounds()[0] < 325, "the gap is the width of the eraser, even between far-apart points");
        check(long1.erase(300, 200, 400, 200, 20) == null, "a stroke the eraser misses is left alone");
        check(line(100, 100, 110, 100).erase(105, 100, 105, 100, 40).isEmpty(), "a short stroke is removed entirely");

        File old = new File(book.file, "old.txt");
        Files.write(old.toPath(), "inkleaf 1 1200\n0 -15458726 1.5 10.0 20.0 1.0 30.0 40.0 2.0\n".getBytes("UTF-8"));
        Stroke was = Library.readInk(old).get(0);
        check(was.tool == Stroke.BALL && was.weight == 1.5f && was.size() == 2 && was.x(1) == 30, "writing saved before there were tools still opens, as ball pen");
        check(Math.abs(was.width(1) - (2 + 2.3f) * 1.5f) < 0.001f, "and is drawn at the same width as before");
        Library.writeInk(old, Collections.singletonList(was));
        check(Library.readInk(old).get(0).size() == 2 && Library.readInk(old).get(0).x(1) == 30, "and survives being saved in the new format");

        Stroke glow = line(100, 100, 500, 100);
        glow.tool = Stroke.HIGHLIGHTER;
        glow.color = 0x66FFEB3B;
        Library.writeInk(old, Collections.singletonList(glow));
        Stroke glowBack = Library.readInk(old).get(0);
        check(glowBack.tool == Stroke.HIGHLIGHTER && glowBack.color == 0x66FFEB3B, "tool and opacity are saved");
        List<Stroke> cut = glow.erase(300, 100, 300, 100, 20);
        check(cut.size() == 2 && cut.get(0).tool == Stroke.HIGHLIGHTER && cut.get(1).color == 0x66FFEB3B, "a cut highlight stays a highlight");
        check(glow.erase(300, 130, 300, 130, 20) != null && line(100, 100, 500, 100).erase(300, 130, 300, 130, 20) == null,
                "a highlight can be rubbed at its edge, further out than a thin line");
        Stroke pencil = new Stroke();
        pencil.tool = Stroke.TWO_B;
        for (int i = 0; i < 20; i++) pencil.add(100 + i * 5, 320 + i % 3, 1);
        Stroke neat = Tidy.tidy(Collections.singletonList(pencil), 64).get(0);
        check(neat.tool == Stroke.TWO_B, "Tidy keeps the pencil a pencil");

        Stroke slow = new Stroke(), fast = new Stroke(), firm = new Stroke();
        slow.tool = fast.tool = firm.tool = Stroke.BRUSH;
        for (int i = 0; i < 10; i++) {
            slow.add(i * 0.8f, 0, 0.15f);
            fast.add(i * 5, 0, 0.15f);
            firm.add(i * 5, 0, 1.5f);
        }
        check(slow.press(8) > fast.press(8) * 2, "with no pressure from the pen, a slow brush line is wider than a fast one");
        check(Math.abs(firm.press(8) - fast.press(8)) < 0.001f, "a stray pressure reading changes nothing: the pen has no sensor");
        check(was.press(0) == was.p(0), "the ball pen still draws what the pen reported");

        library.delete(book);
        check(library.list(Library.Shelf.ALL).isEmpty() && library.list(Library.Shelf.TRASH).size() == 1,
                "deleting moves to Recently deleted");
        library.restore(library.list(Library.Shelf.TRASH).get(0));
        Library.Item restored = library.list(Library.Shelf.NOTEBOOKS).get(0);
        check(Library.readInk(restored.ink()).size() == 1, "restore brings the writing back");

        System.out.println(failures == 0 ? "ALL PASSED" : failures + " FAILED");
        System.exit(failures == 0 ? 0 : 1);
    }
}
