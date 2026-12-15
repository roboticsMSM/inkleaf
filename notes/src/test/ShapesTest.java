package com.inkleaf.notes;

import java.util.Random;

/** Hand-drawn shapes, wobbly on purpose, should be read as what they were meant to be. */
public final class ShapesTest {
    private static int failed;
    private static final Random RANDOM = new Random(7);

    private static void check(boolean ok, String what) {
        System.out.println((ok ? "pass  " : "FAIL  ") + what);
        if (!ok) failed++;
    }

    private static void chemistry() {
        boolean drawn = true;
        for (String name : Chem.NAMES) {
            java.util.List<float[]> lines = Chem.lines(name);
            if (lines.isEmpty()) drawn = false;
            for (float[] line : lines) {
                if (line.length < 4 || line.length % 2 != 0) drawn = false;
                for (float v : line) if (!(Math.abs(v) < 3)) drawn = false;
            }
        }
        check(drawn, "every chemistry shape is made of lines of a sensible size");
        boolean even = true;
        java.util.List<float[]> hexagon = Chem.lines("Cyclohexane");
        for (float[] side : hexagon) if (Math.abs(Math.hypot(side[2] - side[0], side[3] - side[1]) - 1) > 0.001) even = false;
        check(even && hexagon.size() == 6, "a hexagon has six sides, each one bond long");
        check(Chem.lines("Benzene").size() == 9, "benzene has three double bonds");
        Stroke turned = path(0, 0, 100, 0).turned(Math.PI / 2, 0, 0);
        float[] b = turned.bounds();
        check(b[3] - b[1] > 80 && b[2] - b[0] < 30, "turning a level line a quarter makes it upright");
    }

    private static float wobble() {
        return (float) (RANDOM.nextGaussian() * 2.5);
    }

    private static Stroke path(float... xy) {
        Stroke s = new Stroke();
        for (int i = 2; i < xy.length; i += 2) {
            int steps = Math.max(2, (int) (Math.hypot(xy[i] - xy[i - 2], xy[i + 1] - xy[i - 1]) / 9));
            for (int k = 0; k < steps; k++) {
                float t = (float) k / steps;
                s.add(xy[i - 2] + (xy[i] - xy[i - 2]) * t + wobble(), xy[i - 1] + (xy[i + 1] - xy[i - 1]) * t + wobble(), 0.15f);
            }
        }
        s.add(xy[xy.length - 2], xy[xy.length - 1], 0.15f);
        return s;
    }

    private static Stroke oval(float a, float b, double tilt) {
        Stroke s = new Stroke();
        for (int i = 0; i <= 80; i++) {
            double t = 2 * Math.PI * i / 80 * 0.98;
            double u = Math.cos(t) * a, v = Math.sin(t) * b;
            s.add((float) (500 + u * Math.cos(tilt) - v * Math.sin(tilt)) + wobble(),
                    (float) (500 + u * Math.sin(tilt) + v * Math.cos(tilt)) + wobble(), 0.15f);
        }
        return s;
    }

    /** A hand-drawn ring: corners rounded off a little, sizes uneven, and the pen's wobble. */
    private static Stroke ring(int sides, float r, double from, double uneven, int soften) {
        float[] xy = new float[(sides + 1) * 2];
        for (int i = 0; i <= sides; i++) {
            double a = Math.toRadians(from + 360.0 * (i % sides) / sides);
            double size = r * (1 + uneven * Math.sin(i % sides * 2.7));
            xy[i * 2] = (float) (500 + Math.cos(a) * size);
            xy[i * 2 + 1] = (float) (500 + Math.sin(a) * size);
        }
        Stroke raw = new Stroke(), out = new Stroke();
        for (int i = 1; i <= sides; i++) {
            float ax = xy[i * 2 - 2], ay = xy[i * 2 - 1], bx = xy[i * 2], by = xy[i * 2 + 1];
            int steps = Math.max(2, (int) (Math.hypot(bx - ax, by - ay) / 6));
            for (int k = 0; k < steps; k++) {
                float t = (float) k / steps;
                raw.add(ax + (bx - ax) * t + wobble() / 2, ay + (by - ay) * t + wobble() / 2, 0.15f);
            }
        }
        raw.add(xy[0], xy[1], 0.15f);
        for (int i = 0; i < raw.size(); i++) {
            float sx = 0, sy = 0;
            int count = 0;
            for (int k = Math.max(0, i - soften); k <= Math.min(raw.size() - 1, i + soften); k++, count++) {
                sx += raw.x(k);
                sy += raw.y(k);
            }
            out.add(sx / count, sy / count, 0.15f);
        }
        return out;
    }

