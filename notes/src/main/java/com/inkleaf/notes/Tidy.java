package com.inkleaf.notes;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

/**
 * Cleans up handwriting by moving whole words: straightens them, stands the letters upright,
 * evens out letter size and word gaps, lines up the left margin and sits each line on a ruled line.
 * It moves and reshapes ink geometrically; it does not read the words.
 */
final class Tidy {
    private static final class Word {
        final List<Stroke> strokes = new ArrayList<>();
        float base, xHeight;

        float left() { float v = Float.MAX_VALUE; for (Stroke s : strokes) v = Math.min(v, s.bounds()[0]); return v; }
        float right() { float v = -Float.MAX_VALUE; for (Stroke s : strokes) v = Math.max(v, s.bounds()[2]); return v; }
    }

    private static final class Line {
        final List<Stroke> strokes = new ArrayList<>();
        final List<Word> words = new ArrayList<>();

        float centre() {
            List<Float> c = new ArrayList<>();
            for (Stroke s : strokes) c.add((s.bounds()[1] + s.bounds()[3]) / 2);
            return median(c);
        }
    }

    /** Returns new, locked strokes replacing {@code in}. Strokes already tidied are returned unchanged. */
    static List<Stroke> tidy(List<Stroke> in, float rule) {
        return tidy(in, rule, Collections.<Stroke>emptyList());
    }

    /** {@code others} is the rest of the page: tidied lines are not placed on top of it. */
    static List<Stroke> tidy(List<Stroke> in, float rule, List<Stroke> others) {
        List<Stroke> out = new ArrayList<>(), todo = new ArrayList<>();
        for (Stroke s : in) (s.tidied ? out : todo).add(s);
        if (todo.isEmpty()) return out;

        float h = typicalHeight(todo, rule);
        List<Line> lines = lines(todo, h, rule);

        List<Float> xHeights = new ArrayList<>(), gaps = new ArrayList<>();
        for (Line l : lines) {
            // The whole line is turned and uprighted as one piece, so letters cannot drift apart.
            level(l, h);
            upright(l, (float) slant(l.strokes), h);
            words(l, h);
            alignLetters(l, h);
            for (int i = 0; i < l.words.size(); i++) {
                Word w = l.words.get(i);
                if (i > 0) gaps.add(w.left() - l.words.get(i - 1).right());
                measure(w, h);
                if (w.xHeight > 0) xHeights.add(w.xHeight);
            }
        }
        float size = xHeights.isEmpty() ? h : median(xHeights);
        float gap = gaps.isEmpty() ? size : Math.max(0.7f * size, Math.min(1.4f * size, median(gaps)));

        // One spacing for the whole selection, so lines do not land unevenly.
        List<Float> lineBases = new ArrayList<>(), steps = new ArrayList<>();
        for (Line l : lines) {
            List<Float> bases = new ArrayList<>();
            for (Word w : l.words) bases.add(w.base);
            lineBases.add(median(bases));
        }
        for (int i = 1; i < lineBases.size(); i++) steps.add(lineBases.get(i) - lineBases.get(i - 1));
        // The lower middle: with only two gaps, taking the bigger one would push close lines far apart.
        long pitch = steps.isEmpty() ? 1 : Math.max(1, Math.round(lowerMedian(steps) / rule));

        float margin = Float.MAX_VALUE;
        for (Line l : lines) margin = Math.min(margin, l.words.get(0).left());

        long row = 0;
        for (int line = 0; line < lines.size(); line++) {
            Line l = lines.get(line);
            if (line == 0) {
                row = Math.round(lineBases.get(0) / rule);
            } else {
                long original = Math.round(steps.get(line - 1) / rule);
                // Keep a clearly larger gap, such as a paragraph break.
                row += original >= pitch * 1.6 ? original : pitch;
            }
            float from = l.words.get(0).left(), to = l.words.get(l.words.size() - 1).right();
            while (occupied(others, row, rule, from, to)) row++;

            float x = l.words.get(0).left();
            if (x - margin < 2.5f * h) x = margin;
            for (Word w : l.words) {
                float k = w.xHeight > 6 ? Math.max(0.9f, Math.min(1.1f, 1 + 0.5f * (size / w.xHeight - 1))) : 1;
                float left = w.left(), right = w.right(), base = w.base;
                for (Stroke s : w.strokes) {
                    Stroke moved = s.like();
                    for (int i = 0; i < s.size(); i++) {
                        moved.add(x + (s.x(i) - left) * k, row * rule + (s.y(i) - base) * k, s.p(i));
                    }
                    moved.tidied = true;
                    out.add(moved);
                }
                int next = l.words.indexOf(w) + 1;
                if (next < l.words.size()) {
                    // Even the gaps out without forcing them identical.
                    float original = l.words.get(next).left() - right;
                    x += (right - left) * k + original + 0.6f * (gap - original);
                }
            }
        }
        return out;
    }

