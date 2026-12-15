package com.inkleaf.notes;

import java.util.ArrayList;
import java.util.List;

/**
 * The dots by which a finished shape is pulled about. What the shape is, is read back from its points,
 * so shapes drawn earlier can be adjusted too. Plain geometry.
 *
 * <ul>
 * <li>Circle or oval: four dots on the box around it; it takes any width and height.</li>
 * <li>Rectangle: a dot on each corner; it stays a rectangle.</li>
 * <li>Anything else made of straight sides: a dot on each corner, which moves that corner alone, and
 * for three or more corners one more dot that makes the whole shape bigger or smaller.</li>
 * </ul>
 */
final class ShapeEdit {
    static final int OVAL = 0, BOX = 1, CORNERS = 2;
    /** A corner pulled to within this many degrees of a right angle is made one. */
    static final float SNAP = 5;
    /** Nothing is shrunk below this, in page units. */
    private static final float SMALLEST = 12;
    /** How far outside the shape the size dot sits. */
    private static final float OUT = 34;

    final Stroke stroke;
    final int kind;
    /** Whether the last {@link #pull} made a right angle. */
    boolean snapped;
    /** x, y of each corner, the first not repeated. */
    private final float[] corners;
    private final boolean closed;
    /** An oval's middle, half-width, half-height and tilt. */
    private final float cx, cy, a, b, tilt;

    private ShapeEdit(Stroke stroke, int kind, float[] corners, boolean closed, float cx, float cy, float a, float b,
                      float tilt) {
        this.stroke = stroke;
        this.kind = kind;
        this.corners = corners;
        this.closed = closed;
        this.cx = cx;
        this.cy = cy;
        this.a = a;
        this.b = b;
        this.tilt = tilt;
    }

    /**
     * The lines placed together as one stamp carry the same number, 1 or more, in {@code round}, which
     * shapes have no other use for. Every placing gets its own, so a copy is its own stamp.
     */
    static void regroup(List<Stroke> placed) {
        java.util.Map<Float, Float> fresh = new java.util.HashMap<>();
        for (Stroke s : placed) {
            if (s.tool != Stroke.SHAPE || s.round < 1) continue;
            Float id = fresh.get(s.round);
            if (id == null) {
                // Whole numbers up to here are exact in a float and in the saved file.
                last = last % 8_000_000 + 1;
                fresh.put(s.round, id = (float) last);
            }
            s.round = id;
        }
    }

    private static int last = (int) (System.currentTimeMillis() / 100 % 8_000_000);

    /** The lines of the stamp this one belongs to, on its own page; just itself if it is not from one. */
    static List<Stroke> group(List<Stroke> all, Stroke one, float pageHeight) {
        List<Stroke> out = new ArrayList<>();
        if (one.round < 1) {
            out.add(one);
            return out;
        }
        int page = page(one, pageHeight);
        for (Stroke s : all) {
            // A page that was duplicated has the same numbers again, so the page counts too.
            if (s.tool == Stroke.SHAPE && s.round == one.round && page(s, pageHeight) == page) out.add(s);
        }
        return out;
    }

    private static int page(Stroke s, float pageHeight) {
        float[] b = s.bounds();
        return (int) ((b[1] + b[3]) / 2 / pageHeight);
    }

    /** Null when the stroke is not a shape that can be adjusted. */
    static ShapeEdit of(Stroke s) {
        if (s.tool != Stroke.SHAPE || s.size() < 2) return null;
        ShapeEdit oval = oval(s);
        return oval != null ? oval : straight(s);
    }

