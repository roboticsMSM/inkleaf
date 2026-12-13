package com.inkleaf.notes;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** "One stroke": reads a hand-drawn line as the shape it was meant to be. Plain geometry. */
final class Shapes {
    static final int NONE = 0, LINE = 1, CURVE_LINE = 2, TRIANGLE = 3, RECTANGLE = 4, ELLIPSE = 5, POLYGON = 6;
    /** Points of an ideal outline lie about this far apart, so erasing and selecting work on it. */
    private static final float SPACING = 8;
    /** How many even points stand for an outline when its corners are looked for. */
    private static final int AROUND = 72;

    static final class Fit {
        final int kind;
        /** x, y pairs. */
        final float[] points;

        Fit(int kind, float[] points) {
            this.kind = kind;
            this.points = points;
        }
    }

    /** The ideal shape for what was drawn, or null when it looks like none. */
    static Fit fit(Stroke s) {
        int n = s.size();
        if (n < 3) return null;
        float[] x = new float[n], y = new float[n];
        for (int i = 0; i < n; i++) {
            x[i] = s.x(i);
            y[i] = s.y(i);
        }
        float[] b = s.bounds();
        float diag = (float) Math.hypot(b[2] - b[0], b[3] - b[1]);
        if (diag < 30) return null;
        float length = 0;
        for (int i = 1; i < n; i++) length += dist(x[i - 1], y[i - 1], x[i], y[i]);
        float gap = dist(x[0], y[0], x[n - 1], y[n - 1]);
        boolean closed = gap < 0.18f * length && gap < 0.35f * diag;
        if (!closed) {
            float chord = gap, off = 0;
            for (int i = 0; i < n; i++) off = Math.max(off, away(x[i], y[i], x[0], y[0], x[n - 1], y[n - 1]));
            if (off < 0.07f * chord && length < 1.2f * chord) return line(x[0], y[0], x[n - 1], y[n - 1]);
            List<Integer> corners = simplify(x, y, Math.max(8, 0.06f * diag));
            // A few straight runs, such as an arrow or a zigzag; anything busier stays as drawn.
            if (corners.size() >= 3 && corners.size() <= 6 && straightRuns(x, y, corners)) {
                float[] out = new float[corners.size() * 2];
                for (int i = 0; i < corners.size(); i++) {
                    out[i * 2] = x[corners.get(i)];
                    out[i * 2 + 1] = y[corners.get(i)];
                }
                return new Fit(CURVE_LINE, dense(out));
            }
            return null;
        }
        float[] oval = oval(x, y);
        List<float[]> corners = corners(x, y, diag);
        float polyError = corners.size() >= 3 ? outlineError(x, y, corners) / diag : 1;
        float ovalError = oval[5];
        if (corners.size() == 3 && polyError < 0.035f && polyError * 2.5f < ovalError) return polygon(TRIANGLE, corners);
        if (corners.size() == 4 && polyError < 0.045f && polyError * 2.5f < ovalError) {
            if (squareCornered(corners)) return rectangle(x, y);
            return polygon(POLYGON, corners);
        }
        // Before "round": a hexagon is close enough to a circle to be taken for one.
        Fit ring = sided(x, y);
        if (ring == null) ring = regular(x, y, ovalError);
        if (ring != null) return ring;
        if (ovalError < 0.11f) return ellipse(oval);
        if (corners.size() >= 3 && corners.size() <= 8 && polyError < 0.04f) {
            return polygon(corners.size() == 3 ? TRIANGLE : POLYGON, corners);
        }
        return null;
    }

    private static float dist(float ax, float ay, float bx, float by) {
        return (float) Math.hypot(bx - ax, by - ay);
    }

    private static float away(float px, float py, float ax, float ay, float bx, float by) {
        float dx = bx - ax, dy = by - ay, len = dx * dx + dy * dy;
        float t = len == 0 ? 0 : Math.max(0, Math.min(1, ((px - ax) * dx + (py - ay) * dy) / len));
        return dist(px, py, ax + t * dx, ay + t * dy);
    }