    private static boolean occupied(List<Stroke> others, long row, float rule, float from, float to) {
        for (Stroke s : others) {
            float[] b = s.bounds();
            float centre = (b[1] + b[3]) / 2;
            if (b[2] > from && b[0] < to && centre > (row - 1) * rule && centre <= row * rule + rule * 0.15f) return true;
        }
        return false;
    }

    /** How many words Tidy would treat this writing as. */
    /** The written lines, top to bottom; each keeps its strokes in the order they were written. */
    static List<List<Stroke>> inLines(List<Stroke> strokes, float rule) {
        List<List<Stroke>> out = new ArrayList<>();
        if (strokes.isEmpty()) return out;
        java.util.IdentityHashMap<Stroke, Integer> order = new java.util.IdentityHashMap<>();
        for (int i = 0; i < strokes.size(); i++) order.put(strokes.get(i), i);
        for (Line l : lines(strokes, typicalHeight(strokes, rule), rule)) {
            List<Stroke> line = new ArrayList<>(l.strokes);
            // A lambda with casts, as above: method references here crash once built for Android.
            line.sort((a, b) -> Integer.compare(order.get(a), order.get(b)));
            out.add(line);
        }
        return out;
    }

    static int lineCount(List<Stroke> strokes, float rule) {
        return lines(strokes, typicalHeight(strokes, rule), rule).size();
    }

    static int wordCount(List<Stroke> strokes, float rule) {
        float h = typicalHeight(strokes, rule);
        int count = 0;
        for (Line l : lines(strokes, h, rule)) {
            level(l, h);
            words(l, h);
            count += l.words.size();
        }
        return count;
    }

    private static float typicalHeight(List<Stroke> strokes, float rule) {
        List<Float> heights = new ArrayList<>();
        for (Stroke s : strokes) {
            float height = s.bounds()[3] - s.bounds()[1];
            if (height > rule * 0.15f) heights.add(height);
        }
        return heights.isEmpty() ? rule * 0.6f : Math.max(16, median(heights));
    }

    /** The angle at which the ink falls into the sharpest horizontal bands, in radians. */
    private static double pageSlope(List<Stroke> strokes, float h) {
        float bin = Math.max(6, h / 4);
        double best = 0, bestScore = -1;
        for (int step = -30; step <= 30; step++) {
            double angle = Math.toRadians(step * 0.5);
            float cos = (float) Math.cos(angle), sin = (float) Math.sin(angle);
            java.util.HashMap<Integer, Integer> counts = new java.util.HashMap<>();
            for (Stroke s : strokes) {
                for (int i = 0; i < s.size(); i++) {
                    counts.merge((int) Math.floor((s.y(i) * cos - s.x(i) * sin) / bin), 1, Integer::sum);
                }
            }
            double score = 0;
            for (int c : counts.values()) score += (double) c * c;
            // Prefer the smaller angle when two are about as good.
            score *= 1 - Math.abs(step) * 0.001;
            if (score > bestScore) {
                bestScore = score;
                best = angle;
            }
        }
        return best;
    }

    /** Groups strokes into written lines, allowing for the page's overall slope. */
    private static List<Line> lines(List<Stroke> strokes, float h, float rule) {
        double angle = pageSlope(strokes, h);
        float cos = (float) Math.cos(angle), sin = (float) Math.sin(angle);
        java.util.IdentityHashMap<Stroke, Float> middle = new java.util.IdentityHashMap<>();
        List<Stroke> big = new ArrayList<>(), small = new ArrayList<>();
        for (Stroke s : strokes) {
            List<Float> ys = new ArrayList<>();
            for (int i = 0; i < s.size(); i++) ys.add(s.y(i) * cos - s.x(i) * sin);
            middle.put(s, median(ys));
            float height = s.bounds()[3] - s.bounds()[1], width = s.bounds()[2] - s.bounds()[0];
            (height < h * 0.45f && width < h * 1.5f ? small : big).add(s);
        }
        // Keep this a lambda with a cast: as a method reference it crashes once built for Android.
        big.sort(Comparator.comparingDouble(s -> (double) middle.get(s)));
        List<Line> lines = new ArrayList<>();
        List<Float> centres = new ArrayList<>();
        float sum = 0;
        for (Stroke s : big) {
            float y = middle.get(s);
            Line current = lines.isEmpty() ? null : lines.get(lines.size() - 1);
            if (current == null || y - sum / current.strokes.size() > rule * 0.75f) {
                current = new Line();
                lines.add(current);
                sum = 0;
            }
            current.strokes.add(s);
            sum += y;
        }
        for (Line l : lines) {
            float total = 0;
            for (Stroke s : l.strokes) total += middle.get(s);
            centres.add(total / l.strokes.size());
        }
        // Dots, dashes and crosses join the nearest line.
        for (Stroke s : small) {
            float y = middle.get(s);
            int best = -1;
            for (int i = 0; i < centres.size(); i++) {
                if (best < 0 || Math.abs(centres.get(i) - y) < Math.abs(centres.get(best) - y)) best = i;
            }
            if (best < 0 || Math.abs(centres.get(best) - y) > rule) {
                Line l = new Line();
                l.strokes.add(s);
                lines.add(l);
                centres.add(y);
            } else {
                lines.get(best).strokes.add(s);
            }
        }
        lines.sort(Comparator.comparingDouble(l -> (double) l.centre()));
        return lines;
    }

