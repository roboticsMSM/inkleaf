package com.inkleaf.notes;

import java.util.Random;

public class ParseTest {
    private static int failed;

    private static void same(String text) {
        float got = Stroke.number(" " + text + " ", 1, text.length() + 1), want = Float.parseFloat(text);
        if (Float.floatToIntBits(got) != Float.floatToIntBits(want) && failed++ < 5) {
            System.out.println("FAIL: " + text + " read as " + got);
        }
    }

    public static void main(String[] args) {
        Random r = new Random(1);
        for (int i = 0; i < 2_000_000; i++) {
            same(Float.toString(r.nextFloat() * 200000 - 100000));
            same(Float.toString(r.nextFloat()));
            float any = Float.intBitsToFloat(r.nextInt());
            if (!Float.isNaN(any)) same(Float.toString(any));
        }
        for (String s : new String[]{"0", "0.0", "-0.0", "1", "-16777216", "1.0E-5", "Infinity", ".5", "5.",
                "123456789012345", "0.15"}) same(s);
        Stroke s = new Stroke();
        s.color = -16777216;
        for (int i = 0; i < 40; i++) s.add(r.nextFloat() * 1200, r.nextFloat() * 90000, 0.15f);
        String line = s.toLine();
        if (!Stroke.fromLine(line, 2).toLine().equals(line)) {
            failed++;
            System.out.println("FAIL: a stroke does not come back as it was");
        }
        System.out.println(failed == 0 ? "ALL PASSED" : failed + " FAILED");
    }
}
