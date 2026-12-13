package com.inkleaf.notes;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;

/** The page's strokes plus undo and redo. Every edit is "these removed, these added". */
final class History {
    private static final class Edit {
        final List<Stroke> removed, added;
        /** A change of pages: the ink is swapped whole, and these put the pages themselves right. */
        Runnable back, again;

        Edit(List<Stroke> removed, List<Stroke> added) {
            this.removed = removed;
            this.added = added;
        }
    }

    final List<Stroke> strokes = new ArrayList<>();
    private final ArrayDeque<Edit> undo = new ArrayDeque<>();
    private final ArrayDeque<Edit> redo = new ArrayDeque<>();

    /** A change of pages, undone and redone like any other edit. */
    void commitPages(List<Stroke> after, Runnable back, Runnable again) {
        Edit e = new Edit(new ArrayList<>(strokes), new ArrayList<>(after));
        e.back = back;
        e.again = again;
        swap(e.added);
        undo.push(e);
        redo.clear();
    }

    private void swap(List<Stroke> all) {
        strokes.clear();
        strokes.addAll(all);
    }

    void commit(List<Stroke> removed, List<Stroke> added) {
        if (removed.isEmpty() && added.isEmpty()) return;
        Edit e = new Edit(new ArrayList<>(removed), new ArrayList<>(added));
        strokes.removeAll(e.removed);
        strokes.addAll(e.added);
        undo.push(e);
        redo.clear();
    }

    /** Undoes the last edit and forgets it, so redo cannot bring it back. */
    void cancelLast() {
        if (undo()) redo.pop();
    }

    boolean undo() {
        Edit e = undo.poll();
        if (e == null) return false;
        if (e.back != null) {
            swap(e.removed);
            e.back.run();
        } else {
            strokes.removeAll(e.added);
            strokes.addAll(e.removed);
        }
        redo.push(e);
        return true;
    }

    boolean redo() {
        Edit e = redo.poll();
        if (e == null) return false;
        if (e.again != null) {
            swap(e.added);
            e.again.run();
        } else {
            strokes.removeAll(e.removed);
            strokes.addAll(e.added);
        }
        undo.push(e);
        return true;
    }
}
