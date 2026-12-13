package com.inkleaf.notes;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** The thinking behind the study tools, with no Android in it. */
final class Study {
    private Study() {
    }

    /** One way through a set of questions; the next round asks only what was missed. */
    static final class Round<T> {
        private List<T> queue;
        private final List<T> missed = new ArrayList<>();
        private int at;

        Round(List<T> all) {
            queue = new ArrayList<>(all);
        }

        /** The one being asked, or null when the round is over. */
        T current() {
            return at < queue.size() ? queue.get(at) : null;
        }

        int number() {
            return at + 1;
        }

        int size() {
            return queue.size();
        }

        int missed() {
            return missed.size();
        }

        void mark(boolean knew) {
            if (at >= queue.size()) return;
            if (!knew) missed.add(queue.get(at));
            at++;
        }

        /** Starts over with the missed ones; false if there are none. */
        boolean again() {
            if (missed.isEmpty()) return false;
            queue = new ArrayList<>(missed);
            missed.clear();
            at = 0;
            return true;
        }
    }

    /** Strips of one tool in reading order: down the notebook, then across. */
    static List<Stroke> inOrder(List<Stroke> ink, int tool) {
        List<Stroke> out = new ArrayList<>();
        for (Stroke s : ink) if (s.tool == tool) out.add(s);
        out.sort((a, b) -> {
            float[] p = a.bounds(), q = b.bounds();
            float dy = (p[1] + p[3]) / 2 - (q[1] + q[3]) / 2;
            return Math.abs(dy) > 20 ? Float.compare(dy, 0) : Float.compare(p[0], q[0]);
        });
        return out;
    }

    /** The quiz's questions: one strip each, or several where one blank runs over two lines. */
    static List<List<Stroke>> questions(List<Stroke> ink) {
        List<List<Stroke>> out = new ArrayList<>();
        for (Stroke s : inOrder(ink, Stroke.TAPE)) {
            if (s.round < 0 && !out.isEmpty()) out.get(out.size() - 1).add(s);
            else out.add(new ArrayList<>(Collections.singletonList(s)));
        }
        return out;
    }

    /**
     * The highlighted places, each {left, top, right, bottom}, strokes that run along one line
     * joined into one.
     */
    static List<float[]> highlights(List<Stroke> ink) {
        List<float[]> out = new ArrayList<>();
        for (Stroke s : ink) {
            if (!s.wash()) continue;
            float half = s.width(1) / 2;
            float[] b = s.bounds();
            float[] box = {b[0] - half, b[1] - half, b[2] + half, b[3] + half};
            boolean joined = true;
            while (joined) {
                joined = false;
                for (int i = 0; i < out.size(); i++) {
                    float[] o = out.get(i);
                    float shared = Math.min(o[3], box[3]) - Math.max(o[1], box[1]);
                    float apart = Math.max(o[0], box[0]) - Math.min(o[2], box[2]);
                    if (shared > 0.5f * Math.min(o[3] - o[1], box[3] - box[1]) && apart < 40) {
                        box = new float[]{Math.min(o[0], box[0]), Math.min(o[1], box[1]),
                                Math.max(o[2], box[2]), Math.max(o[3], box[3])};
                        out.remove(i);
                        joined = true;
                        break;
                    }
                }
            }
            out.add(box);
        }
        Collections.sort(out, (a, b) -> Math.abs(a[1] - b[1]) > 20 ? Float.compare(a[1], b[1])
                : Float.compare(a[0], b[0]));
        return out;
    }

    /**
     * What to add to a collecting notebook (chit sheet, mistakes): a link back to where the piece
     * came from, and under it a copy of the piece, below what is there already.
     */
    static List<Stroke> collect(List<Stroke> there, List<Stroke> piece, String fromBook, int fromPage, String fromName) {
        float bottom = 0;
        for (Stroke s : there) bottom = Math.max(bottom, s.bounds()[3]);
        float left = Float.MAX_VALUE, top = Float.MAX_VALUE, right = 0, low = 0;
        for (Stroke s : piece) {
            float[] b = s.bounds();
            left = Math.min(left, b[0]);
            top = Math.min(top, b[1]);
            right = Math.max(right, b[2]);
            low = Math.max(low, b[3]);
        }
        List<Stroke> out = new ArrayList<>();
        if (piece.isEmpty()) return out;
        float chip = 70, height = low - top + chip, y = bottom + 40;
        float onPage = y % Book.PAGE_H;
        // A piece that does not fit under what is there starts a new page.
        if (onPage + height > Book.PAGE_H - 30 && onPage > 60) y += Book.PAGE_H - onPage + 40;
        float x = Math.max(30, Math.min(left, Book.PAGE_W - 30 - (right - left)));
        out.add(Link.stroke(fromBook, fromPage, "from " + fromName + ", p. " + (fromPage + 1), 60, y));
        for (Stroke s : piece) out.add(s.moved(1, 0, 0, x - left, y + chip - top));
        return out;
    }
}