    private static Fit line(float x0, float y0, float x1, float y1) {
        double angle = Math.toDegrees(Math.atan2(y1 - y0, x1 - x0));
        // Nearly level or upright is meant to be exactly so.
        if (Math.abs(angle) < 5 || Math.abs(angle) > 175) {
            y0 = y1 = (y0 + y1) / 2;
        } else if (Math.abs(Math.abs(angle) - 90) < 5) {
            x0 = x1 = (x0 + x1) / 2;
        }
        return new Fit(LINE, dense(new float[]{x0, y0, x1, y1}));
    }

    /** Ramer-Douglas-Peucker: the indexes of the points that matter. */
    private static List<Integer> simplify(float[] x, float[] y, float tolerance) {
        boolean[] keep = new boolean[x.length];
        keep[0] = keep[x.length - 1] = true;
        split(x, y, 0, x.length - 1, tolerance, keep);
        List<Integer> out = new ArrayList<>();
        for (int i = 0; i < x.length; i++) if (keep[i]) out.add(i);
        return out;
    }

    private static void split(float[] x, float[] y, int from, int to, float tolerance, boolean[] keep) {
        float worst = 0;
        int at = -1;
        for (int i = from + 1; i < to; i++) {
            float d = away(x[i], y[i], x[from], y[from], x[to], y[to]);
            if (d > worst) {
                worst = d;
                at = i;
            }
        }
        if (at < 0 || worst <= tolerance) return;
        keep[at] = true;
        split(x, y, from, at, tolerance, keep);
        split(x, y, at, to, tolerance, keep);
    }

    private static boolean straightRuns(float[] x, float[] y, List<Integer> corners) {
        for (int c = 1; c < corners.size(); c++) {
            int from = corners.get(c - 1), to = corners.get(c);
            float way = 0;
            for (int i = from + 1; i <= to; i++) way += dist(x[i - 1], y[i - 1], x[i], y[i]);
            if (way > 1.12f * dist(x[from], y[from], x[to], y[to]) + 4) return false;
        }
        return true;
    }

    /** The corners of a closed outline, wherever along it the pen happened to start. */
    private static List<float[]> corners(float[] x, float[] y, float diag) {
        int n = x.length, far = 0;
        float best = -1;
        for (int i = 0; i < n; i++) {
            float d = dist(x[0], y[0], x[i], y[i]);
            if (d > best) {
                best = d;
                far = i;
            }
        }
        // Start the walk at the point furthest from the pen-down spot: that one is a real corner.
        float[] rx = new float[n + 1], ry = new float[n + 1];
        for (int i = 0; i <= n; i++) {
            rx[i] = x[(far + i) % n];
            ry[i] = y[(far + i) % n];
        }
        List<Integer> idx = simplify(rx, ry, 0.075f * diag);
        List<float[]> out = new ArrayList<>();
        for (int i = 0; i < idx.size() - 1; i++) out.add(new float[]{rx[idx.get(i)], ry[idx.get(i)]});
        // Drop points that are close to a neighbour or barely turn.
        boolean changed = true;
        while (changed && out.size() > 3) {
            changed = false;
            for (int i = 0; i < out.size(); i++) {
                float[] a = out.get((i + out.size() - 1) % out.size()), p = out.get(i), c = out.get((i + 1) % out.size());
                if (dist(a[0], a[1], p[0], p[1]) < 0.12f * diag || away(p[0], p[1], a[0], a[1], c[0], c[1]) < 0.06f * diag) {
                    out.remove(i);
                    changed = true;
                    break;
                }
            }
        }
        return out;
    }

    private static float outlineError(float[] x, float[] y, List<float[]> corners) {
        float sum = 0;
        for (int i = 0; i < x.length; i++) {
            float near = Float.MAX_VALUE;
            for (int c = 0; c < corners.size(); c++) {
                float[] a = corners.get(c), b = corners.get((c + 1) % corners.size());
                near = Math.min(near, away(x[i], y[i], a[0], a[1], b[0], b[1]));
            }
            sum += near;
        }
        return sum / x.length;
    }

