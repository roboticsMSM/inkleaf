package com.inkleaf.notes;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

public class StudyTest {
    private static int failed;

    private static void check(boolean ok, String what) {
        if (!ok) {
            failed++;
            System.out.println("FAIL: " + what);
        }
    }

    private static Stroke line(int tool, float x0, float x1, float y) {
        Stroke s = new Stroke();
        s.tool = tool;
        s.add(x0, y, 0.5f);
        s.add(x1, y, 0.5f);
        return s;
    }

    public static void main(String[] args) {
        Study.Round<String> r = new Study.Round<>(Arrays.asList("a", "b", "c"));
        r.mark(true);
        check(r.current().equals("b") && r.number() == 2, "second");
        r.mark(false);
        r.mark(true);
        check(r.current() == null && r.missed() == 1, "over");
        check(r.again() && r.size() == 1 && r.current().equals("b"), "only the missed");
        r.mark(true);
        check(!r.again(), "nothing left");

        List<Stroke> ink = new ArrayList<>();
        ink.add(line(Stroke.HIGHLIGHTER, 100, 200, 500));
        ink.add(line(Stroke.HIGHLIGHTER, 300, 400, 503));
        ink.add(line(Stroke.HIGHLIGHTER, 205, 290, 498));
        ink.add(line(Stroke.MARKER, 100, 200, 100));
        ink.add(line(Stroke.BALL, 100, 200, 900));
        List<float[]> marks = Study.highlights(ink);
        check(marks.size() == 2, "joined: " + marks.size());
        check(marks.get(0)[1] < 120 && marks.get(1)[2] > 400, "top first, whole line");

        ink.clear();
        ink.add(line(Stroke.TAPE, 500, 600, 300));
        ink.add(line(Stroke.TAPE, 100, 200, 310));
        ink.add(line(Stroke.TAPE, 100, 200, 90));
        List<Stroke> order = Study.inOrder(ink, Stroke.TAPE);
        check(order.get(0).y(0) == 90 && order.get(1).x(0) == 100 && order.get(2).x(0) == 500, "reading order");
        ink.add(line(Stroke.TAPE, 60, 90, 360));
        ink.get(ink.size() - 1).round = -1;
        check(Study.questions(ink).size() == 3 && Study.questions(ink).get(2).size() == 2, "a wrapped blank is one");

        List<Stroke> piece = Arrays.asList(line(Stroke.BALL, 700, 900, 4000), line(Stroke.BALL, 700, 800, 4100));
        List<Stroke> sheet = new ArrayList<>(Study.collect(new ArrayList<Stroke>(), piece, "n1", 2, "Ash"));
        check(sheet.size() == 3 && Link.of(sheet.get(0).payload).page == 2, "link and piece");
        check(sheet.get(1).y(0) > sheet.get(0).bounds()[3], "piece under its link");
        List<Stroke> more = Study.collect(sheet, piece, "n1", 2, "Ash");
        check(more.get(0).bounds()[1] > sheet.get(2).bounds()[3], "below what is there");
        List<Stroke> full = Arrays.asList(line(Stroke.BALL, 100, 200, 1700));
        check(Book.pageOf(Study.collect(full, piece, "n1", 0, "Ash").get(1)) == 1, "a full page: the next");
        System.out.println(failed == 0 ? "ALL PASSED" : failed + " FAILED");
    }
}
