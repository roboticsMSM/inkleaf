package com.inkleaf.notes;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** One stroke of any drawing tool: x, y, pressure triples, in page coordinates. */
final class Stroke {
    private float[] d = new float[96];
    private int n;
    private float[] bounds;
    /** Filled as far as {@code paced}, as points are asked about. */
    private float[] pace;
    private int paced;
    /** Set once Tidy has moved this stroke; Tidy never touches it again. */
    boolean tidied;
    /** The tool that drew it. These numbers are saved in the files: add to the end, never renumber. */
    static final int BALL = 0, FOUNTAIN = 1, FELT = 2, BRUSH = 3, HB = 4, TWO_B = 5, HIGHLIGHTER = 6, MARKER = 7;
    static final int SHAPE = 8, IMAGE = 9, TEXT = 10, TAPE = 11, LINK = 12;
    /**
     * Pictures and text boxes only: what is in the box (a file's name, or the words and their style).
     * Their two points are the box's top left and bottom right corners.
     */
    String payload = "";
    int tool = BALL;
    /**
     * Felt tip: 0 is a square nib, ROUNDEST a fully round one. Fountain and brush do not use it for
     * that; below zero it holds (negated) the zoom they were written at, so speed is judged as the
     * hand moved rather than in page units.
     */
    float round = ROUNDEST;
    static final float ROUNDEST = 0.1f;
    /** A setting: draw fountain ink, old and new, the way Inkleaf first did. */
    static boolean classicFountain;
    /** Ink colour (its alpha is the opacity) and thickness multiplier. */
    int color = NAVY;
    float weight = 1;
    static final int NAVY = 0xFF141E5A;

    /** An empty stroke in the same ink as this one. */
    Stroke like() {
        Stroke s = new Stroke();
        s.color = color;
        s.weight = weight;
        s.tidied = tidied;
        s.tool = tool;
        s.round = round;
        s.payload = payload;
        return s;
    }

    /** Highlighter and marker: see-through, one even width. */
    boolean wash() { return tool == HIGHLIGHTER || tool == MARKER; }

    /** Pen and pencil strokes are handwriting; Tidy leaves everything else where it is. */
    boolean writing() { return tool <= TWO_B; }

    /** Pen or pencil ink that lets the paper show through. */
    boolean sheer() { return writing() && color >>> 24 < 255; }

    /** Such ink, and highlight, goes down as one piece: it is shown over the page until the pen lifts. */
    boolean overlay() { return wash() || sheer() || tool == SHAPE || tool == TAPE; }

    /** A picture or a text box: moved and resized as a whole, never rubbed away in part. */
    boolean boxed() { return tool == IMAGE || tool == TEXT || tool == LINK; }

    static final int KIND_WRITING = 0, KIND_HIGHLIGHT = 1, KIND_SHAPE = 2, KIND_IMAGE = 3, KIND_TEXT = 4;

    /** Which of the lasso's switches covers this. */
    int kind() {
        return writing() ? KIND_WRITING : wash() ? KIND_HIGHLIGHT : tool == IMAGE ? KIND_IMAGE
                : tool == TEXT || tool == LINK ? KIND_TEXT : KIND_SHAPE;
    }

    /** A copy scaled about (ax, ay) and then shifted. */
    Stroke moved(float scale, float ax, float ay, float dx, float dy) {
        Stroke s = like();
        for (int i = 0; i < n; i++) s.add(ax + (x(i) - ax) * scale + dx, ay + (y(i) - ay) * scale + dy, p(i));
        if (!boxed()) s.weight = weight * scale;
        return s;
    }

    /** A copy turned about (cx, cy). Not for pictures and text boxes, which stay level. */
    Stroke turned(double angle, float cx, float cy) {
        Stroke s = like();
        float cos = (float) Math.cos(angle), sin = (float) Math.sin(angle);
        for (int i = 0; i < n; i++) {
            float dx = x(i) - cx, dy = y(i) - cy;
            s.add(cx + dx * cos - dy * sin, cy + dx * sin + dy * cos, p(i));
        }
        return s;
    }

    /**
     * Line width in page units at a pen pressure. This pen reports about 0.15 to 3.2, not 0 to 1.
     * The ball pen's formula is the one all ink had before there were other tools: keep it.
     */
    float width(float pressure) {
        float p = Math.min(2.6f, pressure), w;
        switch (tool) {
            case FELT: w = 6.4f; break;
            case BRUSH: w = 1 + 5.5f * p; break;
            case HB: w = 2.4f + 1.8f * p; break;
            case TWO_B: w = 2.8f + 2.3f * p; break;
            case HIGHLIGHTER: w = 30; break;
            case MARKER: w = 15; break;
            case SHAPE: w = 4.2f; break;
            case TAPE: w = 34; break;
            case IMAGE: case TEXT: case LINK: return 1;
            default: w = 2 + 2.3f * p; break;
        }
        return w * weight;
    }