    /** {centre x, centre y, half-width, half-height, tilt, how badly the points miss it}. */
    private static float[] oval(float[] x, float[] y) {
        // Points are evened out along the line first, so slow parts do not pull the fit.
        float[] even = resample(x, y, 64);
        int n = even.length / 2;
        float cx = 0, cy = 0;
        for (int i = 0; i < n; i++) {
            cx += even[i * 2] / n;
            cy += even[i * 2 + 1] / n;
        }
        float xx = 0, yy = 0, xy = 0;
        for (int i = 0; i < n; i++) {
            float dx = even[i * 2] - cx, dy = even[i * 2 + 1] - cy;
            xx += dx * dx;
            yy += dy * dy;
            xy += dx * dy;
        }
        double tilt = 0.5 * Math.atan2(2 * xy, xx - yy);
        // Nearly round things have no meaningful axis; nearly level ones are meant level.
        double spread = Math.hypot(xx - yy, 2 * xy) / Math.max(1, xx + yy);
        if (spread < 0.12 || Math.abs(tilt) < Math.toRadians(9)) tilt = 0;
        else if (Math.abs(Math.abs(tilt) - Math.PI / 2) < Math.toRadians(9)) tilt = Math.PI / 2;
        float cos = (float) Math.cos(tilt), sin = (float) Math.sin(tilt);
        float minU = Float.MAX_VALUE, maxU = -Float.MAX_VALUE, minV = Float.MAX_VALUE, maxV = -Float.MAX_VALUE;
        for (int i = 0; i < n; i++) {
            float dx = even[i * 2] - cx, dy = even[i * 2 + 1] - cy;
            float u = dx * cos + dy * sin, v = -dx * sin + dy * cos;
            minU = Math.min(minU, u);
            maxU = Math.max(maxU, u);
            minV = Math.min(minV, v);
            maxV = Math.max(maxV, v);
        }
        float a = Math.max(1, (maxU - minU) / 2), b = Math.max(1, (maxV - minV) / 2);
        float mu = (maxU + minU) / 2, mv = (maxV + minV) / 2;
        cx += mu * cos - mv * sin;
        cy += mu * sin + mv * cos;
        float miss = 0;
        for (int i = 0; i < n; i++) {
            float dx = even[i * 2] - cx, dy = even[i * 2 + 1] - cy;
            float u = dx * cos + dy * sin, v = -dx * sin + dy * cos;
            miss += Math.abs((float) Math.hypot(u / a, v / b) - 1) / n;
        }
        return new float[]{cx, cy, a, b, (float) tilt, miss};
    }