    private static void words(Line line, float h) {
        line.strokes.sort(Comparator.comparingDouble(s -> s.bounds()[0]));
        float threshold = wordGap(line.strokes, h);
        Word word = null;
        float right = 0;
        for (Stroke s : line.strokes) {
            if (word == null || s.bounds()[0] - right > threshold) {
                word = new Word();
                line.words.add(word);
                right = s.bounds()[2];
            }
            word.strokes.add(s);
            right = Math.max(right, s.bounds()[2]);
        }
    }

    /**
     * The gap that separates words on this line. Letter gaps and word gaps form two groups, so split at
     * the biggest jump between them; with too little to go on, use a share of the letter height.
     */
    private static float wordGap(List<Stroke> sorted, float h) {
        List<Float> gaps = new ArrayList<>();
        float right = Float.NaN;
        for (Stroke s : sorted) {
            if (s.bounds()[0] > right) gaps.add(s.bounds()[0] - right);
            right = Float.isNaN(right) ? s.bounds()[2] : Math.max(right, s.bounds()[2]);
        }
        Collections.sort(gaps);
        float threshold = h * 0.5f, jump = h * 0.2f;
        for (int i = 1; i < gaps.size(); i++) {
            float low = gaps.get(i - 1), high = gaps.get(i), middle = (low + high) / 2;
            if (high - low > jump && middle > h * 0.3f && middle < h * 1.1f) {
                jump = high - low;
                threshold = middle;
            }
        }
        return threshold;
    }

    /** Median lean of the near-vertical parts of a line, as dx per dy. */
    private static double slant(List<Stroke> strokes) {
        List<float[]> leans = new ArrayList<>();
        float total = 0;
        for (Stroke s : strokes) {
            int from = 0;
            for (int i = 1; i < s.size(); i++) {
                float dx = s.x(i) - s.x(from), dy = s.y(i) - s.y(from);
                float length = (float) Math.hypot(dx, dy);
                if (length < 5) continue;
                if (Math.abs(dx) < Math.abs(dy)) {
                    leans.add(new float[]{dx / dy, length});
                    total += length;
                }
                from = i;
            }
        }
        if (total == 0) return 0;
        leans.sort((a, b) -> Float.compare(a[0], b[0]));
        float seen = 0;
        for (float[] lean : leans) {
            seen += lean[1];
            if (seen >= total / 2) return Math.max(-0.6, Math.min(0.6, lean[0]));
        }
        return 0;
    }

    /** The lowest and highest ink in each narrow column of a word: {x, bottom, top}. */
    private static List<float[]> columns(Word w, float h) {
        float left = w.left(), width = Math.max(1, w.right() - left), step = Math.max(6, h / 3);
        int n = (int) (width / step) + 1;
        float[] bottom = new float[n], top = new float[n];
        java.util.Arrays.fill(bottom, -Float.MAX_VALUE);
        java.util.Arrays.fill(top, Float.MAX_VALUE);
        for (Stroke s : w.strokes) {
            for (int i = 0; i < s.size(); i++) {
                int c = Math.max(0, Math.min(n - 1, (int) ((s.x(i) - left) / step)));
                bottom[c] = Math.max(bottom[c], s.y(i));
                top[c] = Math.min(top[c], s.y(i));
            }
        }
        List<float[]> out = new ArrayList<>();
        for (int c = 0; c < n; c++) {
            if (bottom[c] != -Float.MAX_VALUE) out.add(new float[]{left + (c + 0.5f) * step, bottom[c], top[c]});
        }
        return out;
    }

    private static float baseline(List<float[]> columns) {
        List<Float> bottoms = new ArrayList<>();
        for (float[] c : columns) bottoms.add(c[1]);
        return median(bottoms);
    }

