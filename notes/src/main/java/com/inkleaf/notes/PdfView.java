package com.inkleaf.notes;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.pdf.PdfRenderer;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.ParcelFileDescriptor;
import android.os.Process;
import android.os.SystemClock;
import android.util.Log;
import android.view.GestureDetector;
import android.view.MotionEvent;
import android.view.View;
import android.widget.OverScroller;

import java.io.File;
import java.io.IOException;
import java.util.ArrayDeque;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Scrolls through every page of a PDF. A single background thread owns the renderer and only ever
 * draws pages that are on screen or next to it, so the screen never waits for a page.
 */
final class PdfView extends View {
    private static final String TAG = "InkleafPdf";
    private static final long CACHE_BYTES = 32L * 1024 * 1024;
    private static final int GAP = 16, HANDLE = 160, REOPEN_AFTER = 16;
    /** Sideways the screen is 1920 wide, where full-size pages cost about 20 MB each; these are stretched. */
    private static final int MAX_RENDER_WIDTH = 1440;

    private final File file;
    private final Handler screen = new Handler(Looper.getMainLooper());
    private final HandlerThread thread;
    private final Handler worker;
    private final OverScroller scroller;
    private final GestureDetector gestures;
    private final Paint paper = new Paint(), label = new Paint(Paint.ANTI_ALIAS_FLAG), shade = new Paint();

    // Screen thread only.
    private final LinkedHashMap<Integer, Bitmap> cache = new LinkedHashMap<>(16, 0.75f, true);
    private long cached;
    private PageLayout layout;
    private float scrollY;
    private String problem;

    // Shared with the render thread.
    private final ArrayDeque<Bitmap> spare = new ArrayDeque<>();
    private volatile int firstWanted, lastWanted;
    private volatile boolean closed;

    // Render thread only.
    private PdfRenderer renderer;
    private int opened;
    private final java.util.HashSet<Integer> done = new java.util.HashSet<>(), broken = new java.util.HashSet<>();
    private final long started = SystemClock.uptimeMillis();

    PdfView(Context context, File file) {
        super(context);
        this.file = file;
        scroller = new OverScroller(context);
        paper.setColor(Color.WHITE);
        label.setColor(Color.WHITE);
        label.setTextSize(30);
        shade.setColor(0xB0000000);
        setBackgroundColor(Ui.BACKGROUND);
        gestures = new GestureDetector(context, new GestureDetector.SimpleOnGestureListener() {
            @Override
            public boolean onDown(MotionEvent e) {
                scroller.forceFinished(true);
                return true;
            }

            @Override
            public boolean onScroll(MotionEvent a, MotionEvent b, float dx, float dy) {
                scrollY = clamp(scrollY + dy);
                invalidate();
                return true;
            }

            @Override
            public boolean onFling(MotionEvent a, MotionEvent b, float vx, float vy) {
                if (layout == null) return false;
                scroller.fling(0, (int) scrollY, 0, (int) -vy, 0, 0, 0, maxScroll());
                postInvalidateOnAnimation();
                return true;
            }
        });
        thread = new HandlerThread("pdf", Process.THREAD_PRIORITY_BACKGROUND);
        thread.start();
        worker = new Handler(thread.getLooper());
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldW, int oldH) {
        if (w <= 0 || problem != null) return;
        if (layout == null) {
            // Only the first size opens the file; a turn before it has opened is caught in open().
            if (oldW == 0) worker.post(() -> open(w));
        } else if (w != oldW) {
            fit(w);
        } else {
            scrollY = clamp(scrollY);
        }
    }

    /** Re-lays the pages for a new width, staying at the same place in the same page. */
    private void fit(int width) {
        scroller.forceFinished(true);
        int page = layout.pageAt(scrollY);
        float within = (scrollY - layout.top(page)) / Math.max(1, layout.height(page));
        layout.setWidth(width);
        scrollY = clamp(layout.top(page) + within * layout.height(page));
        dropCache();
    }

    void close() {
        closed = true;
        worker.removeCallbacksAndMessages(null);
        worker.post(() -> {
            if (renderer != null) renderer.close();
            thread.quitSafely();
        });
        dropCache();
    }

    void dropCache() {
        cache.clear();
        cached = 0;
        synchronized (spare) {
            spare.clear();
        }
        worker.post(done::clear);
        invalidate();
    }

    // Render thread