    /**
     * A five- or six-sided ring, or null. A hand draws these with uneven sides, soft corners and often
     * a little tail, so the corners are first found wherever they are; the ring is taken when such an
     * outline follows the pen much better than an oval does, and comes out with equal sides.
     */
    private static Fit sided(float[] allX, float[] allY) {
        float[][] loop = withoutTails(allX, allY);
        float[] x = loop[0], y = loop[1];
        if (x.length < 6) return null;
        float[] closedX = Arrays.copyOf(x, x.length + 1), closedY = Arrays.copyOf(y, y.length + 1);
        closedX[x.length] = x[0];
        closedY[y.length] = y[0];
        float[] p = resample(closedX, closedY, AROUND);
        float cx = 0, cy = 0, size = 0;
        for (int i = 0; i < AROUND; i++) {
            cx += p[i * 2] / AROUND;
            cy += p[i * 2 + 1] / AROUND;
        }
        for (int i = 0; i < AROUND; i++) size += dist(cx, cy, p[i * 2], p[i * 2 + 1]) / AROUND;
        int[] five = new int[5], six = new int[6];
        float miss5 = corneredMiss(p, five) / size, miss6 = corneredMiss(p, six) / size;
        // Five is preferred when it does nearly as well: six can always put a spare corner on a side.
        boolean fiveFirst = miss5 < 1.25f * miss6;
        List<float[]> corners = realCorners(p, fiveFirst ? five : six);
        float miss = fiveFirst ? miss5 : miss6;
        if (corners == null) {
            corners = realCorners(p, fiveFirst ? six : five);
            miss = fiveFirst ? miss6 : miss5;
        }
        if (corners == null || miss > 0.045f || miss > 0.75f * oval(x, y)[5]) return null;
        int sides = corners.size();

        float left = Float.MAX_VALUE, right = -Float.MAX_VALUE, top = Float.MAX_VALUE, bottom = -Float.MAX_VALUE;
        for (float[] c : corners) {
            left = Math.min(left, c[0]);
            right = Math.max(right, c[0]);
            top = Math.min(top, c[1]);
            bottom = Math.max(bottom, c[1]);
        }
        float shape = (right - left) / Math.max(1, bottom - top);
        // Much longer one way than the other is a loop round something, not a ring.
        if (shape < 0.68f || shape > 1.48f) return null;

        double[] angle = new double[AROUND], radius = new double[AROUND];
        for (int i = 0; i < AROUND; i++) {
            angle[i] = Math.atan2(p[i * 2 + 1] - cy, p[i * 2] - cx);
            radius[i] = Math.hypot(p[i * 2] - cx, p[i * 2 + 1] - cy);
        }
        double best = Double.MAX_VALUE, phase = 0, out = 0;
        for (int degrees = 0; degrees < 360 / sides; degrees += 2) {
            double[] fit = ring(angle, radius, sides, Math.toRadians(degrees));
            if (fit[1] < best) {
                best = fit[1];
                out = fit[0];
                phase = degrees;
            }
        }
        // A corner nearly straight up or down, or a side nearly level, is meant to be exactly so.
        double step = 180.0 / sides;
        double nearest = -90 + Math.round((phase + 90) / step) * step;
        if (Math.abs(phase - nearest) < (sides == 6 ? 16 : 11)) phase = nearest;
        float[] points = new float[(sides + 1) * 2];
        for (int i = 0; i <= sides; i++) {
            double a = Math.toRadians(phase + 360.0 * i / sides);
            points[i * 2] = cx + (float) (Math.cos(a) * out);
            points[i * 2 + 1] = cy + (float) (Math.sin(a) * out);
        }
        return new Fit(POLYGON, dense(points));
    }

    /** The corners at these points, or null unless every one really turns and no side is a stub. */
    private static List<float[]> realCorners(float[] p, int[] at) {
        int sides = at.length;
        List<float[]> corners = new ArrayList<>();
        for (int i : at) corners.add(new float[]{p[i * 2], p[i * 2 + 1]});
        float round = 0, shortest = Float.MAX_VALUE;
        for (int i = 0; i < sides; i++) {
            float[] a = corners.get(i), b = corners.get((i + 1) % sides), c = corners.get((i + 2) % sides);
            float side = dist(a[0], a[1], b[0], b[1]);
            round += side;
            shortest = Math.min(shortest, side);
            double turn = Math.atan2(c[1] - b[1], c[0] - b[0]) - Math.atan2(b[1] - a[1], b[0] - a[0]);
            if (Math.abs(Math.atan2(Math.sin(turn), Math.cos(turn))) < Math.toRadians(25)) return null;
        }
        return shortest < 0.4f * round / sides ? null : corners;
    }

    /** Cuts off what was drawn past the place where the outline meets itself. */
    private static float[][] withoutTails(float[] x, float[] y) {
        int n = x.length;
        float[] walked = new float[n];
        for (int i = 1; i < n; i++) walked[i] = walked[i - 1] + dist(x[i - 1], y[i - 1], x[i], y[i]);
        float total = walked[n - 1], best = Float.MAX_VALUE;
        int from = 0, to = n - 1;
        for (int i = 0; i < n && walked[i] <= total * 0.22f; i++) {
            for (int j = n - 1; j >= 0 && walked[j] >= total * 0.78f; j--) {
                // Of places equally close, the one that cuts off less.
                float d = dist(x[i], y[i], x[j], y[j]) + 0.02f * (walked[i] + total - walked[j]);
                if (d < best) {
                    best = d;
                    from = i;
                    to = j;
                }
            }
        }
        return new float[][]{Arrays.copyOfRange(x, from, to + 1), Arrays.copyOfRange(y, from, to + 1)};
    }

