package com.inkleaf.notes;

/**
 * The window of the page that the zoom writing box magnifies, in page units. Its width is fixed and its
 * height follows from the panel it is shown in. Plain Java.
 */
final class ZoomBox {
    static final float WIDE = 480;
    float x, y;
    /** As tall as the panel's shape makes it. */
    float tall = 80;
    /** Where new lines begin. */
    private float margin;

    ZoomBox(float cx, float cy) {
        centre(cx, cy);
    }

    /** Puts the middle of the window here, kept on the paper; new lines then start below it. */
    void centre(float cx, float cy) {
        x = Math.max(0, Math.min(Book.PAGE_W - WIDE, cx - WIDE / 2));
        y = Math.max(0, cy - tall / 2);
        margin = x;
    }

    /** On along the line, or to the next one at the paper's edge. */
    void advance(float spacing) {
        if (x >= Book.PAGE_W - WIDE - 1) newLine(spacing);
        else x = Math.min(Book.PAGE_W - WIDE, x + WIDE * 0.65f);
    }

    void back() {
        x = Math.max(0, x - WIDE * 0.65f);
    }

    void newLine(float spacing) {
        x = margin;
        y += spacing;
    }

    /** Whether writing that reached this far asks for the window to move on. */
    boolean nearEnd(float reached) {
        return reached > x + WIDE * 0.75f;
    }
}