    /**
     * The "pressure" to draw point i with. The pen has no pressure sensor, so the fountain pen and
     * the brush go by speed: slow is wide, fast is thin. The ball pen keeps the raw reading, so old
     * writing looks as it did; the pencils draw evenly.
     */
    float press(int i) {
        if (tool == BALL || tool == FELT || wash() || !writing()) return p(i);
        if (tool == HB || tool == TWO_B) return 0.6f;
        // 0 at a slow, careful pace, 1 at a quick flick.
        float zoom = round < 0 ? -round : 1;
        float t = Math.max(0, Math.min(1, (pace(i) * zoom - 0.8f) / 6.2f));
        if (tool == BRUSH) return 0.8f - 0.7f * t;
        // The fountain pen: nearly even, as measured from Huawei Notes, or the first, livelier line.
        return classicFountain ? 0.75f - 0.9f * t : 0.59f - 0.23f * t;
    }

    /** Distance between samples around point i, evened out so the width changes gently. */
    private float pace(int i) {
        if (n < 2) return 2;
        if (pace == null || pace.length < n) pace = pace == null ? new float[64 + n] : Arrays.copyOf(pace, n * 2);
        for (; paced < n; paced++) {
            int k = Math.max(1, paced);
            float step = (float) Math.hypot(x(k) - x(k - 1), y(k) - y(k - 1));
            pace[paced] = paced == 0 ? step : pace[paced - 1] + 0.25f * (step - pace[paced - 1]);
        }
        return pace[i];
    }

    /** The furthest any ink of this stroke lies from its centre line. */
    float reach() {
        // A fountain nib can be wider than the pressed width; a square felt nib reaches to its corners.
        return width(2.6f) * (tool == FOUNTAIN ? 0.7f : tool == FELT ? 0.75f : 0.5f) + 2;
    }

    int size() { return n; }
    float x(int i) { return d[i * 3]; }
    float y(int i) { return d[i * 3 + 1]; }
    float p(int i) { return d[i * 3 + 2]; }

    void add(float x, float y, float p) {
        if (n * 3 == d.length) d = Arrays.copyOf(d, d.length * 2);
        d[n * 3] = x;
        d[n * 3 + 1] = y;
        d[n * 3 + 2] = p;
        n++;
        bounds = null;
    }

    /** {left, top, right, bottom}. Do not modify the returned array. */
    float[] bounds() {
        if (bounds == null) {
            float[] b = {Float.MAX_VALUE, Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE};
            for (int i = 0; i < n; i++) {
                b[0] = Math.min(b[0], x(i));
                b[1] = Math.min(b[1], y(i));
                b[2] = Math.max(b[2], x(i));
                b[3] = Math.max(b[3], y(i));
            }
            bounds = b;
        }
        return bounds;
    }

    boolean near(float px, float py, float r) {
        for (int i = 0; i < n; i++) {
            float ax = x(i), ay = y(i);
            float bx = i + 1 < n ? x(i + 1) : ax, by = i + 1 < n ? y(i + 1) : ay;
            float dx = bx - ax, dy = by - ay, len = dx * dx + dy * dy;
            float t = len == 0 ? 0 : Math.max(0, Math.min(1, ((px - ax) * dx + (py - ay) * dy) / len));
            float ex = ax + t * dx - px, ey = ay + t * dy - py;
            if (ex * ex + ey * ey <= r * r) return true;
        }
        return false;
    }

    /**
     * Rubs out whatever lies within {@code r} of the eraser's path from a to b. Returns null when the
     * stroke was not touched, otherwise the pieces that are left (none, if it is all gone).
     */
    List<Stroke> erase(float ax, float ay, float bx, float by, float r) {
        if (boxed()) return null;
        // A wide highlight is rubbed where it is seen, not only along its middle.
        if (wash()) r += width(1) / 2;
        float[] box = bounds();
        float left = Math.min(ax, bx) - r, right = Math.max(ax, bx) + r;
        float top = Math.min(ay, by) - r, bottom = Math.max(ay, by) + r;
        if (box[2] < left || box[0] > right || box[3] < top || box[1] > bottom) return null;
        List<Stroke> pieces = new ArrayList<>();
        Stroke piece = null;
        boolean touched = false;
        if (away(x(0), y(0), ax, ay, bx, by, r)) {
            piece = like();
            piece.add(x(0), y(0), p(0));
        } else {
            touched = true;
        }
        for (int i = 1; i < n; i++) {
            float x0 = x(i - 1), y0 = y(i - 1), p0 = p(i - 1), dx = x(i) - x0, dy = y(i) - y0, dp = p(i) - p0;
            // Walk the segment in small steps, so the eraser cannot slip between two far-apart points.
            boolean near = Math.max(x0, x(i)) >= left && Math.min(x0, x(i)) <= right
                    && Math.max(y0, y(i)) >= top && Math.min(y0, y(i)) <= bottom;
            int steps = near ? Math.max(1, (int) Math.ceil(Math.hypot(dx, dy) / 2)) : 1;
            float before = 0;
            for (int k = 1; k <= steps; k++) {
                float t = (float) k / steps;
                if (away(x0 + dx * t, y0 + dy * t, ax, ay, bx, by, r)) {
                    if (piece == null) {
                        piece = like();
                        if (k < steps) piece.add(x0 + dx * t, y0 + dy * t, p0 + dp * t);
                    }
                    if (k == steps) piece.add(x(i), y(i), p(i));
                } else {
                    touched = true;
                    if (piece != null) {
                        // End the piece at the last clear spot before the eraser.
                        if (before > 0) piece.add(x0 + dx * before, y0 + dy * before, p0 + dp * before);
                        if (piece.size() > 1) pieces.add(piece);
                        piece = null;
                    }
                }
                before = t;
            }
        }
        if (piece != null && piece.size() > 1) pieces.add(piece);
        return touched ? pieces : null;
    }