    /**
     * How far, on average, points evenly round an outline miss the best polygon with as many corners as
     * {@code at} has room for, its corners among those points; {@code at} is filled with them.
     */
    private static float corneredMiss(float[] p, int[] at) {
        int n = p.length / 2, half = n / 2, sides = at.length;
        float[][] side = new float[n][half + 1];
        for (int i = 0; i < n; i++) {
            for (int length = 1; length <= half; length++) {
                int j = (i + length) % n;
                for (int k = 1; k < length; k++) {
                    int q = (i + k) % n;
                    side[i][length] += away(p[q * 2], p[q * 2 + 1], p[i * 2], p[i * 2 + 1], p[j * 2], p[j * 2 + 1]);
                }
            }
        }
        float best = Float.MAX_VALUE;
        float[][] cost = new float[sides + 1][n + 1];
        int[][] from = new int[sides + 1][n + 1];
        // One corner must lie in the first third of the way round, whichever it is.
        for (int start = 0; start < n / 3; start++) {
            for (float[] row : cost) Arrays.fill(row, Float.MAX_VALUE);
            cost[0][0] = 0;
            for (int c = 1; c <= sides; c++) {
                for (int k = c; k <= n; k++) {
                    for (int j = Math.max(c - 1, k - half); j < k; j++) {
                        if (cost[c - 1][j] == Float.MAX_VALUE) continue;
                        float total = cost[c - 1][j] + side[(start + j) % n][k - j];
                        if (total < cost[c][k]) {
                            cost[c][k] = total;
                            from[c][k] = j;
                        }
                    }
                }
            }
            if (cost[sides][n] < best) {
                best = cost[sides][n];
                for (int c = sides, k = n; c > 0; c--) {
                    k = from[c][k];
                    at[c - 1] = (start + k) % n;
                }
            }
        }
        return best / n;
    }

    /**
     * A five- or six-sided ring with equal sides, or null. The outline is matched against such a ring
     * a circle and the best oval; the ring wins only when it follows the pen better than either.
     */
    private static Fit regular(float[] x, float[] y, float ovalError) {
        float[] even = resample(x, y, 96);
        int n = even.length / 2;
        float left = Float.MAX_VALUE, right = -Float.MAX_VALUE, top = Float.MAX_VALUE, bottom = -Float.MAX_VALUE;
        float cx = 0, cy = 0;
        for (int i = 0; i < n; i++) {
            float px = even[i * 2], py = even[i * 2 + 1];
            cx += px / n;
            cy += py / n;
            left = Math.min(left, px);
            right = Math.max(right, px);
            top = Math.min(top, py);
            bottom = Math.max(bottom, py);
        }
        // Something much wider than tall, or taller than wide, was not meant to have equal sides.
        float shape = (right - left) / Math.max(1, bottom - top);
        if (shape < 0.72f || shape > 1.38f) return null;
        double[] angle = new double[n], radius = new double[n];
        for (int i = 0; i < n; i++) {
            angle[i] = Math.atan2(even[i * 2 + 1] - cy, even[i * 2] - cx);
            radius[i] = Math.hypot(even[i * 2] - cx, even[i * 2 + 1] - cy);
        }
        double round = ring(angle, radius, 0, 0)[1];
        int corners = 0;
        double best = Double.MAX_VALUE, phase = 0, size = 0;
        for (int sides = 5; sides <= 6; sides++) {
            for (int degrees = 0; degrees < 360 / sides; degrees += 2) {
                double[] fit = ring(angle, radius, sides, Math.toRadians(degrees));
                if (fit[1] < best) {
                    best = fit[1];
                    size = fit[0];
                    corners = sides;
                    phase = degrees;
                }
            }
        }
        if (best > 0.06 || best > 0.9 * Math.min(round, ovalError)) return null;
        // A corner nearly straight up or down, or a side nearly level, is meant to be exactly so.
        double step = 180.0 / corners;
        double nearest = -90 + Math.round((phase + 90) / step) * step;
        if (Math.abs(phase - nearest) < 11) phase = nearest;
        float[] out = new float[(corners + 1) * 2];
        for (int i = 0; i <= corners; i++) {
            double a = Math.toRadians(phase + 360.0 * i / corners);
            out[i * 2] = cx + (float) (Math.cos(a) * size);
            out[i * 2 + 1] = cy + (float) (Math.sin(a) * size);
        }
        return new Fit(POLYGON, dense(out));
    }