    /** An ideal ellipse has its points evenly spread in angle, so their spread gives its axes exactly. */
    private static ShapeEdit oval(Stroke s) {
        int n = s.size() - 1;
        if (n < 16 || Math.hypot(s.x(0) - s.x(n), s.y(0) - s.y(n)) > 0.5) return null;
        double mx = 0, my = 0, xx = 0, yy = 0, xy = 0;
        for (int i = 0; i < n; i++) {
            mx += s.x(i) / (double) n;
            my += s.y(i) / (double) n;
        }
        for (int i = 0; i < n; i++) {
            double dx = s.x(i) - mx, dy = s.y(i) - my;
            xx += dx * dx / n;
            yy += dy * dy / n;
            xy += dx * dy / n;
        }
        double half = Math.hypot(xx - yy, 2 * xy) / 2, mean = (xx + yy) / 2;
        double a = Math.sqrt(2 * (mean + half)), b = Math.sqrt(2 * Math.max(0, mean - half));
        // A circle has no tilt worth keeping.
        double tilt = a - b < 0.02 * a ? 0 : 0.5 * Math.atan2(2 * xy, xx - yy);
        if (tilt > Math.PI / 4) {
            tilt -= Math.PI / 2;
            double t = a;
            a = b;
            b = t;
        } else if (tilt < -Math.PI / 4) {
            tilt += Math.PI / 2;
            double t = a;
            a = b;
            b = t;
        }
        if (a < 1 || b < 1) return null;
        double cos = Math.cos(tilt), sin = Math.sin(tilt);
        for (int i = 0; i < n; i++) {
            double dx = s.x(i) - mx, dy = s.y(i) - my;
            double u = dx * cos + dy * sin, v = -dx * sin + dy * cos;
            if (Math.abs(Math.hypot(u / a, v / b) - 1) > 0.03) return null;
        }
        return new ShapeEdit(s, OVAL, null, true, (float) mx, (float) my, (float) a, (float) b, (float) tilt);
    }

    private static ShapeEdit straight(Stroke s) {
        int n = s.size();
        boolean closed = n > 3 && Math.hypot(s.x(0) - s.x(n - 1), s.y(0) - s.y(n - 1)) < 0.5;
        List<Integer> at = new ArrayList<>();
        if (!closed || turns(s, n - 2, 0, 1)) at.add(0);
        for (int i = 1; i < n - 1; i++) if (turns(s, i - 1, i, i + 1)) at.add(i);
        if (!closed) at.add(n - 1);
        if (at.size() < 2 || at.size() > 12 || closed && at.size() < 3) return null;
        // Every point between two corners lies on the side between them; anything else was drawn freely.
        int sides = closed ? at.size() : at.size() - 1;
        for (int c = 0; c < sides; c++) {
            int from = at.get(c), to = at.get((c + 1) % at.size());
            for (int i = (from + 1) % n; i != to; i = (i + 1) % n) {
                if (away(s.x(i), s.y(i), s.x(from), s.y(from), s.x(to), s.y(to)) > 0.6f) return null;
            }
        }
        float[] corners = new float[at.size() * 2];
        for (int i = 0; i < at.size(); i++) {
            corners[i * 2] = s.x(at.get(i));
            corners[i * 2 + 1] = s.y(at.get(i));
        }
        int kind = closed && at.size() == 4 && square(corners) ? BOX : CORNERS;
        return new ShapeEdit(s, kind, corners, closed, 0, 0, 0, 0, 0);
    }

    private static boolean turns(Stroke s, int before, int at, int after) {
        double in = Math.atan2(s.y(at) - s.y(before), s.x(at) - s.x(before));
        double out = Math.atan2(s.y(after) - s.y(at), s.x(after) - s.x(at));
        return Math.abs(Math.atan2(Math.sin(out - in), Math.cos(out - in))) > Math.toRadians(4);
    }

    private static boolean square(float[] c) {
        for (int i = 0; i < 4; i++) {
            float ux = c[(i + 3) % 4 * 2] - c[i * 2], uy = c[(i + 3) % 4 * 2 + 1] - c[i * 2 + 1];
            float vx = c[(i + 1) % 4 * 2] - c[i * 2], vy = c[(i + 1) % 4 * 2 + 1] - c[i * 2 + 1];
            double cos = (ux * vx + uy * vy) / Math.max(1e-3, Math.hypot(ux, uy) * Math.hypot(vx, vy));
            if (Math.abs(cos) > 0.035) return false; // Two degrees.
        }
        return true;
    }