    /** How many corners the fitted outline turns at. */
    private static int turns(Shapes.Fit f) {
        if (f == null) return 0;
        float[] p = f.points;
        int n = p.length / 2 - 1, turns = 0;
        for (int i = 0; i < n; i++) {
            int a = (i + n - 1) % n, b = (i + 1) % n;
            double in = Math.atan2(p[i * 2 + 1] - p[a * 2 + 1], p[i * 2] - p[a * 2]);
            double out = Math.atan2(p[b * 2 + 1] - p[i * 2 + 1], p[b * 2] - p[i * 2]);
            double turn = Math.abs(Math.atan2(Math.sin(out - in), Math.cos(out - in)));
            if (turn > Math.toRadians(30)) turns++;
        }
        return turns;
    }

    private static void rings() {
        int hexagons = 0, pentagons = 0, circles = 0, tries = 0;
        for (double from : new double[]{-90, -60, -83, -100, 0}) {
            for (float r : new float[]{45, 90, 180}) {
                for (int soften = 0; soften <= 2; soften++) {
                    tries++;
                    if (turns(Shapes.fit(ring(6, r, from, 0.03, soften))) == 6) hexagons++;
                    if (turns(Shapes.fit(ring(5, r, from, 0.03, soften))) == 5) pentagons++;
                    // Round, but as a hand makes it: a little squashed and lumpy.
                    Stroke lumpy = new Stroke();
                    for (int i = 0; i <= 90; i++) {
                        double t = Math.toRadians(from + i * 3.95);
                        double size = r * (1 + 0.035 * Math.sin((2 + soften) * t + r));
                        lumpy.add((float) (500 + size * (0.94 + 0.06 * soften) * Math.cos(t)) + wobble() / 2,
                                (float) (500 + size * Math.sin(t)) + wobble() / 2, 0.15f);
                    }
                    if (kind(oval(r, r, from)) == Shapes.ELLIPSE && kind(lumpy) == Shapes.ELLIPSE) circles++;
                }
            }
        }
        System.out.println("      hexagons " + hexagons + ", pentagons " + pentagons + ", circles " + circles + " of " + tries);
        check(hexagons >= tries * 9 / 10, "a drawn hexagon becomes a hexagon");
        check(pentagons >= tries * 9 / 10, "a drawn pentagon becomes a pentagon");
        check(circles == tries, "a drawn circle stays a circle");
        // The size a benzene ring is drawn among writing.
        int small = 0;
        for (double from : new double[]{-90, -60, -83, -100, 0}) {
            for (float r : new float[]{28, 36}) {
                if (turns(Shapes.fit(ring(6, r, from, 0.02, 0))) == 6) small++;
                if (kind(oval(r, r, from)) != Shapes.ELLIPSE) small -= 10;
            }
        }
        System.out.println("      small hexagons " + small + " of 10");
        check(small >= 8, "a small hexagon becomes a hexagon, and a small circle stays round");
        Shapes.Fit flat = Shapes.fit(ring(6, 100, -85, 0.02, 1));
        int highest = 0;
        for (int i = 0; flat != null && i < flat.points.length; i += 2) {
            if (flat.points[i + 1] < flat.points[highest + 1]) highest = i;
        }
        check(flat != null && Math.abs(flat.points[highest] - 500) < 4, "a nearly upright hexagon is stood upright");
    }

    private static Stroke shape(float[] points) {
        Stroke s = new Stroke();
        s.tool = Stroke.SHAPE;
        for (int i = 0; i < points.length; i += 2) s.add(points[i], points[i + 1], 0.15f);
        return s;
    }