    /**
     * The best size of a ring of {@code sides} equal sides (0 for a circle) turned by {@code phase},
     * through points given from its middle, and how far they miss it on average as a part of that size.
     */
    private static double[] ring(double[] angle, double[] radius, int sides, double phase) {
        int n = angle.length;
        double[] shape = new double[n];
        double over = 0, under = 0;
        for (int i = 0; i < n; i++) {
            shape[i] = 1;
            if (sides > 0) {
                double arc = 2 * Math.PI / sides, along = (angle[i] - phase) % arc;
                if (along < 0) along += arc;
                shape[i] = Math.cos(arc / 2) / Math.cos(along - arc / 2);
            }
            over += radius[i] * shape[i];
            under += shape[i] * shape[i];
        }
        double size = over / under, miss = 0;
        for (int i = 0; i < n; i++) miss += Math.abs(radius[i] - size * shape[i]) / n;
        return new double[]{size, miss / Math.max(1, size)};
    }

    private static float[] resample(float[] x, float[] y, int count) {
        float total = 0;
        for (int i = 1; i < x.length; i++) total += dist(x[i - 1], y[i - 1], x[i], y[i]);
        float[] out = new float[count * 2];
        float walked = 0;
        int i = 1;
        for (int k = 0; k < count; k++) {
            float want = total * k / count;
            while (i < x.length - 1 && walked + dist(x[i - 1], y[i - 1], x[i], y[i]) < want) {
                walked += dist(x[i - 1], y[i - 1], x[i], y[i]);
                i++;
            }
            float step = dist(x[i - 1], y[i - 1], x[i], y[i]);
            float t = step == 0 ? 0 : (want - walked) / step;
            out[k * 2] = x[i - 1] + (x[i] - x[i - 1]) * t;
            out[k * 2 + 1] = y[i - 1] + (y[i] - y[i - 1]) * t;
        }
        return out;
    }

    private static Fit ellipse(float[] o) {
        float a = o[2], b = o[3];
        if (Math.max(a, b) < 1.18f * Math.min(a, b)) a = b = (a + b) / 2; // A circle was meant.
        return new Fit(ELLIPSE, ring(o[0], o[1], a, b, o[4]));
    }

    /** The points of an ellipse, evenly spread in angle, the first repeated at the end. */
    static float[] ring(float cx, float cy, float a, float b, float tilt) {
        float cos = (float) Math.cos(tilt), sin = (float) Math.sin(tilt);
        int steps = Math.max(32, (int) (Math.PI * (a + b) / SPACING));
        float[] out = new float[(steps + 1) * 2];
        for (int i = 0; i <= steps; i++) {
            double t = 2 * Math.PI * i / steps;
            float u = (float) Math.cos(t) * a, v = (float) Math.sin(t) * b;
            out[i * 2] = cx + u * cos - v * sin;
            out[i * 2 + 1] = cy + u * sin + v * cos;
        }
        return out;
    }

    private static boolean squareCornered(List<float[]> c) {
        for (int i = 0; i < 4; i++) {
            float[] a = c.get((i + 3) % 4), p = c.get(i), b = c.get((i + 1) % 4);
            float ux = a[0] - p[0], uy = a[1] - p[1], vx = b[0] - p[0], vy = b[1] - p[1];
            double cos = (ux * vx + uy * vy) / Math.max(1e-3, Math.hypot(ux, uy) * Math.hypot(vx, vy));
            if (Math.abs(Math.toDegrees(Math.acos(Math.max(-1, Math.min(1, cos)))) - 90) > 22) return false;
        }
        return true;
    }

