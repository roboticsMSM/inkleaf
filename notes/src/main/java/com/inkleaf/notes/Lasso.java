package com.inkleaf.notes;

import java.util.ArrayList;
import java.util.List;

/** Selects strokes inside a hand-drawn loop. */
final class Lasso {
    static boolean contains(Stroke loop, float px, float py) {
        boolean in = false;
        for (int i = 0, j = loop.size() - 1; i < loop.size(); j = i++) {
            float xi = loop.x(i), yi = loop.y(i), xj = loop.x(j), yj = loop.y(j);
            if ((yi > py) != (yj > py) && px < (xj - xi) * (py - yi) / (yj - yi) + xi) in = !in;
        }
        return in;
    }

    /** A stroke is selected when at least half of its points are inside the loop. */
    static List<Stroke> select(Stroke loop, List<Stroke> strokes) {
        List<Stroke> out = new ArrayList<>();
        if (loop.size() < 3) return out;
        for (Stroke s : strokes) {
            int inside = 0;
            for (int i = 0; i < s.size(); i++) {
                if (contains(loop, s.x(i), s.y(i))) inside++;
            }
            if (inside * 2 >= s.size()) out.add(s);
        }
        return out;
    }
}