    private static boolean about(Stroke s, float left, float top, float right, float bottom) {
        float[] b = s.bounds();
        return Math.abs(b[0] - left) < 1.5f && Math.abs(b[1] - top) < 1.5f && Math.abs(b[2] - right) < 1.5f
                && Math.abs(b[3] - bottom) < 1.5f;
    }

    /** A ring as a hand really makes it: uneven sides, corners out of place, and a little tail. */
    private static void rough() {
        java.util.Random r = new java.util.Random(11);
        int good = 0, round = 0, tries = 0;
        for (int sides = 5; sides <= 6; sides++) {
            for (int k = 0; k < 30; k++) {
                float size = 35 + r.nextInt(80);
                double from = r.nextDouble() * 360, wide = 1 + r.nextDouble() * 0.3;
                float[] xy = new float[(sides + 1) * 2 + 2];
                for (int i = 0; i < sides; i++) {
                    double a = Math.toRadians(from + 360.0 * i / sides + r.nextGaussian() * 5);
                    double far = size * (1 + r.nextGaussian() * 0.08);
                    xy[i * 2] = (float) (500 + Math.cos(a) * far * wide);
                    xy[i * 2 + 1] = (float) (500 + Math.sin(a) * far);
                }
                xy[sides * 2] = xy[0];
                xy[sides * 2 + 1] = xy[1];
                // Past the start by a little.
                xy[sides * 2 + 2] = xy[0] + (xy[0] - xy[sides * 2 - 2]) * 0.12f;
                xy[sides * 2 + 3] = xy[1] + (xy[1] - xy[sides * 2 - 1]) * 0.12f;
                tries++;
                if (turns(Shapes.fit(path(xy))) == sides) good++;
                if (kind(oval((float) (size * wide), size, from)) == Shapes.ELLIPSE) round++;
            }
        }
        System.out.println("      rough rings " + good + ", ovals " + round + " of " + tries);
        check(good >= tries * 9 / 10, "an uneven hand-drawn ring keeps its corners");
        check(round == tries, "and ovals stay ovals");
    }

    /** A long loop round a word stays as it was written. */
    private static void loops() {
        java.util.Random r = new java.util.Random(3);
        int snapped = 0;
        for (int n = 0; n < 60; n++) {
            double size = 20 + r.nextInt(100);
            Stroke s = new Stroke();
            for (int i = 0; i <= 120; i++) {
                double t = 2 * Math.PI * i / 120;
                double x = 3 * Math.signum(Math.cos(t)) * Math.pow(Math.abs(Math.cos(t)), 0.7);
                double y = Math.sin(t) + 0.1 * Math.sin(3 * t);
                s.add((float) (500 + x * size + r.nextGaussian()), (float) (500 + y * size + r.nextGaussian()), 0.15f);
            }
            if (kind(s) == Shapes.POLYGON) snapped++;
        }
        check(snapped == 0, "a long loop round a word does not become a ring");
    }

    private static void squaring() {
        check(Math.abs(ShapeEdit.angle(100, 0, 0, 0, 0, 100) - 90) < 1e-6, "the angle between two lines is read off");
        ShapeEdit lopsided = ShapeEdit.of(shape(Shapes.dense(new float[]{100, 100, 300, 100, 300, 200, 112, 200, 100, 100})));
        check(lopsided != null && lopsided.kind == ShapeEdit.CORNERS, "a rectangle with a corner out is a four-sided shape");
        Stroke fixed = lopsided.pull(3, 104, 201);
        check(lopsided.snapped && about(fixed, 100, 100, 300, 200), "a corner pulled close to square is made square");
        check(ShapeEdit.of(fixed).kind == ShapeEdit.BOX, "and the shape is a rectangle again");
        check(ShapeEdit.of(fixed).angleLabels(10).length == 12, "each corner of it has an angle to show");
        Stroke loose = lopsided.pull(3, 160, 150);
        check(!lopsided.snapped, "a corner left far from square is not moved");
        ShapeEdit slanted = ShapeEdit.of(shape(Shapes.dense(new float[]{100, 100, 300, 100, 340, 200, 140, 200, 100, 100})));
        Stroke own = slanted.pull(2, 300, 203);
        check(slanted.snapped, "a corner near a right angle to its own sides is drawn to one");
        float[] c = ShapeEdit.of(own).angleLabels(0);
        boolean right = false;
        for (int i = 2; i < c.length; i += 3) if (Math.abs(c[i] - 90) < 0.01) right = true;
        check(right, "and its angle is exactly 90 degrees");
    }

