package com.inkleaf.notes;

import java.util.ArrayList;
import java.util.List;

/**
 * Ready-drawn chemistry: rings, bonds and arrows. Each is a set of lines in units of one bond length,
 * about its middle, so that everything placed from here joins up at the same size.
 */
final class Chem {
    /** The order they are offered in. */
    static final String[] NAMES = {
            "Benzene", "Aromatic ring", "Cyclohexane", "Cyclopentane", "Cyclobutane", "Cyclopropane",
            "Naphthalene", "Anthracene", "Chair", "Pyridine", "Pyrrole", "Furan",
            "Thiophene", "Imidazole", "Zigzag chain", "Single bond", "Double bond", "Triple bond",
            "Wedge bond", "Hashed bond", "Arrow", "Equilibrium", "Resonance", "Electron arrow"};

    private static final float ROOT3 = (float) Math.sqrt(3);

    private final List<float[]> lines = new ArrayList<>();

    /** Each line is x, y, x, y… */
    static List<float[]> lines(String name) {
        Chem c = new Chem();
        c.draw(name);
        return c.lines;
    }

    private void draw(String name) {
        switch (name) {
            case "Benzene": ring(0, 0, 6, -90, null, 0, 2, 4); break;
            case "Aromatic ring": ring(0, 0, 6, -90, null); circle(0, 0, 0.6f); break;
            case "Cyclohexane": ring(0, 0, 6, -90, null); break;
            case "Cyclopentane": ring(0, 0, 5, -90, null); break;
            case "Cyclobutane": ring(0, 0, 4, -45, null); break;
            case "Cyclopropane": ring(0, 0, 3, -90, null); break;
            case "Naphthalene":
                ring(-ROOT3 / 2, 0, 6, -90, null, 0, 2, 4);
                ring(ROOT3 / 2, 0, 6, -90, null, 0, 4);
                break;
            case "Anthracene":
                for (int i = -1; i <= 1; i++) {
                    ring(i * ROOT3, 0, 6, -90, null);
                    circle(i * ROOT3, 0, 0.55f);
                }
                break;
            case "Chair":
                line(-1.25f, .25f, -.55f, -.3f, .45f, -.05f, 1.25f, -.25f, .55f, .3f, -.45f, .05f, -1.25f, .25f);
                break;
            case "Pyridine": ring(0, 0, 6, 90, new String[]{"N"}, 0, 2, 4); break;
            case "Pyrrole": ring(0, 0, 5, 90, new String[]{"NH"}, 1, 3); break;
            case "Furan": ring(0, 0, 5, 90, new String[]{"O"}, 1, 3); break;
            case "Thiophene": ring(0, 0, 5, 90, new String[]{"S"}, 1, 3); break;
            case "Imidazole": ring(0, 0, 5, 90, new String[]{"NH", null, "N"}, 1, 3); break;
            case "Zigzag chain": {
                float run = ROOT3 / 2;
                line(-2 * run, .25f, -run, -.25f, 0, .25f, run, -.25f, 2 * run, .25f);
                break;
            }
            case "Single bond": line(-.5f, 0, .5f, 0); break;
            case "Double bond": line(-.5f, -.1f, .5f, -.1f); line(-.5f, .1f, .5f, .1f); break;
            case "Triple bond":
                line(-.5f, -.17f, .5f, -.17f);
                line(-.5f, 0, .5f, 0);
                line(-.5f, .17f, .5f, .17f);
                break;
            case "Wedge bond":
                // Filled by lines fanning from the point, close enough to leave no gaps.
                for (int i = -4; i <= 4; i++) line(-.5f, 0, .5f, i * .035f);
                line(.5f, -.14f, .5f, .14f);
                break;
            case "Hashed bond":
                for (int i = 1; i <= 6; i++) {
                    float x = -.5f + i / 6f, half = .025f * i;
                    line(x, -half, x, half);
                }
                break;
            case "Arrow": line(-.9f, 0, .9f, 0); line(.66f, -.17f, .9f, 0, .66f, .17f); break;
            case "Equilibrium":
                line(-.9f, -.11f, .9f, -.11f, .66f, -.29f);
                line(.9f, .11f, -.9f, .11f, -.66f, .29f);
                break;
            case "Resonance":
                line(-.9f, 0, .9f, 0);
                line(.66f, -.17f, .9f, 0, .66f, .17f);
                line(-.66f, -.17f, -.9f, 0, -.66f, .17f);
                break;
            case "Electron arrow": {
                float[] arc = new float[34];
                for (int i = 0; i <= 16; i++) {
                    float t = i / 16f, u = 1 - t;
                    arc[i * 2] = u * u * -.7f + t * t * .7f;
                    arc[i * 2 + 1] = u * u * .25f + 2 * u * t * -.75f + t * t * .25f;
                }
                line(arc);
                line(.39f, .08f, .7f, .25f, .72f, -.1f);
                break;
            }
            default: throw new IllegalArgumentException(name);
        }
    }