    /** The tightest box around the points, at whatever tilt makes it smallest. */
    private static Fit rectangle(float[] x, float[] y) {
        float[] best = null;
        float smallest = Float.MAX_VALUE;
        for (int degrees = -44; degrees <= 45; degrees++) {
            // A preference for level: a tilt must earn at least a few per cent to be taken.
            double a = Math.toRadians(degrees);
            float cos = (float) Math.cos(a), sin = (float) Math.sin(a);
            float minU = Float.MAX_VALUE, maxU = -Float.MAX_VALUE, minV = Float.MAX_VALUE, maxV = -Float.MAX_VALUE;
            for (int i = 0; i < x.length; i++) {
                float u = x[i] * cos + y[i] * sin, v = -x[i] * sin + y[i] * cos;
                minU = Math.min(minU, u);
                maxU = Math.max(maxU, u);
                minV = Math.min(minV, v);
                maxV = Math.max(maxV, v);
            }
            float area = (maxU - minU) * (maxV - minV) * (Math.abs(degrees) <= 8 ? 1 : 1.04f);
            if (area < smallest) {
                smallest = area;
                best = new float[]{cos, sin, minU, maxU, minV, maxV, degrees};
            }
        }
        float cos = best[0], sin = best[1], u0 = best[2], u1 = best[3], v0 = best[4], v1 = best[5];
        if (Math.abs(best[6]) <= 8) {
            float midX = (u0 + u1) / 2 * cos - (v0 + v1) / 2 * sin, midY = (u0 + u1) / 2 * sin + (v0 + v1) / 2 * cos;
            float w = u1 - u0, h = v1 - v0;
            cos = 1;
            sin = 0;
            u0 = midX - w / 2;
            u1 = midX + w / 2;
            v0 = midY - h / 2;
            v1 = midY + h / 2;
        }
        float w = u1 - u0, h = v1 - v0;
        if (Math.max(w, h) < 1.12f * Math.min(w, h)) { // A square was meant.
            float side = (w + h) / 2, mu = (u0 + u1) / 2, mv = (v0 + v1) / 2;
            u0 = mu - side / 2;
            u1 = mu + side / 2;
            v0 = mv - side / 2;
            v1 = mv + side / 2;
        }
        float[] uv = {u0, v0, u1, v0, u1, v1, u0, v1, u0, v0};
        float[] out = new float[uv.length];
        for (int i = 0; i < uv.length; i += 2) {
            out[i] = uv[i] * cos - uv[i + 1] * sin;
            out[i + 1] = uv[i] * sin + uv[i + 1] * cos;
        }
        return new Fit(RECTANGLE, dense(out));
    }

    private static Fit polygon(int kind, List<float[]> corners) {
        float[] out = new float[(corners.size() + 1) * 2];
        for (int i = 0; i <= corners.size(); i++) {
            float[] c = corners.get(i % corners.size());
            out[i * 2] = c[0];
            out[i * 2 + 1] = c[1];
        }
        return new Fit(kind, dense(out));
    }

    /** Fills each straight side with points, keeping the corners exactly. */
    static float[] dense(float[] corners) {
        List<float[]> out = new ArrayList<>();
        out.add(new float[]{corners[0], corners[1]});
        for (int i = 2; i < corners.length; i += 2) {
            float ax = corners[i - 2], ay = corners[i - 1], bx = corners[i], by = corners[i + 1];
            int steps = Math.max(1, Math.round(dist(ax, ay, bx, by) / SPACING));
            for (int k = 1; k <= steps; k++) {
                out.add(new float[]{ax + (bx - ax) * k / steps, ay + (by - ay) * k / steps});
            }
        }
        float[] flat = new float[out.size() * 2];
        for (int i = 0; i < out.size(); i++) {
            flat[i * 2] = out.get(i)[0];
            flat[i * 2 + 1] = out.get(i)[1];
        }
        return flat;
    }
}