    private static void adjusting() {
        ShapeEdit circle = ShapeEdit.of(shape(Shapes.ring(300, 300, 100, 100, 0)));
        check(circle != null && circle.kind == ShapeEdit.OVAL, "a circle is known again");
        Stroke wide = circle.pull(3, 600, 400);
        check(about(wide, 200, 200, 600, 400), "pulling a circle's dot sideways makes an oval, the far side staying put");
        check(ShapeEdit.of(wide).kind == ShapeEdit.OVAL, "and it can be adjusted again");
        for (float tilt : new float[]{0.3f, -0.7f, 1.2f}) {
            ShapeEdit leaning = ShapeEdit.of(shape(Shapes.ring(500, 500, 160, 60, tilt)));
            float[] h = leaning == null ? null : leaning.handles();
            Stroke same = h == null ? null : leaning.pull(3, h[6], h[7]);
            float[] was = leaning == null ? null : leaning.stroke.bounds();
            check(same != null && about(same, was[0], was[1], was[2], was[3]), "a tilted oval keeps its place and tilt");
        }
        ShapeEdit box = ShapeEdit.of(shape(Shapes.dense(new float[]{100, 100, 300, 100, 300, 200, 100, 200, 100, 100})));
        check(box != null && box.kind == ShapeEdit.BOX && box.handles().length == 8, "a rectangle has four dots");
        Stroke bigger = box.pull(2, 500, 400);
        check(about(bigger, 100, 100, 500, 400) && ShapeEdit.of(bigger).kind == ShapeEdit.BOX,
                "and stays a rectangle when pulled");
        check(about(box.pull(2, 0, 0), 100, 100, 112, 112), "it cannot be pulled inside out");
        Stroke six = null;
        for (int sides = 5; sides <= 6; sides++) {
            Shapes.Fit f = Shapes.fit(ring(sides, 100, -90, 0.02, 1));
            ShapeEdit ringEdit = ShapeEdit.of(shape(f.points));
            check(ringEdit != null && ringEdit.kind == ShapeEdit.CORNERS && ringEdit.handles().length == sides * 2 + 2,
                    "a ring of " + sides + " has a dot on each corner and one for size");
            if (sides == 6) six = ringEdit.stroke;
        }
        ShapeEdit hexagon = ShapeEdit.of(six);
        float[] h = hexagon.handles(), box6 = six.bounds();
        Stroke moved = hexagon.pull(0, h[0] + 40, h[1] - 25);
        float[] after = ShapeEdit.of(moved).handles();
        boolean others = true;
        for (int i = 2; i < 12; i++) others &= Math.abs(after[i] - h[i]) < 0.5f;
        check(others && Math.abs(after[0] - h[0] - 40) < 0.5f && moved.weight == six.weight,
                "pulling a corner moves that corner only, and the line keeps its thickness");
        Stroke doubled = hexagon.pull(6, box6[0] + 2 * (h[12] - box6[0]), box6[1] + 2 * (h[13] - box6[1]));
        float[] d = doubled.bounds();
        check(Math.abs((d[2] - d[0]) - 2 * (box6[2] - box6[0])) < 1 && Math.abs(d[0] - box6[0]) < 1,
                "the size dot makes the whole ring bigger");
        ShapeEdit line = ShapeEdit.of(shape(Shapes.dense(new float[]{100, 100, 400, 250})));
        check(line != null && line.handles().length == 4, "a line has a dot at each end");
        java.util.List<Stroke> page = new java.util.ArrayList<>(), one = new java.util.ArrayList<>(),
                two = new java.util.ArrayList<>();
        for (String name : new String[]{"Benzene", "Benzene"}) {
            java.util.List<Stroke> stamp = page.isEmpty() ? one : two;
            for (float[] l : Chem.lines(name)) {
                float[] at = new float[l.length];
                for (int i = 0; i < l.length; i += 2) {
                    at[i] = 300 + l[i] * 62;
                    at[i + 1] = 300 + l[i + 1] * 62;
                }
                Stroke s = shape(at);
                s.round = 1;
                stamp.add(s);
            }
            ShapeEdit.regroup(stamp);
            page.addAll(stamp);
        }
        Stroke hand = shape(Shapes.ring(300, 300, 40, 40, 0));
        page.add(hand);
        check(ShapeEdit.group(page, one.get(3), 1780).equals(one), "a tap on one bond takes the whole stamp");
        check(ShapeEdit.group(page, two.get(0), 1780).equals(two), "a second stamp is its own");
        check(ShapeEdit.group(page, hand, 1780).size() == 1, "a hand-drawn shape inside it is not part of it");
        Stroke saved = Stroke.fromLine(one.get(0).moved(1.5f, 0, 0, 0, 0).toLine(), 2);
        check(saved.round == one.get(0).round, "a stamp stays one after resizing and saving");

        float[] wave = new float[240];
        for (int i = 0; i < 120; i++) {
            wave[i * 2] = i * 4;
            wave[i * 2 + 1] = (float) (60 * Math.sin(i / 11.0));
        }
        check(ShapeEdit.of(shape(wave)) == null, "a freehand line has no dots");
    }