    private static float away(float px, float py, float ax, float ay, float bx, float by) {
        float dx = bx - ax, dy = by - ay, len = dx * dx + dy * dy;
        float t = len == 0 ? 0 : Math.max(0, Math.min(1, ((px - ax) * dx + (py - ay) * dy) / len));
        return (float) Math.hypot(px - ax - t * dx, py - ay - t * dy);
    }

    /** Whether the last dot is the one that resizes the whole shape. */
    boolean sizeDot() {
        return kind == CORNERS && corners.length >= 6;
    }

    /** x, y of every dot. */
    float[] handles() {
        if (kind == OVAL) {
            float[] out = new float[8];
            float cos = (float) Math.cos(tilt), sin = (float) Math.sin(tilt);
            for (int i = 0; i < 4; i++) {
                float u = (i & 1) == 0 ? -a : a, v = i < 2 ? -b : b;
                out[i * 2] = cx + u * cos - v * sin;
                out[i * 2 + 1] = cy + u * sin + v * cos;
            }
            return out;
        }
        if (!sizeDot()) return corners.clone();
        float[] out = new float[corners.length + 2];
        System.arraycopy(corners, 0, out, 0, corners.length);
        float[] box = stroke.bounds();
        out[corners.length] = box[2] + OUT;
        out[corners.length + 1] = box[3] + OUT;
        return out;
    }

    /** The dot within {@code reach} of a point, the nearest one, or -1. */
    int handleAt(float x, float y, float reach) {
        float[] h = handles();
        int best = -1;
        double nearest = reach;
        for (int i = 0; i < h.length; i += 2) {
            double d = Math.hypot(x - h[i], y - h[i + 1]);
            if (d <= nearest) {
                nearest = d;
                best = i / 2;
            }
        }
        return best;
    }

    /** The shape with one dot pulled to a point. The line keeps its thickness. */
    Stroke pull(int handle, float x, float y) {
        snapped = false;
        if (kind == OVAL) return pullOval(handle, x, y);
        float[] c = corners.clone();
        if (sizeDot() && handle == corners.length / 2) {
            float[] box = stroke.bounds(), h = handles();
            float was = (float) Math.hypot(h[h.length - 2] - box[0], h[h.length - 1] - box[1]);
            float grow = (float) Math.hypot(x - box[0], y - box[1]) / was;
            float largest = Math.max(box[2] - box[0], box[3] - box[1]);
            grow = Math.max(SMALLEST * 2 / Math.max(1, largest), Math.min(8, grow));
            for (int i = 0; i < c.length; i += 2) {
                c[i] = box[0] + (c[i] - box[0]) * grow;
                c[i + 1] = box[1] + (c[i + 1] - box[1]) * grow;
            }
        } else if (kind == BOX) {
            int opposite = (handle + 2) % 4, next = (handle + 1) % 4, before = (handle + 3) % 4;
            float ox = corners[opposite * 2], oy = corners[opposite * 2 + 1];
            float[] along = unit(corners[next * 2] - ox, corners[next * 2 + 1] - oy);
            float[] across = unit(corners[before * 2] - ox, corners[before * 2 + 1] - oy);
            float w = Math.max(SMALLEST, (x - ox) * along[0] + (y - oy) * along[1]);
            float h = Math.max(SMALLEST, (x - ox) * across[0] + (y - oy) * across[1]);
            if (Math.abs(w - h) < 0.05f * Math.max(w, h)) w = h = (w + h) / 2;
            c[next * 2] = ox + along[0] * w;
            c[next * 2 + 1] = oy + along[1] * w;
            c[before * 2] = ox + across[0] * h;
            c[before * 2 + 1] = oy + across[1] * h;
            c[handle * 2] = ox + along[0] * w + across[0] * h;
            c[handle * 2 + 1] = oy + along[1] * w + across[1] * h;
        } else {
            float[] to = rightened(c, handle, x, y);
            c[handle * 2] = to[0];
            c[handle * 2 + 1] = to[1];
        }
        float[] out = new float[c.length + (closed ? 2 : 0)];
        System.arraycopy(c, 0, out, 0, c.length);
        if (closed) {
            out[c.length] = c[0];
            out[c.length + 1] = c[1];
        }
        return made(Shapes.dense(out));
    }