    private void open(int width) {
        try {
            renderer = openRenderer();
            int pages = renderer.getPageCount();
            PageLayout l = new PageLayout(pages, width, GAP);
            l.setShape(0, shapeOf(0));
            l.arrange();
            screen.post(() -> {
                layout = l;
                if (getWidth() != width) l.setWidth(getWidth());
                invalidate();
            });
            Log.i(TAG, "opened pages=" + pages + " after " + (SystemClock.uptimeMillis() - started) + " ms");
            worker.post(this::renderNext);
        } catch (SecurityException ex) {
            fail("This PDF is password protected.", ex);
        } catch (IOException | RuntimeException ex) {
            fail("This file could not be opened as a PDF.", ex);
        }
    }

    private void fail(String message, Exception ex) {
        Log.e(TAG, message, ex);
        screen.post(() -> {
            problem = message;
            invalidate();
        });
    }

    private float shapeOf(int index) {
        try (PdfRenderer.Page page = renderer.openPage(index)) {
            return (float) page.getHeight() / page.getWidth();
        }
    }

    /**
     * Android's PDF engine keeps hold of every page it has read, scans and all, until the file is
     * closed. Reopening now and then keeps memory from growing to the size of the document.
     */
    private void reopen() throws IOException {
        long begin = SystemClock.uptimeMillis();
        renderer.close();
        renderer = null;
        renderer = openRenderer();
        opened = 0;
        Log.i(TAG, "reopened in " + (SystemClock.uptimeMillis() - begin) + " ms");
    }

