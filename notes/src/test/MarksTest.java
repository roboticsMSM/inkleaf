package com.inkleaf.notes;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

public class MarksTest {
    private static int failed;

    private static void check(boolean ok, String what) {
        if (!ok) {
            failed++;
            System.out.println("FAIL: " + what);
        }
    }

    private static Stroke line(float x) {
        Stroke s = new Stroke();
        s.add(x, 100, 0.15f);
        s.add(x + 10, 120, 0.15f);
        return s;
    }

    public static void main(String[] args) throws Exception {
        List<Stroke> ink = new ArrayList<>();
        ink.add(line(10));
        ink.add(line(50));
        ink.add(line(90));
        Marks m = new Marks();
        m.add(ink.get(1), 8000, 9000);
        m.add(ink.get(0), 500, 1000);
        File file = File.createTempFile("marks", ".marks");
        m.write(file);
        Marks back = Marks.read(file);
        check(back.at.equals(m.at) && back.began.equals(m.began), "written and read");
        List<Marks.Timed> line = back.timeline(ink);
        check(line.size() == 2 && line.get(0).stroke == ink.get(0) && line.get(1).start == 8000, "in order of time");
        check(back.startFor(ink.get(1)) == 7000 && back.startFor(ink.get(0)) == 0, "where to play from");
        check(back.startFor(ink.get(2)) == -1, "a stroke from before");
        java.nio.file.Files.write(file.toPath(), ("inkmarks 1\n5000 " + Marks.key(ink.get(2)) + "\n").getBytes("UTF-8"));
        Marks.Timed old = Marks.read(file).timeline(ink).get(0);
        check(old.end == 5000 && old.start == 4984, "an older recording: " + old.start);
        check(Marks.read(new File("no such file")).at.isEmpty(), "no file");
        check(Marks.time(65000).equals("1:05"), "time");
        file.delete();
        System.out.println(failed == 0 ? "ALL PASSED" : failed + " FAILED");
    }
}