    /** The angle at {@code b} between the lines to {@code a} and {@code c}, in degrees (0 to 180). */
    static double angle(float ax, float ay, float bx, float by, float cx, float cy) {
        double ux = ax - bx, uy = ay - by, vx = cx - bx, vy = cy - by;
        double len = Math.hypot(ux, uy) * Math.hypot(vx, vy);
        if (len < 1e-6) return 0;
        return Math.toDegrees(Math.acos(Math.max(-1, Math.min(1, (ux * vx + uy * vy) / len))));
    }

    /**
     * Where a pulled corner of a four-sided shape goes. Within {@link #SNAP} degrees of a right angle at the corner itself, or at
     * the corner on either side of it, it is drawn to the nearest place where that angle is exact; a
     * rectangle that is only one corner out is therefore finished by pulling that corner. Elsewhere it
     * stays where the finger put it.
     */
    private float[] rightened(float[] c, int handle, float x, float y) {
        snapped = false;
        int n = c.length / 2;
        // Only a four-sided shape: other polygons are not trying to have right angles.
        if (!closed || n != 4) return new float[]{x, y};
        int prev = (handle + n - 1) % n, next = (handle + 1) % n;
        float px = c[prev * 2], py = c[prev * 2 + 1], nx = c[next * 2], ny = c[next * 2 + 1];
        // The corner itself: on the circle that has its two neighbours at the ends of a diameter.
        double own = Math.abs(angle(px, py, x, y, nx, ny) - 90);
        // A neighbour: the pulled corner must lie on the line that is square to that neighbour's other side.
        float[] side = {Float.NaN, Float.NaN, Float.NaN, Float.NaN};
        double[] err = {1e9, 1e9};
        boolean hasPrev = closed || prev > 0, hasNext = closed || next < n - 1;
        if (hasPrev) {
            int far = (prev + n - 1) % n;
            side[0] = c[far * 2];
            side[1] = c[far * 2 + 1];
            err[0] = Math.abs(angle(side[0], side[1], px, py, x, y) - 90);
        }
        if (hasNext) {
            int far = (next + 1) % n;
            side[2] = c[far * 2];
            side[3] = c[far * 2 + 1];
            err[1] = Math.abs(angle(side[2], side[3], nx, ny, x, y) - 90);
        }
        if (err[0] <= SNAP && err[1] <= SNAP) {
            float[] both = squareCorner(px, py, side[0], side[1], nx, ny, side[2], side[3]);
            if (both != null) {
                snapped = true;
                return both;
            }
        }
        if (err[0] <= SNAP && err[0] <= err[1] && err[0] <= own) {
            snapped = true;
            return squareOff(px, py, side[0], side[1], x, y);
        }
        if (err[1] <= SNAP && err[1] <= own) {
            snapped = true;
            return squareOff(nx, ny, side[2], side[3], x, y);
        }
        if (own <= SNAP) {
            float mx = (px + nx) / 2, my = (py + ny) / 2, r = (float) Math.hypot(px - nx, py - ny) / 2;
            double d = Math.hypot(x - mx, y - my);
            if (d > 1e-3 && r > 1e-3) {
                snapped = true;
                return new float[]{(float) (mx + (x - mx) * r / d), (float) (my + (y - my) * r / d)};
            }
        }
        return new float[]{x, y};
    }

