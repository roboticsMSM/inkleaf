package com.inkleaf.notes;

import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.pdf.PdfRenderer;
import android.os.Handler;
import android.os.Looper;
import android.os.ParcelFileDescriptor;
import android.util.Log;

import java.io.File;
import java.util.ArrayDeque;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * The PDF pages lying under a notebook's pages. One background thread owns the renderer; a few
 * finished pictures are kept.
 */
final class PdfPages {
    interface Ready { void page(); }

    /** The renderer holds on to every page it has opened, so it is replaced now and then. */
    private static final int REOPEN = 16, KEEP = 4;

    private final File folder;
    private final int screen;
    /** How wide pages are rendered now: more when zoomed in. */
    private int width;
    private final Ready ready;
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    private final LinkedHashMap<String, Bitmap> kept = new LinkedHashMap<String, Bitmap>(8, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Bitmap> eldest) {
            if (size() <= (width > screen ? 2 : KEEP)) return false;
            eldest.getValue().recycle(); // At once: waiting for the collector lets a flick pile them up.
            return true;
        }
    };
    /** Pages still to be rendered, newest first. A flick passes far more than are worth making. */
    private final ArrayDeque<Job> pending = new ArrayDeque<>();
    private static final int PENDING = 3;
    private boolean closed;

    private static final class Job {
        final String key, name;
        final int page, wide;

        Job(String key, String name, int page, int wide) {
            this.key = key;
            this.name = name;
            this.page = page;
            this.wide = wide;
        }
    }
    private final Set<String> asked = new HashSet<>();
    private PdfRenderer renderer;
    private String open;
    private int used;

    PdfPages(File folder, int width, Ready ready) {
        this.folder = folder;
        this.screen = Math.min(1440, width);
        this.width = screen;
        this.ready = ready;
    }

    /** Sharper pages for looking closer. They are large, so fewer of them are kept. */
    void zoom(float zoom) {
        width = zoom > 1.3f ? Math.min(2200, Math.round(screen * zoom)) : screen;
    }

    /** The picture of a page if it is to hand; otherwise it is made and {@code ready} told. */
    Bitmap get(String name, int page) {
        final int wide = width;
        String key = name + '#' + page + '#' + wide;
        Bitmap b = kept.get(key);
        if (b == null && !closed && asked.add(key)) {
            synchronized (pending) {
                pending.addFirst(new Job(key, name, page, wide));
                while (pending.size() > PENDING) asked.remove(pending.removeLast().key);
            }
            worker.execute(this::next);
        }
        // Until the one asked for is made, any picture of this page will do.
        if (b == null) {
            for (Map.Entry<String, Bitmap> e : kept.entrySet()) {
                if (e.getKey().startsWith(name + '#' + page + '#')) return e.getValue();
            }
        }
        return b;
    }

    /** Renders the page most lately asked for, on the worker. */
    private void next() {
        final Job job;
        synchronized (pending) {
            job = pending.pollFirst();
        }
        if (job == null) return;
        Bitmap made = render(job.name, job.page, job.wide);
        main.post(() -> {
            // A page that cannot be made stays asked for, so it is not tried for ever.
            if (made == null) return;
            asked.remove(job.key);
            if (closed) {
                made.recycle();
                return;
            }
            // One sharpness at a time is enough for a page.
            drop(job.name + '#' + job.page + '#');
            kept.put(job.key, made);
            ready.page();
        });
    }

    private void drop(String start) {
        Iterator<Map.Entry<String, Bitmap>> all = kept.entrySet().iterator();
        while (all.hasNext()) {
            Map.Entry<String, Bitmap> e = all.next();
            if (!e.getKey().startsWith(start)) continue;
            e.getValue().recycle();
            all.remove();
        }
    }

    /** Frees the pictures while the pages are out of sight; they are made again when asked for. */
    void trim() {
        synchronized (pending) {
            for (Job job : pending) asked.remove(job.key);
            pending.clear();
        }
        drop("");
    }

    /** Renders at once, for exporting and thumbnails. Call away from the screen's thread. */
    Bitmap make(String name, int page, int wide) {
        try {
            return worker.submit(() -> render(name, page, wide)).get();
        } catch (Exception ex) {
            Log.e("InkleafPdf", "no page", ex);
            return null;
        }
    }

    private Bitmap render(String name, int page, int wide) {
        try {
            if (renderer == null || !name.equals(open) || used >= REOPEN) {
                shut();
                renderer = new PdfRenderer(ParcelFileDescriptor.open(new File(folder, name),
                        ParcelFileDescriptor.MODE_READ_ONLY));
                open = name;
            }
            used++;
            try (PdfRenderer.Page p = renderer.openPage(page)) {
                float fit = Math.min(wide / (float) p.getWidth(), wide * Book.PAGE_H / Book.PAGE_W / p.getHeight());
                Bitmap b = Bitmap.createBitmap(Math.max(1, Math.round(p.getWidth() * fit)),
                        Math.max(1, Math.round(p.getHeight() * fit)), Bitmap.Config.ARGB_8888);
                b.eraseColor(Color.WHITE);
                p.render(b, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);
                return b;
            }
        } catch (Exception | OutOfMemoryError ex) {
            Log.e("InkleafPdf", "cannot render " + name + " page " + page, ex);
            shut();
            return null;
        }
    }

    private void shut() {
        if (renderer != null) renderer.close(); // Closes the file too.
        renderer = null;
        used = 0;
    }

    /** How many pages a PDF has. */
    static int count(File pdf) throws java.io.IOException {
        try (ParcelFileDescriptor f = ParcelFileDescriptor.open(pdf, ParcelFileDescriptor.MODE_READ_ONLY);
             PdfRenderer r = new PdfRenderer(f)) {
            return r.getPageCount();
        }
    }

    void close() {
        trim();
        closed = true;
        worker.execute(this::shut);
        worker.shutdown();
    }
}
