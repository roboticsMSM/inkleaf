package com.inkleaf.notes;

import java.util.HashMap;
import java.util.Map;

/**
 * Recognises a quick multi-finger tap: two fingers = undo, three = redo.
 * A tap is rejected if a finger moves, it lasts too long, or the pen touches during it.
 */
final class TapGesture {
    static final long MAX_MS = 350;

    private final float slop;
    private final Map<Integer, float[]> starts = new HashMap<>();
    private long startTime;
    private int fingers;
    private boolean spoiled;
    private String spoiledBy = "";
    /** Why the last finished touch sequence did or did not count, for the log. */
    String report = "";

    TapGesture(float slop) { this.slop = slop; }

    void down(int id, float x, float y, long time) {
        if (starts.isEmpty() && fingers == 0) startTime = time;
        starts.put(id, new float[]{x, y});
        fingers++;
    }

    void move(int id, float x, float y) {
        float[] s = starts.get(id);
        if (s != null && Math.hypot(x - s[0], y - s[1]) > slop) spoil("moved");
    }

    void spoil() { spoil("pen"); }

    void spoil(String why) {
        if (!spoiled) spoiledBy = why;
        spoiled = true;
    }

    /** Returns the number of fingers tapped once the last one lifts, else 0. */
    int up(int id, long time, boolean lastPointer) {
        starts.remove(id);
        if (!lastPointer) return 0;
        int result = !spoiled && time - startTime <= MAX_MS && (fingers == 2 || fingers == 3) ? fingers : 0;
        long ms = time - startTime;
        String why = result != 0 ? "accepted" : spoiled ? "rejected: " + spoiledBy
                : ms > MAX_MS ? "rejected: too slow" : "rejected: finger count";
        report = why + ", fingers=" + fingers + ", ms=" + ms;
        reset();
        return result;
    }

    void reset() {
        starts.clear();
        fingers = 0;
        spoiled = false;
    }
}