    private PdfRenderer openRenderer() throws IOException {
        // The renderer takes ownership of the descriptor and closes it.
        return new PdfRenderer(ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY));
    }

    /** Renders the most useful missing page, then queues itself again while there is more to do. */
    private void renderNext() {
        if (closed || renderer == null) return;
        int first = firstWanted, last = lastWanted, pages = renderer.getPageCount(), pick = -1;
        // Visible pages first, then one either side.
        for (int i = first; i <= last && pick < 0; i++) if (missing(i, pages)) pick = i;
        if (pick < 0 && missing(last + 1, pages)) pick = last + 1;
        if (pick < 0 && missing(first - 1, pages)) pick = first - 1;
        if (pick < 0) return;
        int index = pick, width = Math.min(getWidth(), MAX_RENDER_WIDTH);
        long begin = SystemClock.uptimeMillis();
        try (PdfRenderer.Page page = renderer.openPage(index)) {
            int height = Math.max(1, Math.min(width * 3, Math.round(width * (float) page.getHeight() / page.getWidth())));
            Bitmap bitmap = reuse(width, height);
            bitmap.eraseColor(Color.WHITE);
            page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);
            // Send it to the graphics chip now, not in the middle of a scroll.
            bitmap.prepareToDraw();
            done.add(index);
            opened++;
            float shape = (float) page.getHeight() / page.getWidth();
            Log.i(TAG, "rendered page " + (index + 1) + " in " + (SystemClock.uptimeMillis() - begin) + " ms");
            screen.post(() -> {
                apply(index, shape);
                store(index, bitmap);
            });
        } catch (RuntimeException | OutOfMemoryError ex) {
            broken.add(index);
            Log.e(TAG, "cannot render page " + (index + 1), ex);
        }
        if (opened >= REOPEN_AFTER) {
            try {
                reopen();
            } catch (IOException | RuntimeException ex) {
                fail("This file can no longer be read.", ex);
                return;
            }
        }
        worker.post(this::renderNext);
    }

    private boolean missing(int i, int pages) {
        return i >= 0 && i < pages && !done.contains(i) && !broken.contains(i);
    }

    private Bitmap reuse(int width, int height) {
        synchronized (spare) {
            for (Iterator<Bitmap> it = spare.iterator(); it.hasNext(); ) {
                Bitmap b = it.next();
                if (b.getWidth() == width && b.getHeight() == height) {
                    it.remove();
                    return b;
                }
            }
        }
        return Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
    }

    // Screen thread

    private void apply(int index, float shape) {
        if (layout == null || closed) return;
        // Keep the page being looked at where it is while earlier sizes settle.
        int page = layout.pageAt(scrollY);
        float within = scrollY - layout.top(page);
        layout.setShape(index, shape);
        layout.arrange();
        float moved = clamp(layout.top(page) + within);
        if (moved != scrollY) {
            boolean flinging = !scroller.isFinished();
            int direction = scroller.getFinalY() >= scroller.getCurrY() ? 1 : -1;
            int speed = flinging ? Math.round(scroller.getCurrVelocity()) : 0;
            scroller.forceFinished(true);
            scrollY = moved;
            if (speed > 0) scroller.fling(0, (int) scrollY, 0, direction * speed, 0, 0, 0, maxScroll());
        }
        invalidate();
    }

    private void store(int index, Bitmap bitmap) {
        if (closed) return;
        Bitmap old = cache.put(index, bitmap);
        if (old != null) cached -= old.getByteCount();
        cached += bitmap.getByteCount();
        Iterator<Map.Entry<Integer, Bitmap>> oldest = cache.entrySet().iterator();
        while (cached > CACHE_BYTES && oldest.hasNext()) {
            Map.Entry<Integer, Bitmap> e = oldest.next();
            int page = e.getKey();
            if (page >= firstWanted - 1 && page <= lastWanted + 1) continue;
            Bitmap gone = e.getValue();
            oldest.remove();
            cached -= gone.getByteCount();
            synchronized (spare) {
                if (spare.size() < 2) spare.add(gone);
                else gone.recycle(); // Free it now rather than whenever memory is next cleaned up.
            }
            worker.post(() -> done.remove(page));
        }
        invalidate();
    }

    private int maxScroll() {
        return layout == null ? 0 : Math.max(0, layout.total() - getHeight());
    }

    private float clamp(float y) {
        return Math.max(0, Math.min(maxScroll(), y));
    }

    private boolean dragging;

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        // The handle on the right edge jumps anywhere in a long document.
        if (e.getActionMasked() == MotionEvent.ACTION_DOWN) {
            float handle = maxScroll() > 0 ? scrollY / maxScroll() * (getHeight() - HANDLE) : 0;
            dragging = maxScroll() > 0 && e.getX() > getWidth() - 80
                    && e.getY() > handle - 60 && e.getY() < handle + HANDLE + 60;
        }
        if (!dragging) return gestures.onTouchEvent(e);
        scroller.forceFinished(true);
        float at = (e.getY() - HANDLE / 2f) / Math.max(1, getHeight() - HANDLE);
        scrollY = clamp(at * maxScroll());
        invalidate();
        return true;
    }

    /** Test hook (driven from adb): scroll to the end, or back to the start, at a steady pace. */
    void tour(boolean toEnd, int millis) {
        int to = toEnd ? maxScroll() : 0;
        scroller.startScroll(0, (int) scrollY, 0, to - (int) scrollY, millis);
        postInvalidateOnAnimation();
    }

    @Override
    protected void onDraw(Canvas c) {
        if (problem != null) {
            chip(c, problem, 40, 80);
            return;
        }
        if (layout == null) {
            chip(c, "Opening…", 40, 80);
            return;
        }
        if (scroller.computeScrollOffset()) {
            scrollY = clamp(scroller.getCurrY());
            postInvalidateOnAnimation();
        }
        int first = layout.pageAt(scrollY), last = layout.pageAt(scrollY + getHeight() - 1);
        for (int i = first; i <= last; i++) {
            float y = layout.top(i) - scrollY;
            Bitmap b = cache.get(i);
            RectF where = new RectF(0, y, getWidth(), y + layout.height(i));
            if (b != null) {
                c.drawBitmap(b, null, where, smooth);
            } else {
                c.drawRect(where, paper);
                chip(c, "Page " + (i + 1), getWidth() / 2 - 60, y + 200);
            }
        }
        if (first != firstWanted || last != lastWanted || !cache.containsKey(first) || !cache.containsKey(last)
                || !cache.containsKey(Math.min(layout.pages() - 1, last + 1))) {
            firstWanted = first;
            lastWanted = last;
            worker.removeCallbacks(this.next);
            worker.post(this.next);
        }
        if (maxScroll() > 0) {
            float y = scrollY / maxScroll() * (getHeight() - HANDLE);
            c.drawRoundRect(getWidth() - 22, y, getWidth() - 6, y + HANDLE, 8, 8, shade);
        }
        int current = layout.pageAt(scrollY + getHeight() / 2f);
        chip(c, (current + 1) + " / " + layout.pages(), 24, getHeight() - 30);
    }

    private final Runnable next = this::renderNext;
    private final Paint smooth = new Paint(Paint.FILTER_BITMAP_FLAG);

    private void chip(Canvas c, String text, float x, float y) {
        c.drawRoundRect(x - 14, y - 34, x + label.measureText(text) + 14, y + 14, 14, 14, shade);
        c.drawText(text, x, y, label);
    }
}