    private static boolean away(float px, float py, float ax, float ay, float bx, float by, float r) {
        float dx = bx - ax, dy = by - ay, len = dx * dx + dy * dy;
        float t = len == 0 ? 0 : Math.max(0, Math.min(1, ((px - ax) * dx + (py - ay) * dy) / len));
        float ex = ax + t * dx - px, ey = ay + t * dy - py;
        return ex * ex + ey * ey > r * r;
    }

    String toLine() {
        StringBuilder s = new StringBuilder(n * 20).append(tidied ? '1' : '0').append(' ').append(color).append(' ').append(weight)
                .append(' ').append(tool).append(' ').append(round);
        if (boxed()) {
            s.append(' ').append(java.util.Base64.getEncoder()
                    .encodeToString(payload.getBytes(java.nio.charset.StandardCharsets.UTF_8))).append('=');
        }
        for (int i = 0; i < n * 3; i++) s.append(' ').append(d[i]);
        return s.toString();
    }

    /**
     * Format 1 had no tool: everything was what is now the ball pen. The line is walked once without being cut
     * into strings: a long notebook has millions of numbers.
     */
    static Stroke fromLine(String line, int format) {
        Stroke s = new Stroke();
        int at = 0, end = line.indexOf(' ');
        s.tidied = end == 1 && line.charAt(0) == '1';
        at = end + 1;
        end = tokenEnd(line, at);
        s.color = Integer.parseInt(line.substring(at, end));
        at = end + 1;
        end = tokenEnd(line, at);
        s.weight = number(line, at, end);
        at = end + 1;
        if (format >= 2) {
            end = tokenEnd(line, at);
            s.tool = Integer.parseInt(line.substring(at, end));
            at = end + 1;
            end = tokenEnd(line, at);
            s.round = number(line, at, end);
            at = end + 1;
        }
        if (s.boxed()) {
            end = tokenEnd(line, at);
            // The mark on the end keeps the token from ever being empty.
            String packed = line.substring(at, end - 1);
            s.payload = new String(java.util.Base64.getDecoder().decode(packed), java.nio.charset.StandardCharsets.UTF_8);
            at = end + 1;
        }
        int length = line.length();
        float x = 0, y = 0;
        for (int got = 0; at < length; at = end + 1) {
            end = tokenEnd(line, at);
            float v = number(line, at, end);
            if (got == 0) x = v;
            else if (got == 1) y = v;
            else s.add(x, y, v);
            got = (got + 1) % 3;
        }
        return s;
    }

    private static int tokenEnd(String line, int from) {
        int end = line.indexOf(' ', from);
        return end < 0 ? line.length() : end;
    }

    private static final double[] TENS = {1, 1e1, 1e2, 1e3, 1e4, 1e5, 1e6, 1e7, 1e8, 1e9, 1e10, 1e11, 1e12};

    /** As Float.parseFloat, much quicker for the plain numbers that ink is made of; the rest are passed on to it. */
    static float number(String s, int from, int to) {
        int i = from;
        boolean minus = i < to && s.charAt(i) == '-';
        if (minus) i++;
        long whole = 0;
        int digits = 0, after = -1;
        for (; i < to; i++) {
            char c = s.charAt(i);
            if (c >= '0' && c <= '9' && digits < 12) {
                whole = whole * 10 + (c - '0');
                digits++;
                if (after >= 0) after++;
            } else if (c == '.' && after < 0) {
                after = 0;
            } else {
                return Float.parseFloat(s.substring(from, to));
            }
        }
        if (digits == 0) return Float.parseFloat(s.substring(from, to));
        float v = (float) (after > 0 ? whole / TENS[after] : whole);
        return minus ? -v : v;
    }
}