    private static int kind(Stroke s) {
        Shapes.Fit f = Shapes.fit(s);
        return f == null ? Shapes.NONE : f.kind;
    }

    public static void main(String[] args) {
        chemistry();
        rings();
        rough();
        loops();
        adjusting();
        squaring();
        check(kind(path(100, 100, 500, 112)) == Shapes.LINE, "a straight-ish line");
        Shapes.Fit level = Shapes.fit(path(100, 100, 500, 112));
        check(level.points[1] == level.points[level.points.length - 1], "a nearly level line is made level");
        check(kind(path(100, 100, 400, 105, 395, 300, 98, 296, 101, 103)) == Shapes.RECTANGLE, "a rectangle");
        check(kind(path(250, 100, 400, 101, 399, 300, 98, 298, 101, 99, 250, 100)) == Shapes.RECTANGLE,
                "a rectangle begun halfway along a side");
        check(kind(path(300, 100, 450, 350, 140, 345, 298, 104)) == Shapes.TRIANGLE, "a triangle");
        check(kind(oval(150, 150, 0)) == Shapes.ELLIPSE, "a circle");
        check(kind(oval(220, 100, 0)) == Shapes.ELLIPSE, "an oval");
        check(kind(oval(220, 90, 0.6)) == Shapes.ELLIPSE, "a tilted oval");
        check(kind(path(100, 100, 200, 250, 300, 100, 400, 250)) == Shapes.CURVE_LINE, "a zigzag");
        Stroke scribble = new Stroke();
        for (int i = 0; i < 200; i++) scribble.add(100 + i + 60 * (float) Math.sin(i), 200 + 60 * (float) Math.cos(i * 1.7), 0.15f);
        check(kind(scribble) == Shapes.NONE, "a scribble is left as it is");
        check(kind(path(100, 100, 110, 104)) == Shapes.NONE, "a tick is too small to be a shape");
        Shapes.Fit square = Shapes.fit(path(100, 100, 300, 103, 302, 310, 97, 305, 100, 102));
        float minX = 1e9f, maxX = -1e9f, minY = 1e9f, maxY = -1e9f;
        for (int i = 0; i < square.points.length; i += 2) {
            minX = Math.min(minX, square.points[i]);
            maxX = Math.max(maxX, square.points[i]);
            minY = Math.min(minY, square.points[i + 1]);
            maxY = Math.max(maxY, square.points[i + 1]);
        }
        check(Math.abs((maxX - minX) - (maxY - minY)) < 1, "a near square comes out square");
        System.out.println(failed == 0 ? "ALL PASSED" : failed + " FAILED");
        System.exit(failed == 0 ? 0 : 1);
    }
}