    /** Turns a whole line so its baseline is flat. Descenders are left out of the fit. */
    private static void level(Line line, float h) {
        Word all = new Word();
        all.strokes.addAll(line.strokes);
        if (all.right() - all.left() < h * 1.5f) return;
        List<float[]> columns = columns(all, h);
        double slope = 0, offset = baseline(columns);
        // Fit, drop the columns that hang below or float above the fit, and fit again.
        for (int pass = 0; pass < 3; pass++) {
            float reach = pass == 0 ? h * 2 : h * 0.5f;
            List<float[]> near = new ArrayList<>();
            for (float[] c : columns) {
                if (Math.abs(c[1] - (slope * c[0] + offset)) < reach) near.add(c);
            }
            List<Float> slopes = new ArrayList<>();
            for (int i = 0; i < near.size(); i++) {
                for (int j = i + 1; j < near.size(); j++) {
                    float[] a = near.get(i), b = near.get(j);
                    if (b[0] - a[0] > h) slopes.add((b[1] - a[1]) / (b[0] - a[0]));
                }
            }
            if (slopes.isEmpty()) break;
            slope = median(slopes);
            List<Float> offsets = new ArrayList<>();
            for (float[] c : near) offsets.add((float) (c[1] - slope * c[0]));
            offset = median(offsets);
        }
        double angle = -Math.max(-0.35, Math.min(0.35, Math.atan(slope)));
        float cos = (float) Math.cos(angle), sin = (float) Math.sin(angle);
        float cx = (all.left() + all.right()) / 2, cy = (float) (slope * cx + offset);
        for (int k = 0; k < line.strokes.size(); k++) {
            Stroke s = line.strokes.get(k), r = s.like();
            for (int i = 0; i < s.size(); i++) {
                float x = s.x(i) - cx, y = s.y(i) - cy;
                r.add(cx + x * cos - y * sin, cy + x * sin + y * cos, s.p(i));
            }
            line.strokes.set(k, r);
        }
    }

    private static void upright(Line line, float slant, float h) {
        Word all = new Word();
        all.strokes.addAll(line.strokes);
        float base = baseline(columns(all, h));
        for (int k = 0; k < line.strokes.size(); k++) {
            Stroke s = line.strokes.get(k), r = s.like();
            for (int i = 0; i < s.size(); i++) r.add(s.x(i) - slant * (s.y(i) - base), s.y(i), s.p(i));
            line.strokes.set(k, r);
        }
    }

    /**
     * Sits separate letters on the baseline. Strokes that overlap sideways (a t and its bar, an i and its
     * dot) move together, and letters that hang well below the line are left alone.
     */
    private static void alignLetters(Line line, float h) {
        for (Word w : line.words) {
            float base = baseline(columns(w, h));
            List<List<Stroke>> letters = new ArrayList<>();
            float right = 0;
            for (Stroke s : w.strokes) {
                float[] b = s.bounds();
                float width = Math.max(1, b[2] - b[0]);
                if (letters.isEmpty() || right - b[0] < 0.4f * Math.min(width, h)) {
                    letters.add(new ArrayList<>());
                    right = b[2];
                }
                letters.get(letters.size() - 1).add(s);
                right = Math.max(right, b[2]);
            }
            List<Stroke> moved = new ArrayList<>();
            for (List<Stroke> letter : letters) {
                float bottom = -Float.MAX_VALUE;
                for (Stroke s : letter) bottom = Math.max(bottom, s.bounds()[3]);
                float off = base - bottom;
                float dy = Math.abs(off) < h * 0.45f ? off * 0.8f : 0;
                for (Stroke s : letter) {
                    Stroke r = s.like();
                    for (int i = 0; i < s.size(); i++) r.add(s.x(i), s.y(i) + dy, s.p(i));
                    moved.add(r);
                }
            }
            w.strokes.clear();
            w.strokes.addAll(moved);
        }
    }

    private static void measure(Word w, float h) {
        List<float[]> columns = columns(w, h);
        w.base = baseline(columns);
        List<Float> heights = new ArrayList<>();
        for (float[] c : columns) {
            float height = w.base - c[2];
            if (height > h * 0.2f) heights.add(height);
        }
        w.xHeight = heights.size() < 2 ? 0 : median(heights);
    }

    private static float lowerMedian(List<Float> values) {
        List<Float> v = new ArrayList<>(values);
        Collections.sort(v);
        return v.get((v.size() - 1) / 2);
    }

    static float median(List<Float> values) {
        List<Float> v = new ArrayList<>(values);
        Collections.sort(v);
        return v.get(v.size() / 2);
    }
}