    /** The point nearest (x, y) on the line through {@code (bx, by)} that is square to the side from {@code (ax, ay)}. */
    private static float[] squareOff(float bx, float by, float ax, float ay, float x, float y) {
        float[] along = unit(bx - ax, by - ay);
        float dot = (x - bx) * along[0] + (y - by) * along[1];
        return new float[]{x - along[0] * dot, y - along[1] * dot};
    }

    /** Where the two lines square to the sides at both neighbours cross, or null if they are parallel. */
    private static float[] squareCorner(float px, float py, float pax, float pay, float nx, float ny, float nax, float nay) {
        float[] u = unit(px - pax, py - pay), v = unit(nx - nax, ny - nay);
        // p + s*(-u.y, u.x) = n + t*(-v.y, v.x)
        float dx = nx - px, dy = ny - py, a = -u[1], b = u[0], cc = -v[1], d = v[0];
        float det = a * -d - b * -cc;
        if (Math.abs(det) < 1e-4f) return null;
        float s = (dx * -d - dy * -cc) / det;
        return new float[]{px + a * s, py + b * s};
    }

    /**
     * One entry per corner that has two sides: x and y of a spot just inside it, then the angle between its
     * two lines in degrees. Empty for an oval.
     */
    float[] angleLabels(float away) {
        if (kind == OVAL) return new float[0];
        int n = corners.length / 2;
        float[] out = new float[n * 3];
        int count = 0;
        for (int i = 0; i < n; i++) {
            if (!closed && (i == 0 || i == n - 1)) continue;
            int p = (i + n - 1) % n, q = (i + 1) % n;
            float x = corners[i * 2], y = corners[i * 2 + 1];
            float[] u = unit(corners[p * 2] - x, corners[p * 2 + 1] - y), v = unit(corners[q * 2] - x, corners[q * 2 + 1] - y);
            float bx = u[0] + v[0], by = u[1] + v[1];
            if (Math.hypot(bx, by) < 0.05) {
                bx = -u[1];
                by = u[0];
            }
            float[] in = unit(bx, by);
            out[count * 3] = x + in[0] * away;
            out[count * 3 + 1] = y + in[1] * away;
            out[count * 3 + 2] = (float) angle(corners[p * 2], corners[p * 2 + 1], x, y, corners[q * 2], corners[q * 2 + 1]);
            count++;
        }
        return java.util.Arrays.copyOf(out, count * 3);
    }

    /** The corner of the box opposite the one pulled stays where it is. */
    private Stroke pullOval(int handle, float x, float y) {
        float sx = (handle & 1) == 0 ? -1 : 1, sy = handle < 2 ? -1 : 1;
        float cos = (float) Math.cos(tilt), sin = (float) Math.sin(tilt);
        float ox = cx - sx * a * cos + sy * b * sin, oy = cy - sx * a * sin - sy * b * cos;
        float w = Math.max(SMALLEST, sx * ((x - ox) * cos + (y - oy) * sin));
        float h = Math.max(SMALLEST, sy * (-(x - ox) * sin + (y - oy) * cos));
        if (Math.abs(w - h) < 0.08f * Math.max(w, h)) w = h = (w + h) / 2; // A circle was meant.
        float na = w / 2, nb = h / 2;
        float mx = ox + sx * na * cos - sy * nb * sin, my = oy + sx * na * sin + sy * nb * cos;
        return made(Shapes.ring(mx, my, na, nb, tilt));
    }

    private static float[] unit(float x, float y) {
        float length = (float) Math.max(1e-3, Math.hypot(x, y));
        return new float[]{x / length, y / length};
    }

    private Stroke made(float[] points) {
        Stroke s = stroke.like();
        for (int i = 0; i < points.length; i += 2) s.add(points[i], points[i + 1], 0.15f);
        return s;
    }
}
