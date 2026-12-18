package com.inkleaf.notes;

/**
 * Tells a scribble, which rubs writing out, from rough handwriting. A scribble is a stroke that does nothing
 * else: it turns back on itself again and again, from its first part to its last, in a small space. A stroke
 * that writes something and only then scribbles is writing, however messy. Plain Java.
 */
final class Scribble {
    private Scribble() { }

    /** Turns back this far (page units) before a change of way counts. */
    private static final float STEP = 6;

    static boolean pure(Stroke s) {
        float[] b = s.bounds();
        float wide = b[2] - b[0], high = b[3] - b[1];
        if (wide < 40 && high < 40) return false;
        boolean across = wide >= high;
        // Where along the stroke's length (0 to 1) each change of way happens.
        int n = s.size();
        float[] at = new float[n];
        float[] along = new float[n];
        float length = 0;
        for (int i = 1; i < n; i++) {
            length += (float) Math.hypot(s.x(i) - s.x(i - 1), s.y(i) - s.y(i - 1));
            along[i] = length;
        }
        if (length < 3.2f * Math.hypot(wide, high)) return false;
        int turns = 0, way = 0;
        float last = across ? s.x(0) : s.y(0);
        int[] thirds = new int[3];
        // How far each pass between two turns goes: a scribble crosses most of its own width every time.
        float travelled = 0, from = last;
        for (int i = 1; i < n; i++) {
            float v = across ? s.x(i) : s.y(i);
            if (Math.abs(v - last) < STEP) continue;
            int now = v > last ? 1 : -1;
            if (way != 0 && now != way) {
                turns++;
                thirds[Math.min(2, (int) (3 * along[i] / length))]++;
                travelled += Math.abs(last - from);
                from = last;
            }
            way = now;
            last = v;
        }
        if (turns < 6) return false;
        float extent = across ? wide : high;
        if (travelled / turns < 0.55f * extent) return false;
        // Every part of the stroke must scribble; writing followed by a scribble does not.
        for (int t : thirds) if (t < 2) return false;
        return true;
    }
}
