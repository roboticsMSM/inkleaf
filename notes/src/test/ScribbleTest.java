package com.inkleaf.notes;

/** A scribble is a stroke that is nothing but scribble; rough writing, even ending in a zigzag, is not one. */
public final class ScribbleTest {
    private static int failed;

    private static void check(boolean ok, String what) {
        System.out.println((ok ? "pass  " : "FAIL  ") + what);
        if (!ok) failed++;
    }

    private static Stroke zigzag(float x0, float y0, int turns, float width, float drift) {
        Stroke s = new Stroke();
        float x = x0, y = y0;
        for (int i = 0; i <= turns; i++) {
            for (int k = 0; k < 8; k++) {
                float t = k / 8f;
                s.add(i % 2 == 0 ? x + width * t : x + width * (1 - t), y + (i + t) * drift, 0.15f);
            }
        }
        return s;
    }

    private static void writing(Stroke s, float x0, float y0, int letters) {
        // Looping cursive: loops of about 30 units along a baseline.
        for (int l = 0; l < letters; l++) {
            for (int k = 0; k < 16; k++) {
                double a = k / 16.0 * 2 * Math.PI;
                s.add((float) (x0 + l * 24 + 10 * Math.sin(a) + k * 1.5), (float) (y0 - 14 * (1 - Math.cos(a))), 0.15f);
            }
        }
    }

    public static void main(String[] args) {
        Stroke scribble = zigzag(100, 100, 14, 120, 5);
        check(Scribble.pure(scribble), "a back and forth scribble over some writing rubs it out");
        Stroke word = new Stroke();
        writing(word, 100, 200, 8);
        check(!Scribble.pure(word), "a word of looping handwriting does not");
        Stroke both = new Stroke();
        writing(both, 100, 200, 8);
        Stroke z = zigzag(100, 200, 12, 140, 3);
        for (int i = 0; i < z.size(); i++) both.add(z.x(i), z.y(i), 0.15f);
        check(!Scribble.pure(both), "writing that ends in a zigzag is still writing");
        Stroke start = zigzag(100, 100, 12, 140, 3);
        Stroke early = new Stroke();
        for (int i = 0; i < start.size(); i++) early.add(start.x(i), start.y(i), 0.15f);
        writing(early, 100, 200, 8);
        check(!Scribble.pure(early), "and so is a zigzag that goes on to write");
        check(!Scribble.pure(zigzag(100, 100, 3, 120, 5)), "three strokes of a line is not a scribble");
        System.out.println(failed == 0 ? "ALL PASSED" : failed + " FAILED");
        System.exit(failed == 0 ? 0 : 1);
    }
}