    private void line(float... xy) {
        lines.add(xy);
    }

    private void circle(float x, float y, float r) {
        float[] p = new float[98];
        for (int i = 0; i <= 48; i++) {
            double a = 2 * Math.PI * i / 48;
            p[i * 2] = x + (float) Math.cos(a) * r;
            p[i * 2 + 1] = y + (float) Math.sin(a) * r;
        }
        line(p);
    }

    /**
     * A ring with sides one bond long, its first corner at {@code from} degrees. {@code atoms} names
     * what sits at corners that are not carbon; {@code doubled} lists the sides with a second bond.
     */
    private void ring(float cx, float cy, int corners, float from, String[] atoms, int... doubled) {
        float r = (float) (0.5 / Math.sin(Math.PI / corners));
        float[] x = new float[corners], y = new float[corners];
        for (int i = 0; i < corners; i++) {
            double a = Math.toRadians(from + 360f * i / corners);
            x[i] = cx + (float) Math.cos(a) * r;
            y[i] = cy + (float) Math.sin(a) * r;
        }
        for (int i = 0; i < corners; i++) side(x, y, i, atoms, 1, 0, 0);
        for (int i : doubled) side(x, y, i, atoms, 0.76f, cx, cy);
        if (atoms == null) return;
        for (int i = 0; i < atoms.length; i++) {
            if (atoms[i] != null) atom(atoms[i], x[i], y[i]);
        }
    }

    /** Side i of a ring, drawn in towards (cx, cy) by {@code in}, stopping short of any named atom. */
    private void side(float[] x, float[] y, int i, String[] atoms, float in, float cx, float cy) {
        int j = (i + 1) % x.length;
        float ax = cx + (x[i] - cx) * in, ay = cy + (y[i] - cy) * in;
        float bx = cx + (x[j] - cx) * in, by = cy + (y[j] - cy) * in;
        float short0 = named(atoms, i) ? 0.3f : 0, short1 = named(atoms, j) ? 0.3f : 0;
        line(ax + (bx - ax) * short0, ay + (by - ay) * short0, bx + (ax - bx) * short1, by + (ay - by) * short1);
    }

    private static boolean named(String[] atoms, int i) {
        return atoms != null && i < atoms.length && atoms[i] != null;
    }

    private void atom(String what, float x, float y) {
        switch (what.charAt(0)) {
            case 'N': line(x - .13f, y + .18f, x - .13f, y - .18f, x + .13f, y + .18f, x + .13f, y - .18f); break;
            case 'O': circle(x, y, .17f); break;
            default: {
                line(x + .13f, y - .12f, x + .07f, y - .18f, x - .06f, y - .18f, x - .13f, y - .11f, x - .09f, y - .03f,
                        x + .09f, y + .03f, x + .13f, y + .11f, x + .06f, y + .18f, x - .07f, y + .18f, x - .13f, y + .12f);
            }
        }
        if (what.endsWith("H")) {
            float low = y + .52f;
            line(x - .11f, low - .16f, x - .11f, low + .16f);
            line(x + .11f, low - .16f, x + .11f, low + .16f);
            line(x - .11f, low, x + .11f, low);
        }
    }
}
