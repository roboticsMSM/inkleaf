package com.inkleaf.notes;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * When each stroke was written during a recording. Strokes are known by their shape ({@link InkIndex#key}), so
 * one that is moved or tidied afterwards loses its place in the sound. Plain Java.
 */
final class Marks {
    /** Stroke key to milliseconds from the start at which it was finished, in the order written. */
    final Map<String, Integer> at = new LinkedHashMap<>();
    /** And at which it was begun; older recordings did not keep this. */
    final Map<String, Integer> began = new java.util.HashMap<>();

    /** Each stroke's finish once looked up, -1 for none: working out a key reads every point of the stroke. */
    private final Map<Stroke, Integer> known = new java.util.IdentityHashMap<>();

    /** A stroke of the recording, with when it was begun and finished. */
    static final class Timed {
        final Stroke stroke;
        final int start, end;

        Timed(Stroke stroke, int start, int end) {
            this.stroke = stroke;
            this.start = start;
            this.end = end;
        }
    }

    void add(Stroke s, int start, int end) {
        String key = key(s);
        began.put(key, Math.max(0, start));
        at.put(key, end);
        known.clear();
    }

    private int when(Stroke s) {
        Integer got = known.get(s);
        if (got == null) {
            got = at.getOrDefault(key(s), -1);
            known.put(s, got);
        }
        return got;
    }

    static String key(Stroke s) {
        return InkIndex.key(java.util.Collections.singletonList(s));
    }

    private int startOf(Stroke s, int end) {
        Integer start = began.get(key(s));
        // The pen reports about 120 points a second, which says roughly how long an old stroke took.
        return start != null ? start : Math.max(0, end - Math.min(4000, s.size() * 8));
    }

    /** The strokes of this ink that were written during the recording, in the order they were finished. */
    List<Timed> timeline(List<Stroke> ink) {
        List<Timed> found = new ArrayList<>();
        for (Stroke s : ink) {
            int end = when(s);
            if (end >= 0) found.add(new Timed(s, startOf(s, end), end));
        }
        found.sort((a, b) -> Integer.compare(a.end, b.end));
        return found;
    }

    /** Where to play from to hear what was said as this stroke was written; -1 if it was not part of it. */
    int startFor(Stroke s) {
        int end = when(s);
        return end < 0 ? -1 : Math.max(0, startOf(s, end) - 1000);
    }

    static String time(int ms) {
        int s = Math.max(0, ms) / 1000;
        return s / 60 + ":" + (s % 60 < 10 ? "0" : "") + s % 60;
    }

    void write(File file) throws IOException {
        StringBuilder out = new StringBuilder("inkmarks 1\n");
        for (Map.Entry<String, Integer> e : at.entrySet()) {
            out.append(e.getValue()).append(' ').append(e.getKey());
            Integer start = began.get(e.getKey());
            if (start != null) out.append(' ').append(start);
            out.append('\n');
        }
        File part = new File(file.getPath() + ".part");
        Files.write(part.toPath(), out.toString().getBytes(StandardCharsets.UTF_8));
        Files.move(part.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING);
    }

    /** A missing or odd file gives no marks: the sound still plays. */
    static Marks read(File file) {
        Marks marks = new Marks();
        try {
            List<String> lines = Files.readAllLines(file.toPath(), StandardCharsets.UTF_8);
            for (String line : lines.subList(Math.min(1, lines.size()), lines.size())) {
                String[] parts = line.split(" ");
                if (parts.length < 2) continue;
                marks.at.put(parts[1], Integer.parseInt(parts[0]));
                if (parts.length > 2) marks.began.put(parts[1], Integer.parseInt(parts[2]));
            }
        } catch (IOException | NumberFormatException ignored) {
            return marks;
        }
        return marks;
    }
}
