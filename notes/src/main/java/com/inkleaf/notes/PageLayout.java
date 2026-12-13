package com.inkleaf.notes;

/**
 * Where each PDF page sits in one long scrolling column. Pages whose size is not known yet are
 * assumed to have the same shape as the page before them.
 */
final class PageLayout {
    private final float[] shape; // height divided by width; 0 while unknown
    private final int[] top;
    private int width;
    private final int gap;

    PageLayout(int pages, int width, int gap) {
        shape = new float[pages];
        top = new int[pages + 1];
        this.width = width;
        this.gap = gap;
        arrange();
    }

    /** Lays the pages out again after the screen turned, keeping the shapes already known. */
    void setWidth(int width) {
        this.width = width;
        arrange();
    }

    int pages() {
        return shape.length;
    }

    void setShape(int page, float heightOverWidth) {
        shape[page] = heightOverWidth;
    }

    /** Call after {@link #setShape}. */
    void arrange() {
        float last = 1.414f;
        int y = 0;
        for (int i = 0; i < shape.length; i++) {
            if (shape[i] > 0) last = shape[i];
            top[i] = y;
            y += Math.round(width * last) + gap;
        }
        top[shape.length] = y;
    }

    int top(int page) {
        return top[page];
    }

    int height(int page) {
        return top[page + 1] - top[page] - gap;
    }

    int total() {
        return Math.max(0, top[shape.length] - gap);
    }

    /** The page at this height, or the nearest one. */
    int pageAt(float y) {
        int low = 0, high = shape.length - 1;
        while (low < high) {
            int middle = (low + high + 1) / 2;
            if (top[middle] <= y) low = middle;
            else high = middle - 1;
        }
        return low;
    }
}
