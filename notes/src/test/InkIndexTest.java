package com.inkleaf.notes;

import java.io.File;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

public class InkIndexTest {
    private static int failed;

    private static void check(boolean ok, String what) {
        if (!ok) {
            failed++;
            System.out.println("FAIL: " + what);
        }
    }

    private static Stroke letter(float x, float y) {
        Stroke s = new Stroke();
        s.tool = Stroke.BALL;
        for (int i = 0; i <= 8; i++) s.add(x + (i % 2) * 20, y + i * 4, 0.5f);
        return s;
    }

    public static void main(String[] args) throws Exception {
        List<Stroke> ink = new ArrayList<>();
        Stroke a = letter(140, 200), b = letter(100, 202), c = letter(100, 320), d = letter(100, 200 + Book.PAGE_H);
        ink.addAll(Arrays.asList(a, c, b, d));
        Stroke wash = letter(300, 200);
        wash.tool = Stroke.HIGHLIGHTER;
        ink.add(wash);
        List<List<Stroke>> lines = InkIndex.linesOf(ink, 60);
        check(lines.size() == 3, "three lines: " + lines.size());
        check(lines.get(0).size() == 2 && lines.get(0).get(0) == a, "as written, highlight left out");
        check(lines.get(2).get(0) == d && InkIndex.top(lines.get(2)) > Book.PAGE_H, "second page last");
        check(!InkIndex.key(lines.get(0)).equals(InkIndex.key(lines.get(1))), "keys differ");

        File file = new File(Files.createTempDirectory("ix").toFile(), "index/n1.txt");
        InkIndex.write(file, Arrays.asList(new InkIndex.Entry(1, 200.5f, "ab", "total rain\tfall\nhere")));
        List<InkIndex.Entry> back = InkIndex.read(file);
        check(back.size() == 1 && back.get(0).page == 1 && back.get(0).top == 200.5f
                && back.get(0).text.equals("total rain fall here"), "round trip");
        check(InkIndex.says("TOTALRAIN fall", "total rain") && InkIndex.says("Na - K pump", "na-k")
                && !InkIndex.says("total", "rain"), "matching");
        System.out.println(failed == 0 ? "ALL PASSED" : failed + " FAILED");
    }
}
