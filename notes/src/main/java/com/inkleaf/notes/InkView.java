package com.inkleaf.notes;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.DashPathEffect;
import android.graphics.RectF;
import android.graphics.Path;
import android.graphics.Paint;
import android.os.SystemClock;
import android.util.Log;
import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.ViewConfiguration;
import android.widget.OverScroller;
import android.view.View;
import android.widget.Toast;

import java.io.File;
import java.io.IOException;
import java.io.PrintWriter;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.Set;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.Collections;
import java.util.List;
import java.util.Map;

final class InkView extends View {
    private static final String TAG = "InkleafInk";
    /** Fingertips measure about 11 to 14 on this tablet and palms 23 and up. */
    private static final float PALM_SIZE = 20;
    /** While the pen is near or only just lifted, only a touch this small counts: a fingertip, not the hand. */
    private static final float FINGERTIP_SIZE = 16;
    private static final long PALM_QUIET_MS = 500;
    /**
     * A page has one size however the tablet is held, and ink is stored in these units. The page is
     * drawn as wide as the screen, so turning the tablet enlarges it instead of moving anything.
     * 1780 is the height of the writing area in portrait.
     */
    private static final float PAGE_W = 1200, PAGE_H = 1780;

    /** Told when something the toolbar shows may have changed. */
    interface Listener {
        /** A link was tapped with a finger. */
        default void onLink(String payload) {
        }

        void onTidyState(boolean selecting, boolean previewing);
        void onHistory();
        /** A tap where a text box should be, or on one. Page units. */
        void onTextAt(float x, float y, Stroke box);
        /** The lasso's choice appeared, moved or went; {@code box} is in view pixels, null when none. */
        void onSelection(RectF box);
    }

    /** Taps place and edit text boxes instead of drawing. */
    boolean textMode;
    /** Tape is stuck down in straight strips, and a tap on a strip peels it back. */
    boolean tapeMode;
    private float downX, downY;
    private boolean tapping;

    /** The lasso: a loop picks things up, which can then be dragged, resized, copied or recoloured. */
    boolean lasso;
    /** Which of Stroke's kinds the lasso picks up. */
    final boolean[] pickable = {true, true, true, true, true};
    private final List<Stroke> selected = new ArrayList<>();
    private final Set<Stroke> held = Collections.newSetFromMap(new IdentityHashMap<Stroke, Boolean>());
    private RectF selection;
    private static final List<Stroke> clipboard = new ArrayList<>();
    private int drag; // 0 none, 1 moving, 2 resizing
    private float dragX, dragY, moveX, moveY, grow = 1, pinX, pinY;
    private final Paint box = new Paint(Paint.ANTI_ALIAS_FLAG), knob = new Paint(Paint.ANTI_ALIAS_FLAG);

    /** Rubbing back and forth over writing with a pen removes it. */
    boolean scribbleErase;
    /** Snap a shape when the pen holds still; on the shape tool this is "pause to finish shape". */
    boolean holdToShape, pauseShape = true;
    private boolean snapped;
    private float stillX, stillY;
    private final Runnable settleShape = this::snapShape;

    Listener listener;
    /** Told of each stroke as it is finished, while a recording is being made. */
    java.util.function.Consumer<Stroke> written;
    /** While a recording plays: a finger on a stroke. True if it went to that moment. */
    java.util.function.Predicate<Stroke> touched;

    List<Stroke> strokes() {
        return history.strokes;
    }

    /** Frames one written line for a few seconds. */
    void point(List<Stroke> line) {
        spot(line);
        spotWhole = true;
        postDelayed(() -> {
            if (spotted == line) spot(null);
        }, 4000);
    }

    /** When the pen came down for the stroke being written. */
    long strokeBegan;

    // ---- Pulling past the end for a new page ----

    /** This drag began at the very end, so going on upwards asks for a new page. */
    private boolean atEnd;
    /** How far the finger has gone past the end, in screen pixels; 0 when not pulling. */
    private float pulledPast;
    private boolean pageReady;
    private android.animation.ValueAnimator arrival;
    /** The page just added, framed while it settles in; -1 for none. */
    private int arriving = -1;
    private float arrivingLight;
    private final Paint chip = new Paint(Paint.ANTI_ALIAS_FLAG);

    private float pullNeeded() {
        return 110 * getResources().getDisplayMetrics().density;
    }

    /** The drag upwards from the end: the page gives only a little, and the chip below fills. */
    private void pullOn(float past) {
        pulledPast = past;
        float half = getHeight() / scale / 2;
        scrollY = Math.min(Math.max(scrollFrom, book.pages.size() * PAGE_H - half), scrollFrom + past * 0.4f / scale);
        boolean ready = past >= pullNeeded();
        if (ready && !pageReady) performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS);
        pageReady = ready;
        invalidate();
    }

    /** The finger came off: a new page if pulled far enough, and otherwise back to where the drag began. */
    private void letGoOfEnd() {
        boolean add = pageReady;
        pulledPast = 0;
        pageReady = false;
        if (!add) {
            scroller.startScroll((int) scrollX, (int) scrollY, 0, (int) scrollFrom - (int) scrollY, 300);
            postInvalidateOnAnimation();
            return;
        }
        final int at = book.pages.size();
        final String paper = book.pages.get(at - 1).template;
        final Book.Page page = new Book.Page();
        page.template = paper;
        editPages(() -> book.insert(history.strokes, at, page));
        redraw();
        // The new sheet rises into place, its top a third of the way down, ready to be written on.
        final float from = scrollY, to = Math.min(maxScroll(), at * PAGE_H - getHeight() / scale * 0.35f);
        arriving = at;
        arrival = android.animation.ValueAnimator.ofFloat(0, 1);
        arrival.setDuration(620);
        arrival.addUpdateListener(a -> {
            float t = a.getAnimatedFraction();
            scrollY = from + (to - from) * Ui.SPRING.getInterpolation(t);
            arrivingLight = 1 - t;
            if (t >= 1) arriving = -1;
            invalidate();
        });
        arrival.start();
    }

    private void drawArrival(Canvas c) {
        if (arriving < 0 || arriving >= book.pages.size()) return;
        chip.setStyle(Paint.Style.STROKE);
        chip.setStrokeWidth(10 / scale);
        chip.setColor(Ui.BLUE);
        chip.setAlpha(Math.round(255 * arrivingLight));
        c.drawRect(6, arriving * PAGE_H + 12, PAGE_W - 6, (arriving + 1) * PAGE_H - 12, chip);
    }

    /** In screen pixels, at the foot of the view while the end is being pulled. */
    private void drawPullChip(Canvas c) {
        if (pulledPast <= 0) return;
        float dp = getResources().getDisplayMetrics().density, done = Math.min(1, pulledPast / pullNeeded());
        String words = pageReady ? "Release for a new page" : "Pull for a new page";
        chip.setTextSize(15 * dp);
        chip.setTextAlign(Paint.Align.LEFT);
        float wide = chip.measureText(words) + 76 * dp, tall = 46 * dp;
        float left = (getWidth() - wide) / 2, top = getHeight() - tall - 14 * dp - 22 * dp * done;
        chip.setStyle(Paint.Style.FILL);
        chip.setColor(0xF2222326);
        chip.setAlpha(Math.round(255 * Math.min(1, done * 3)));
        c.drawRoundRect(left, top, left + wide, top + tall, tall / 2, tall / 2, chip);
        // A ring that closes as the pull goes on, round a plus.
        float cx = left + 28 * dp, cy = top + tall / 2, r = 11 * dp;
        chip.setStyle(Paint.Style.STROKE);
        chip.setStrokeWidth(2.5f * dp);
        chip.setColor(Ui.BLUE);
        c.drawArc(cx - r, cy - r, cx + r, cy + r, -90, 360 * done, false, chip);
        float arm = pageReady ? 6 * dp : 4.5f * dp;
        chip.setColor(Color.WHITE);
        c.drawLine(cx - arm, cy, cx + arm, cy, chip);
        c.drawLine(cx, cy - arm, cx, cy + arm, chip);
        chip.setStyle(Paint.Style.FILL);
        c.drawText(words, left + 52 * dp, cy + 5.5f * dp, chip);
    }

    // ---- Replaying a recording: what has not been reached yet is shown faint, and is written again as it comes ----

    private final java.util.Set<Stroke> unsaid = Collections.newSetFromMap(new java.util.IdentityHashMap<>());
    private final java.util.Map<Stroke, Stroke> ghosts = new java.util.IdentityHashMap<>();
    /** As much of the stroke now being written again as has been reached. */
    private Stroke trace;
    /** The page was moved by hand, so the replay leaves it where it was put. */
    private boolean wandered;

    void replayStart(java.util.Collection<Stroke> pending) {
        unsaid.clear();
        unsaid.addAll(pending);
        trace = null;
        redraw();
        invalidate();
    }

    void replaySaid(Stroke s) {
        if (!unsaid.remove(s)) return;
        repaint(grow(null, s));
        invalidate();
    }

    void replayTrace(Stroke s, float part) {
        if (s == null && trace == null) return;
        trace = null;
        if (s != null && s.writing()) {
            trace = s.like();
            int points = Math.max(1, Math.min(s.size(), Math.round(s.size() * part)));
            for (int i = 0; i < points; i++) trace.add(s.x(i), s.y(i), s.p(i));
        }
        invalidate();
    }

    /** Brings the writing being replayed into view, unless the page has since been moved by hand. */
    void replayFollow(Stroke s) {
        if (wandered || !scroller.isFinished() || scrollId != -1 || penId != -1) return;
        float[] b = s.bounds();
        float seen = getHeight() / scale;
        if (b[1] >= scrollY && b[3] <= scrollY + seen) return;
        int to = (int) Math.max(0, Math.min(maxScroll(), b[1] - seen * 0.35f));
        scroller.startScroll((int) scrollX, (int) scrollY, 0, to - (int) scrollY, 450);
        postInvalidateOnAnimation();
    }

    void replayFollowAgain() {
        wandered = false;
    }

    /** Puts everything back. Safe when nothing is being replayed. */
    void replayEnd() {
        wandered = false;
        if (unsaid.isEmpty() && trace == null) return;
        unsaid.clear();
        ghosts.clear();
        trace = null;
        redraw();
        invalidate();
    }

    /** How a stroke looks just now: itself, faint if the replay has not reached it, or null for not at all. */
    private Stroke shown(Stroke s) {
        if (unsaid.isEmpty() || !unsaid.contains(s)) return s;
        if (!s.writing()) return null;
        Stroke faint = ghosts.get(s);
        if (faint == null) {
            faint = s.like();
            for (int i = 0; i < s.size(); i++) faint.add(s.x(i), s.y(i), s.p(i));
            int paper = book.paper, ink = s.color;
            faint.color = 0xFF000000 | mix(ink >> 16 & 255, paper >> 16 & 255) << 16
                    | mix(ink >> 8 & 255, paper >> 8 & 255) << 8 | mix(ink & 255, paper & 255);
            ghosts.put(s, faint);
        }
        return faint;
    }

    private static int mix(int ink, int paper) {
        return Math.round(ink * 0.2f + paper * 0.8f);
    }

    private boolean selecting, previewing;
    private Stroke loop;
    /** Screen pixels per page unit: {@code base} fits the page to the screen, times the zoom. */
    private float scale = 1, base = 1, zoom = 1;
    private static final float SMALLEST_ZOOM = 0.5f, LARGEST_ZOOM = 4;
    /**
     * The page point at the screen's top left, in page units; either may lie off the page. The two
     * scrollStart values are where the finger was, in pixels.
     */
    private float scrollX, scrollY, scrollStartX, scrollStartY, scrollFromX, scrollFrom;
    /** A drag that set off nearly straight up or down does not wander sideways. */
    private boolean uprightOnly;
    private int scrollId = -1;
    /** The page last written on or tapped, or -1. */
    private int touchedPage = -1;
    private boolean scrolling, penHovering;
    /** The scrolling finger landed beside the pen: it must travel further, and neither taps nor holds. */
    private boolean wary;
    /** This touch has had a second finger; it stopped a fling; it is dragging something. */
    private boolean crowd, flung, grabbed;
    /** The shape whose dots are showing, the dot being dragged (-1: none), and how it looks so far. */
    private ShapeEdit picked;
    private int pulled = -1;
    private Stroke pulledTo;
    private boolean fingerPulls;
    /** In place of a dot's number: the whole picked shape is being moved, from here. */
    private static final int WHOLE = 1000;
    private float moveFromX, moveFromY;
    /** How long a finger rests on a sticker or picture before it can move it. */
    private static final long HOLD_MS = 450;
    private float fingerX, fingerY;
    /** Two fingers are sizing the chosen things, not zooming the page. */
    private boolean sizing;
    private final Runnable holdGrab = this::takeHold;
    private int pinchA = -1, pinchB = -1;
    private boolean pinching;
    private float startSpan, startZoom, startMidX, startMidY, anchorX, anchorY;
    private long penUpTime;
    private final float scrollSlop;
    private final Paint lassoPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    final History history = new History();
    boolean eraser, prediction = true, fingerDraw;
    /** Rub out only what is touched, instead of whole strokes. */
    boolean eraseArea;
    float eraserRadius = 22;
    /** The drawing tool in hand, and how it is set. */
    int tool = Stroke.BALL;
    int penColor = Stroke.NAVY;
    float penWeight = 1, roundness = Stroke.ROUNDEST;
    /** Highlighter only: a straight line from where the pen went down to where it is. */
    boolean straight;
    boolean onlyHighlighter;
    /** The laser points and fades; nothing of it is kept. */
    boolean laser;
    /** A single spot of light, in place of a fading line. */
    boolean laserDot;
    int laserColor = 0xFFFF2D55;
    private final ArrayList<float[]> trail = new ArrayList<>();
    private final Paint glow = new Paint(Paint.ANTI_ALIAS_FLAG);
    private static final float TRAIL_MS = 900;
    private final long since = SystemClock.uptimeMillis();
    private boolean pointing, newTrail;
    private final Brush brush = new Brush();
    private final Paint gutter = new Paint();
    private final Paint label = new Paint(Paint.ANTI_ALIAS_FLAG);

    private final Paint ink = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint ruled = new Paint();
    private final TapGesture taps;
    /** The page is cached as quarter-screen tiles, so scrolling only has to move pictures. */
    private static final int MAX_TILES = 12;
    private final LinkedHashMap<Long, Bitmap> tiles = new LinkedHashMap<>(16, 0.75f, true);
    /** The scale the cached tiles were painted at; a pinch stretches them until it ends. */
    private float tileScale = 1;
    private int tileW;
    private static final int OUTSIDE = 0xFF18181B;

    private static long key(int row, int col) {
        return (long) row << 32 | col & 0xFFFFFFFFL;
    }

    private static int rowOf(long key) {
        return (int) (key >> 32);
    }

    private static int colOf(long key) {
        return (int) key;
    }
    private final ArrayDeque<Bitmap> spare = new ArrayDeque<>();
    private final Canvas tileCanvas = new Canvas();
    private int tileH;
    private final OverScroller scroller;
    private VelocityTracker velocity;
    private final ExecutorService disk = Executors.newSingleThreadExecutor();
    private final File file;

    private int penId = -1;
    private Stroke live;
    private boolean erasing, penIsFinger;
    /** While erasing: strokes taken out, and what is left of the ones only partly rubbed out. */
    private final Set<Stroke> erased = Collections.newSetFromMap(new IdentityHashMap<Stroke, Boolean>());
    private final List<Stroke> pieces = new ArrayList<>();
    private RectF dirty;
    private float eraseX, eraseY;
    private boolean eraseStarted;
    private final Paint cursor = new Paint(Paint.ANTI_ALIAS_FLAG);

    Book book;
    private final Templates templates = new Templates();
    private final PdfPages sheets;
    private final Paint sheet = new Paint(Paint.FILTER_BITMAP_FLAG);
    /** Told when pages are added, removed, marked or redrawn. */
    Runnable onPages;
    /** Told which page is in view, counted from 0, and how many there are, whenever either changes. */
    java.util.function.BiConsumer<Integer, Integer> onPageInView;
    private int shownPage = -1, shownCount;

    InkView(Context context, File file) {
        super(context);
        this.file = file;
        scroller = new OverScroller(context);
        ink.setStrokeCap(Paint.Cap.ROUND);
        glow.setStrokeCap(Paint.Cap.ROUND);
        ruled.setColor(Color.rgb(205, 215, 230));
        gutter.setColor(0xFF2A2A2E);
        taps = new TapGesture(30 * getResources().getDisplayMetrics().density);
        scrollSlop = 12 * getResources().getDisplayMetrics().density;
        cursor.setStyle(Paint.Style.STROKE);
        cursor.setStrokeWidth(2);
        cursor.setColor(0xFF777780);
        lassoPaint.setColor(Color.rgb(30, 110, 220));
        lassoPaint.setStyle(Paint.Style.STROKE);
        lassoPaint.setStrokeWidth(3);
        lassoPaint.setPathEffect(new DashPathEffect(new float[]{14, 10}, 0));
        load();
        File folder = file.getParentFile();
        book = Book.read(folder);
        for (Stroke s : history.strokes) while (book.pages.size() <= Book.pageOf(s)) book.pages.add(new Book.Page());
        brush.night = Templates.dark(book.paper);
        brush.folder = folder;
        brush.arrived = where -> {
            repaint(where);
            invalidate();
        };
        sheets = new PdfPages(folder, getResources().getDisplayMetrics().widthPixels, this::redraw);
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldW, int oldH) {
        if (w <= 0 || h <= 0) return;
        cancelPen();
        stopFling();
        scrollId = -1;
        base = w / PAGE_W;
        scale = base * zoom;
        scrollX = naturalX(scrollX);
        scrollY = Math.min(scrollY, maxScroll());
        tileW = (w + 1) / 2;
        tileH = (h + 1) / 2;
        tileScale = scale;
        tiles.clear();
        spare.clear();
        invalidate();
    }

    private float maxScroll() {
        return Math.max(0, book.pages.size() * PAGE_H - getHeight() / scale);
    }

    /** Where a fling may carry the view sideways: within the page, or centred when zoomed out. */
    private float naturalX(float x) {
        float room = PAGE_W - getWidth() / scale;
        return room <= 0 ? room / 2 : Math.max(0, Math.min(room, x));
    }

    /** A drag may go further: until the page fills only half of the screen. */
    private float clampX(float x) {
        float half = getWidth() / scale / 2;
        return Math.max(-half, Math.min(PAGE_W - half, x));
    }

    private float clampY(float y) {
        float half = getHeight() / scale / 2;
        return Math.max(-half, Math.min(Math.max(maxScroll(), book.pages.size() * PAGE_H - half), y));
    }

    private float pageX(float viewX) {
        return viewX / scale + scrollX;
    }

    private float pageY(float viewY) {
        return viewY / scale + scrollY;
    }

    private boolean onPage(float x, float y) {
        return x >= 0 && x <= PAGE_W && y >= 0 && y <= book.pages.size() * PAGE_H;
    }

    /** Test hook: adb swipes draw when finger drawing is on, so tests scroll and zoom with this. */
    void testScroll(float y) {
        scrollY = y;
        invalidate();
    }

    void testZoom(float z, float x) {
        zoom = z;
        scale = base * zoom;
        scrollX = z == 1 && x == 0 ? 0 : x;
        redraw();
    }

    /** The page content changed: every cached tile is out of date. */
    void redraw() {
        boxStale = true;
        spare.addAll(tiles.values());
        tiles.clear();
        tileScale = scale;
        invalidate();
    }

    private Bitmap tile(int row, int col) {
        Bitmap b = tiles.get(key(row, col));
        if (b != null) return b;
        if (tiles.size() >= MAX_TILES) {
            Iterator<Bitmap> oldest = tiles.values().iterator();
            spare.add(oldest.next());
            oldest.remove();
        }
        b = spare.poll();
        if (b == null) b = Bitmap.createBitmap(tileW, tileH, Bitmap.Config.RGB_565);
        render(b, row, col, null);
        tiles.put(key(row, col), b);
        return b;
    }

    /** Redraws only one patch of the page in the cached tiles, which keeps erasing quick. */
    private void repaint(RectF patch) {
        boxStale = true;
        for (Map.Entry<Long, Bitmap> e : tiles.entrySet()) {
            int row = rowOf(e.getKey()), col = colOf(e.getKey());
            if (patch.bottom >= row * tileH / scale && patch.top <= (row + 1) * tileH / scale
                    && patch.right >= col * tileW / scale && patch.left <= (col + 1) * tileW / scale) {
                render(e.getValue(), row, col, patch);
            }
        }
    }

    private void render(Bitmap b, int row, int col, RectF patch) {
        brush.pixels = scale;
        sheets.zoom(zoom);
        RectF area = new RectF(col * tileW / scale, row * tileH / scale,
                (col + 1) * tileW / scale, (row + 1) * tileH / scale);
        tileCanvas.setBitmap(b);
        tileCanvas.save();
        tileCanvas.translate(-col * tileW, -row * tileH);
        tileCanvas.scale(scale, scale);
        if (patch != null) tileCanvas.clipRect(patch);
        tileCanvas.drawColor(OUTSIDE);
        int pages = book.pages.size();
        if (area.right > 0 && area.left < PAGE_W) {
            sheet.setColor(book.paper);
            for (int i = Math.max(0, (int) (area.top / PAGE_H)); i < pages && i * PAGE_H < area.bottom; i++) {
                tileCanvas.drawRect(0, i * PAGE_H, PAGE_W, (i + 1) * PAGE_H, sheet);
                sheet.setColor(0xFF000000);
                drawPaper(i);
                sheet.setColor(book.paper);
            }
        }
        for (int i = 1; i <= pages; i++) tileCanvas.drawRect(0, i * PAGE_H - 9, PAGE_W, i * PAGE_H + 9, gutter);
        for (Stroke s : history.strokes) {
            if (erased.contains(s) || held.contains(s) || !touches(s, patch)) continue;
            Stroke as = shown(s);
            if (as != null) draw(as, area);
        }
        for (Stroke s : pieces) if (touches(s, patch)) draw(s, area);
        // A see-through stroke still under the pen is drawn over the page instead (see onDraw).
        if (live != null && !live.overlay()) draw(live, area);
        tileCanvas.restore();
    }

    private void drawPaper(int i) {
        Book.Page page = book.pages.get(i);
        tileCanvas.save();
        tileCanvas.translate(0, i * PAGE_H);
        tileCanvas.clipRect(0, 0, PAGE_W, PAGE_H);
        if (page.pdf.isEmpty()) {
            templates.draw(tileCanvas, book.templateOf(i), book.paper, i * PAGE_H);
        } else {
            Bitmap picture = sheets.get(page.pdf, page.pdfPage);
            if (picture != null) tileCanvas.drawBitmap(picture, null, sheetBox(picture), sheet);
        }
        tileCanvas.restore();
    }

    /** Where a PDF page lies on ours: as wide as it, unless that would make it too tall. */
    static RectF sheetBox(Bitmap picture) {
        float fit = Math.min(PAGE_W / picture.getWidth(), PAGE_H / picture.getHeight());
        float w = picture.getWidth() * fit;
        return new RectF((PAGE_W - w) / 2, 0, (PAGE_W + w) / 2, picture.getHeight() * fit);
    }

    // ---- Pages ----

    /**
     * The page being worked on: the one the pen or a finger last touched while enough of it is still in
     * view, otherwise the one a third of the way down the screen.
     */
    int currentPage() {
        int count = book.pages.size();
        if (touchedPage >= 0 && touchedPage < count) {
            float seen = Math.min((touchedPage + 1) * PAGE_H, scrollY + getHeight() / scale) - Math.max(touchedPage * PAGE_H, scrollY);
            if (seen > getHeight() / scale * 0.15f) return touchedPage;
        }
        return Math.max(0, Math.min(count - 1, (int) ((scrollY + getHeight() / scale / 3) / PAGE_H)));
    }

    /** A touch on the page at this height (in page units) makes it the page in hand. */
    private void touchedAt(float pageY) {
        touchedPage = Math.max(0, Math.min(book.pages.size() - 1, (int) (pageY / PAGE_H)));
    }

    private void tellPage() {
        int page = currentPage(), count = book.pages.size();
        if (onPageInView == null || page == shownPage && count == shownCount) return;
        shownPage = page;
        shownCount = count;
        // Not while drawing: changing a label here would ask for layout in the middle of it.
        post(() -> onPageInView.accept(page, count));
    }

    /** Whether the pen is down, near, or only just lifted, so a touch is likely the writing hand. */
    boolean penBusy() {
        return penId != -1 && !penIsFinger || penHovering || SystemClock.uptimeMillis() - penUpTime < PALM_QUIET_MS;
    }

    /** Whether a new finger might be the writing hand: the pen is near, or only just lifted. */
    private boolean penNear(long time) {
        return penHovering || time - penUpTime < PALM_QUIET_MS;
    }

    /** How big a touch may be and still count as a finger. */
    private float fingerLimit(long time) {
        return penNear(time) ? FINGERTIP_SIZE : PALM_SIZE;
    }

    /** How far down the view is, in page units; kept so that a notebook opens where it was left. */
    float place() {
        return scrollY;
    }

    /** Called before the view is first laid out, which brings it within the pages there are now. */
    void startAt(float y) {
        scrollY = y;
    }

    void showPage(int i) {
        touchedPage = -1;
        stopFling();
        scrollY = Math.max(0, Math.min(maxScroll(), i * PAGE_H));
        if (selection != null) reportSelection();
        invalidate();
    }

    private void settle() {
        dropSelection();
        if (previewing) keepTidy();
    }

    /** Makes a change to the page order as one edit that undo takes back. */
    private void editPages(java.util.function.Supplier<List<Stroke>> change) {
        settle();
        final List<Book.Page> before = new ArrayList<>(book.pages);
        List<Stroke> after = change.get();
        final List<Book.Page> then = new ArrayList<>(book.pages);
        history.commitPages(after, () -> usePages(before), () -> usePages(then));
        pagesChanged();
    }

    private void usePages(List<Book.Page> pages) {
        book.pages.clear();
        book.pages.addAll(pages);
        writeBook();
        scrollY = Math.min(scrollY, maxScroll());
        if (onPages != null) onPages.run();
    }

    void addPage(int at) {
        addPage(at, new Book.Page());
    }

    /** Puts a ready-made page (a picture, say) at a place. */
    void addPage(int at, Book.Page page) {
        editPages(() -> book.insert(history.strokes, at, page));
        showPage(at);
    }

    void removePage(int at) {
        editPages(() -> book.remove(history.strokes, at));
        showPage(Math.min(at, book.pages.size() - 1));
    }

    void duplicatePage(int at) {
        editPages(() -> book.duplicate(history.strokes, at));
        showPage(at + 1);
    }

    void swapPages(int a, int b) {
        if (a < 0 || b < 0 || a >= book.pages.size() || b >= book.pages.size()) return;
        editPages(() -> book.swap(history.strokes, a, b));
    }

    /** {@code page} -1 sets the whole notebook's template. */
    void setTemplate(int page, String id) {
        if (page < 0) {
            book.template = id;
            for (Book.Page p : book.pages) p.template = "";
        } else {
            book.pages.get(page).template = id;
        }
        pagesChanged();
    }

    void setPaper(int color) {
        book.paper = color;
        brush.night = Templates.dark(color);
        pagesChanged();
    }

    /** After a change to the book: redraw, and write book and ink. */
    void pagesChanged() {
        writeBook();
        redraw();
        save();
        if (onPages != null) onPages.run();
    }

    private void writeBook() {
        final Book copy = new Book();
        copy.template = book.template;
        copy.cover = book.cover;
        copy.paper = book.paper;
        for (Book.Page p : book.pages) copy.pages.add(p.copy());
        disk.execute(() -> {
            try {
                copy.write(file.getParentFile());
            } catch (IOException ex) {
                Log.e(TAG, "cannot save the pages", ex);
            }
        });
    }

    /** Writing on the last page brings another after it. */
    private void growIfWrittenToTheEnd() {
        int last = book.pages.size() - 1;
        for (int i = history.strokes.size() - 1; i >= 0; i--) {
            if (Book.pageOf(history.strokes.get(i)) < last) continue;
            book.pages.add(new Book.Page());
            writeBook();
            redraw();
            if (onPages != null) onPages.run();
            return;
        }
    }

    /** Runs work on the writing thread, after everything saved so far is on disk. */
    void afterSaved(Runnable work) {
        disk.execute(work);
    }

    /** Drops the cached picture of the page while it is out of sight; it is drawn again when shown. */
    void trim() {
        cancelPen();
        stopFling();
        dropSelection();
        forget();
    }

    /** Lets go of every picture of the page; what is chosen or being written is left alone. */
    void forget() {
        tiles.clear();
        spare.clear();
        boxPicture = null;
        sheets.trim();
        invalidate();
    }

    void release() {
        sheets.close();
    }

    private static boolean touches(Stroke s, RectF patch) {
        if (patch == null) return true;
        float[] b = s.bounds();
        float r = s.reach();
        return b[2] >= patch.left - r && b[0] <= patch.right + r && b[3] >= patch.top - r && b[1] <= patch.bottom + r;
    }

    private void draw(Stroke s, RectF area) {
        float[] box = s.bounds();
        float r = s.reach();
        if (box[3] < area.top - r || box[1] > area.bottom + r || box[2] < area.left - r || box[0] > area.right + r) return;
        brush.stroke(tileCanvas, s);
    }

    /** Adds the newest piece of the pen's stroke to whichever cached tiles it crosses. */
    private void drawLive(int i) {
        int from = Math.max(0, i - 1);
        float ax = live.x(from), bx = live.x(i), ay = live.y(from), by = live.y(i), r = live.reach();
        int top = (int) Math.floor((Math.min(ay, by) - r) * scale / tileH);
        int bottom = (int) Math.floor((Math.max(ay, by) + r) * scale / tileH);
        int left = (int) Math.floor((Math.min(ax, bx) - r) * scale / tileW);
        int right = (int) Math.floor((Math.max(ax, bx) + r) * scale / tileW);
        for (int row = top; row <= bottom; row++) {
            for (int col = left; col <= right; col++) {
                Bitmap tile = tiles.get(key(row, col));
                if (tile == null) continue;
                tileCanvas.setBitmap(tile);
                tileCanvas.save();
                tileCanvas.translate(-col * tileW, -row * tileH);
                tileCanvas.scale(scale, scale);
                brush.segment(tileCanvas, live, i, -1);
                tileCanvas.restore();
            }
        }
    }

    @Override
    protected void onDraw(Canvas c) {
        if (scroller.computeScrollOffset()) {
            scrollX = scroller.getCurrX();
            scrollY = scroller.getCurrY();
            if (selection != null) reportSelection();
            postInvalidateOnAnimation();
        }
        float left = scrollX * scale, top = scrollY * scale;
        if (pinching) {
            drawStretched(c);
        } else {
            int lastRow = (int) Math.floor((top + getHeight() - 1) / tileH);
            int lastCol = (int) Math.floor((left + getWidth() - 1) / tileW);
            for (int row = (int) Math.floor(top / tileH); row <= lastRow; row++) {
                for (int col = (int) Math.floor(left / tileW); col <= lastCol; col++) {
                    c.drawBitmap(tile(row, col), Math.round(col * tileW - left), Math.round(row * tileH - top), null);
                }
            }
        }
        tellPage();
        c.save();
        c.translate(-left, -top);
        c.scale(scale, scale);
        if (loop != null) {
            Path path = new Path();
            for (int i = 0; i < loop.size(); i++) {
                if (i == 0) path.moveTo(loop.x(i), loop.y(i));
                else path.lineTo(loop.x(i), loop.y(i));
            }
            c.drawPath(path, lassoPaint);
        }
        if (erasing && penId != -1 && eraseStarted) c.drawCircle(eraseX, eraseY, eraserRadius, cursor);
        if (live != null && live.overlay()) brush.stroke(c, live);
        if (prediction && live != null && !live.overlay() && live.size() > 1) {
            int n = live.size() - 1;
            float dx = (live.x(n) - live.x(n - 1)) * 2, dy = (live.y(n) - live.y(n - 1)) * 2;
            double len = Math.hypot(dx, dy);
            if (len > 30) {
                dx *= 30 / len;
                dy *= 30 / len;
            }
            ink.setColor(live.color);
            ink.setStrokeWidth(live.width(live.press(n)));
            c.drawLine(live.x(n), live.y(n), live.x(n) + dx, live.y(n) + dy, ink);
        }
        drawSelection(c);
        drawDots(c);
        drawSpot(c);
        drawArrival(c);
        if (trace != null) brush.stroke(c, trace);
        drawBoxFrame(c);
        drawTrail(c);
        c.restore();
        if (pinching) drawPercent(c);
        drawRuler(c);
        drawPullChip(c);
        drawZoomBox(c);
        drawFade(c);
    }

    // ---- The fade of an undo ----

    /** Whether undo and redo by finger tap fade the change in. */
    boolean fadeUndo = true;
    private Bitmap fadeFrom;
    private long fadeStart;
    private final Paint fadePaint = new Paint();
    private static final int FADE_MS = 220;

    /**
     * Makes a change, and lets the page as it was fade into the page as it is. The picture of the old
     * page lives only as long as the fade, and any touch ends it.
     */
    private boolean fading(java.util.function.BooleanSupplier change) {
        if (!fadeUndo || getWidth() == 0 || getHeight() == 0 || fadeFrom != null) return change.getAsBoolean();
        Bitmap before = null;
        try {
            before = Bitmap.createBitmap(getWidth(), getHeight(), Bitmap.Config.RGB_565);
            draw(new Canvas(before));
        } catch (OutOfMemoryError tight) {
            if (before != null) before.recycle();
            return change.getAsBoolean();
        }
        boolean changed = change.getAsBoolean();
        if (!changed) {
            before.recycle();
            return false;
        }
        fadeFrom = before;
        fadeStart = SystemClock.uptimeMillis();
        invalidate();
        return true;
    }

    private void endFade() {
        if (fadeFrom == null) return;
        fadeFrom.recycle();
        fadeFrom = null;
        invalidate();
    }

    private void drawFade(Canvas c) {
        if (fadeFrom == null) return;
        float t = (SystemClock.uptimeMillis() - fadeStart) / (float) FADE_MS;
        if (t >= 1) {
            endFade();
            return;
        }
        fadePaint.setAlpha(Math.round(255 * (1 - t) * (1 - t)));
        c.drawBitmap(fadeFrom, 0, 0, fadePaint);
        postInvalidateOnAnimation();
    }

    /**
     * While two fingers are zooming nothing new is painted: the tiles there are get stretched, over
     * plain paper for what they do not cover.
     */
    private void drawStretched(Canvas c) {
        c.drawColor(OUTSIDE);
        sheet.setColor(book.paper);
        for (int i = 0; i < book.pages.size(); i++) {
            float y = (i * PAGE_H - scrollY) * scale;
            if (y > getHeight() || y + PAGE_H * scale < 0) continue;
            c.drawRect(-scrollX * scale, y, (PAGE_W - scrollX) * scale, y + PAGE_H * scale - 9 * scale, sheet);
        }
        sheet.setColor(0xFF000000);
        RectF to = new RectF();
        for (Map.Entry<Long, Bitmap> e : tiles.entrySet()) {
            int row = rowOf(e.getKey()), col = colOf(e.getKey());
            to.set((col * tileW / tileScale - scrollX) * scale, (row * tileH / tileScale - scrollY) * scale,
                    ((col + 1) * tileW / tileScale - scrollX) * scale, ((row + 1) * tileH / tileScale - scrollY) * scale);
            if (to.right > 0 && to.bottom > 0 && to.left < getWidth() && to.top < getHeight()) {
                c.drawBitmap(e.getValue(), null, to, sheet);
            }
        }
    }

    private void drawPercent(Canvas c) {
        String words = Math.round(zoom * 100) + "%";
        label.setTextSize(15 * getResources().getDisplayMetrics().density);
        float w = label.measureText(words), h = label.getTextSize(), x = getWidth() / 2f, y = h * 2.2f;
        label.setColor(0xD9222326);
        c.drawRoundRect(x - w / 2 - h, y - h * 1.4f, x + w / 2 + h, y + h * 0.7f, h * 1.1f, h * 1.1f, label);
        label.setColor(Color.WHITE);
        c.drawText(words, x - w / 2, y, label);
    }

    /**
     * The laser: a bright spot with a soft halo, and behind it (unless in dot mode) a thin line that
     * narrows and fades.
     */
    private void drawTrail(Canvas c) {
        float now = SystemClock.uptimeMillis() - since;
        while (!trail.isEmpty() && now - trail.get(0)[2] > TRAIL_MS) trail.remove(0);
        if (trail.isEmpty()) return;
        int core = Pens.mix(laserColor, 0xFFFFFFFF, 0.55f);
        int last = trail.size() - 1;
        if (!laserDot) {
            for (int pass = 0; pass < 3; pass++) {
                for (int i = 1; i <= last; i++) {
                    float[] to = trail.get(i), from = to[3] == 1 ? to : trail.get(i - 1);
                    float left = Math.max(0, Math.min(1, 1 - (now - to[2]) / TRAIL_MS));
                    // Round caps would overlap into beads in the see-through halo.
                    glow.setStrokeCap(pass == 0 ? Paint.Cap.BUTT : Paint.Cap.ROUND);
                    glow.setColor(pass == 2 ? core : laserColor);
                    glow.setAlpha(Math.round(255 * left * (pass == 0 ? 0.16f : 1)));
                    glow.setStrokeWidth((pass == 0 ? 11 : pass == 1 ? 4.6f : 1.6f) * (0.25f + 0.75f * left));
                    c.drawLine(from[0], from[1], to[0] + 0.01f, to[1], glow);
                }
            }
        }
        glow.setStrokeCap(Paint.Cap.ROUND);
        // The spot stays while the pen is down and fades once it lifts.
        float[] head = trail.get(last);
        float left = penId != -1 && pointing ? 1 : Math.max(0, 1 - (now - head[2]) / TRAIL_MS);
        spot(c, head, 15, laserColor, 0.14f * left);
        spot(c, head, 9, laserColor, 0.3f * left);
        spot(c, head, 5.5f, laserColor, left);
        spot(c, head, 2.6f, Pens.mix(laserColor, 0xFFFFFFFF, 0.85f), left);
        if (penId != -1 && pointing) head[2] = now;
        postInvalidateOnAnimation();
    }

    private void spot(Canvas c, float[] at, float radius, int color, float alpha) {
        glow.setColor(color);
        glow.setAlpha(Math.round(255 * alpha));
        glow.setStrokeWidth(radius * 2);
        c.drawPoint(at[0], at[1], glow);
    }

    private static boolean isPen(MotionEvent e, int index) {
        int t = e.getToolType(index);
        return t == MotionEvent.TOOL_TYPE_STYLUS || t == MotionEvent.TOOL_TYPE_ERASER;
    }

    @Override
    public boolean onHoverEvent(MotionEvent e) {
        if (isPen(e, 0)) {
            penHovering = e.getActionMasked() != MotionEvent.ACTION_HOVER_EXIT;
            if (e.getActionMasked() == MotionEvent.ACTION_HOVER_ENTER) Log.i(TAG, "pen hover");
        }
        return true;
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        if (boxButtons(e)) {
            invalidate();
            return true;
        }
        if (rulerTouch(e)) return true;
        int action = e.getActionMasked();
        int index = e.getActionIndex();
        int id = e.getPointerId(index);
        if (fadeFrom != null) endFade();
        // Any finger or pen arriving or leaving ends the wait for a hold; a lone new finger starts it again.
        if (action != MotionEvent.ACTION_MOVE) removeCallbacks(holdGrab);
        switch (action) {
            case MotionEvent.ACTION_DOWN:
                taps.reset();
                scrollId = -1;
                scrolling = false;
                crowd = false;
                grabbed = false;
                flung = !scroller.isFinished();
                // fall through
            case MotionEvent.ACTION_POINTER_DOWN:
                if (action == MotionEvent.ACTION_POINTER_DOWN) {
                    crowd = true;
                    endBoxDrag();
                }
                if (isPen(e, index)) {
                    taps.spoil();
                    endBoxDrag();
                    endPinch();
                    dropGrab();
                    cancelPen();
                    requestUnbufferedDispatch(e);
                    penIsFinger = false;
                    penHovering = false;
                    scrollId = -1;
                    startPen(e, index);
                } else {
                    taps.down(id, e.getX(index), e.getY(index), e.getEventTime());
                    if (penId != -1 && !penIsFinger) taps.spoil();
                    if (fingerDraw && action == MotionEvent.ACTION_DOWN) {
                        penIsFinger = true;
                        startPen(e, index);
                    } else {
                        // A second finger means a tap gesture, not a finger-drawn stroke.
                        if (penIsFinger) cancelPen();
                        // A finger on the writing box neither scrolls nor zooms; it can still tap to undo.
                        if (!fingerDraw && !inBoxArea(e.getY(index))) {
                            // With the writing box open, a finger inside its frame carries the frame;
                            // anywhere else on the page it scrolls the page as usual.
                            if (insideFrame(e.getX(index), e.getY(index))) startBoxDrag(e, index);
                            else considerScroll(e, index);
                            watchPinch(e);
                        } else if (!fingerDraw) {
                            startBoxDrag(e, index);
                        }
                    }
                }
                break;
            case MotionEvent.ACTION_MOVE:
                if (scrollId != -1 && velocity != null) velocity.addMovement(e);
                for (int i = 0; i < e.getPointerCount(); i++) {
                    if (e.getPointerId(i) == penId) movePen(e, i);
                    if (e.getPointerId(i) != penId || penIsFinger) {
                        taps.move(e.getPointerId(i), e.getX(i), e.getY(i));
                        // Beside the pen, a touch that spreads before it has moved anything is the hand settling.
                        float limit = wary && !scrolling && e.getPointerId(i) == scrollId ? FINGERTIP_SIZE : PALM_SIZE;
                        if (e.getTouchMajor(i) > limit && !penIsFinger) {
                            taps.spoil("palm");
                            if (e.getPointerId(i) == scrollId) {
                                Log.i(TAG, "scroll dropped as palm: size " + e.getTouchMajor(i) + ", beside pen " + wary);
                                pulledPast = 0;
                                pageReady = false;
                                dropGrab();
                                scrollId = -1;
                            }
                        }
                        if (e.getPointerId(i) == scrollId) drag(e.getX(i), e.getY(i));
                        if (e.getPointerId(i) == boxDragId && zbox != null) boxFinger(e, i);
                    }
                }
                pinch(e);
                break;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_POINTER_UP:
                if (id == penId) endPen();
                if (id == boxDragId) endBoxDrag();
                if (id == pinchA || id == pinchB) endPinch();
                if (id == scrollId) {
                    if (fingerPulls) {
                        endPull();
                        scrollId = -1;
                    } else if (grabbed) {
                        dropLasso();
                        grabbed = false;
                        scrollId = -1;
                    } else {
                        if (!scrolling && !crowd && !flung && !wary && action == MotionEvent.ACTION_UP
                                && e.getEventTime() - e.getDownTime() < 450) {
                            fingerTap(e.getX(index), e.getY(index));
                        }
                        if (velocity != null) velocity.addMovement(e);
                        endScroll(e);
                    }
                }
                int tapped = taps.up(id, e.getEventTime(), action == MotionEvent.ACTION_UP);
                if (tapped == 2) gesture("2 fingers: undo", fading(() -> undo()));
                if (tapped == 3) gesture("3 fingers: redo", fading(() -> redo()));
                break;
            case MotionEvent.ACTION_CANCEL:
                Log.i(TAG, "touch cancelled by system, pointers=" + e.getPointerCount());
                endBoxDrag();
                pulledPast = 0;
                pageReady = false;
                cancelPen();
                endPinch();
                dropGrab();
                taps.reset();
                scrollId = -1;
                break;
            default:
                break;
        }
        invalidate();
        return true;
    }

    private void gesture(String name, boolean changed) {
        Log.i(TAG, changed ? name : name + " (nothing left)");
        redraw();
        save();
    }

    /** One finger scrolls, unless it looks like a palm or the pen is busy. */
    private void stopFling() {
        if (arrival != null) arrival.cancel();
        arriving = -1;
        scroller.forceFinished(true);
    }

    private void endScroll(MotionEvent e) {
        // Nearly straight again means straight. Done before the fling, which starts from here.
        if (scrolling && Math.abs(scrollX - naturalX(scrollX)) < getWidth() / scale * 0.035f) {
            scrollX = naturalX(scrollX);
            if (selection != null) reportSelection();
        }
        if (pulledPast > 0) {
            // A finger that leaves at speed was flicking to look for more, not asking for a page.
            if (velocity != null) {
                velocity.computeCurrentVelocity(1000);
                if (-velocity.getYVelocity(scrollId) > 700 * getResources().getDisplayMetrics().density) pageReady = false;
            }
            letGoOfEnd();
        } else if (scrolling && velocity != null) {
            velocity.computeCurrentVelocity(1000, ViewConfiguration.get(getContext()).getScaledMaximumFlingVelocity());
            float speed = velocity.getYVelocity(scrollId);
            float across = uprightOnly ? 0 : velocity.getXVelocity(scrollId);
            if (Math.hypot(across, speed) > ViewConfiguration.get(getContext()).getScaledMinimumFlingVelocity()) {
                // A fling stops at the page's edges; only a drag goes past them.
                scroller.fling((int) scrollX, (int) scrollY, (int) (-across / scale), (int) (-speed / scale),
                        (int) Math.min(scrollX, naturalX(-1e6f)), (int) Math.ceil(Math.max(scrollX, naturalX(1e6f))),
                        (int) Math.min(scrollY, 0), (int) Math.max(scrollY, maxScroll()));
                postInvalidateOnAnimation();
            }
            Log.i(TAG, "scrolled to " + (int) scrollX + "," + (int) scrollY + ", speed " + (int) speed);
        }
        scrollId = -1;
    }

    private void considerScroll(MotionEvent e, int index) {
        if (e.getTouchMajor(index) > fingerLimit(e.getEventTime())) {
            Log.i(TAG, "finger ignored as palm: size " + e.getTouchMajor(index) + ", pen near " + penNear(e.getEventTime()));
            taps.spoil("palm");
            return;
        }
        if (e.getPointerCount() > 1) {
            // A second finger ends a move where it got to; the two may now size the thing.
            if (grabbed) {
                dropLasso();
                grabbed = false;
            }
            if (!scrolling) scrollId = -1;
            atEnd = false;
            pulledPast = 0;
            pageReady = false;
            return;
        }
        // A fingertip may scroll the moment the pen lifts; the size above and a longer start guard the page.
        wary = penNear(e.getEventTime());
        stopFling();
        if (velocity == null) velocity = VelocityTracker.obtain();
        velocity.clear();
        velocity.addMovement(e);
        scrollId = e.getPointerId(index);
        scrollStartX = e.getX(index);
        scrollStartY = e.getY(index);
        scrollFromX = scrollX;
        scrollFrom = scrollY;
        // A drag that only stopped a moving page does not count.
        atEnd = !flung && !wary && scrollY >= maxScroll() - 2;
        pulledPast = 0;
        pageReady = false;
        fingerX = scrollStartX;
        fingerY = scrollStartY;
        // A touch that stops a moving page and rests there is not reaching for anything.
        if (!flung && !wary) postDelayed(holdGrab, HOLD_MS);
    }

    /** The finger has rested: what is under it can now be moved. */
    private void takeHold() {
        if (scrollId == -1 || scrolling || crowd || grabbed || fingerPulls || penId != -1 || penHovering
                || pinchA != -1) return;
        if (!grab(pageX(fingerX), pageY(fingerY))) return;
        grabbed = true;
        taps.spoil("held");
        performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS);
        invalidate();
    }

    /** One finger moving: it moves what it is holding, and otherwise scrolls. */
    private void drag(float x, float y) {
        float across = scrollStartX - x, along = scrollStartY - y;
        fingerX = x;
        fingerY = y;
        if (fingerPulls) {
            pull(pageX(x), pageY(y));
            return;
        }
        if (grabbed) {
            dragLasso(pageX(x), pageY(y));
            return;
        }
        if (!scrolling) {
            if (Math.hypot(across, along) < (wary ? 2 * scrollSlop : scrollSlop)) return;
            removeCallbacks(holdGrab);
            if (!crowd && startPull(pageX(scrollStartX), pageY(scrollStartY), true)) {
                fingerPulls = true;
                taps.spoil("moved");
                pull(pageX(x), pageY(y));
                return;
            }
            // Inside a dotted frame a drag acts at once; anything not yet chosen takes a hold first.
            if (!crowd && selection != null && (cornerAt(pageX(scrollStartX), pageY(scrollStartY)) >= 0
                    || selection.contains(pageX(scrollStartX), pageY(scrollStartY)))
                    && grab(pageX(scrollStartX), pageY(scrollStartY))) {
                grabbed = true;
                taps.spoil("moved");
                dragLasso(pageX(x), pageY(y));
                return;
            }
            scrolling = true;
            uprightOnly = Math.abs(along) > 1.7f * Math.abs(across);
        }
        taps.spoil("scroll");
        wandered = true;
        if (atEnd && uprightOnly && along > 0) {
            pullOn(along);
            return;
        }
        pulledPast = 0;
        pageReady = false;
        float toX = uprightOnly ? scrollX : clampX(scrollFromX + across / scale);
        float toY = clampY(scrollFrom + along / scale);
        if (toX != scrollX || toY != scrollY) {
            scrollX = toX;
            scrollY = toY;
            if (selection != null) reportSelection();
            invalidate();
        }
    }

    /**
     * Test hook (debug builds): adb can put only one finger down, so this makes the touches of
     * several. Each finger is a path {x0, y0, x1, y1, …} in pixels of this view.
     */
    void testFingers(float[][] paths, int millis) {
        final long start = SystemClock.uptimeMillis();
        int most = 0;
        for (float[] path : paths) most = Math.max(most, path.length);
        // A straight swipe or tap is quick; a longer path needs the points to keep its corners.
        final int n = paths.length, steps = most > 4 ? 60 : 8;
        for (int i = 0; i < n; i++) {
            send(start, start + i, i == 0 ? MotionEvent.ACTION_DOWN
                    : MotionEvent.ACTION_POINTER_DOWN | i << MotionEvent.ACTION_POINTER_INDEX_SHIFT, paths, i + 1, 0);
        }
        Runnable lift = () -> {
            for (int i = n - 1; i >= 0; i--) {
                send(start, start + millis + n - i, i == 0 ? MotionEvent.ACTION_UP
                        : MotionEvent.ACTION_POINTER_UP | i << MotionEvent.ACTION_POINTER_INDEX_SHIFT, paths, i + 1, 1);
            }
            Log.i(TAG, "test fingers: zoom " + Math.round(zoom * 100) + "%, strokes " + history.strokes.size()
                    + ", at " + (int) scrollX + "," + (int) scrollY);
        };
        // A long path that ends on the same point twice is held there before lifting.
        float[] first = paths[0];
        int end = first.length;
        final boolean restsLast = end > 4 && first[end - 1] == first[end - 3] && first[end - 2] == first[end - 4];
        Runnable move = () -> {
            for (int k = 1; k <= steps; k++) {
                send(start, start + millis * k / steps, MotionEvent.ACTION_MOVE, paths, n, k / (float) steps);
            }
            if (restsLast) postDelayed(lift, 900);
            else lift.run();
        };
        // One that begins on the same point twice rests there first, long enough to take hold.
        if (end > 4 && first[0] == first[2] && first[1] == first[3]) postDelayed(move, 600);
        else move.run();
    }

    private void send(long start, long time, int action, float[][] paths, int down, float t) {
        MotionEvent.PointerProperties[] who = new MotionEvent.PointerProperties[down];
        MotionEvent.PointerCoords[] where = new MotionEvent.PointerCoords[down];
        for (int i = 0; i < down; i++) {
            who[i] = new MotionEvent.PointerProperties();
            who[i].id = i;
            who[i].toolType = MotionEvent.TOOL_TYPE_FINGER;
            where[i] = new MotionEvent.PointerCoords();
            int legs = paths[i].length / 2 - 1, leg = Math.min(legs - 1, (int) (t * legs));
            float along = t * legs - leg;
            where[i].x = paths[i][leg * 2] + (paths[i][leg * 2 + 2] - paths[i][leg * 2]) * along;
            where[i].y = paths[i][leg * 2 + 1] + (paths[i][leg * 2 + 3] - paths[i][leg * 2 + 1]) * along;
            where[i].touchMajor = 12;
        }
        MotionEvent e = MotionEvent.obtain(start, time, action, down, who, where, 0, 0, 1, 1, 0, 0,
                android.view.InputDevice.SOURCE_TOUCHSCREEN, 0);
        onTouchEvent(e);
        e.recycle();
    }

    // ---- Two fingers zoom ----

    private void watchPinch(MotionEvent e) {
        int fingers = e.getPointerCount();
        if (fingers > 2) {
            endPinch();
            pinchA = pinchB = -1;
            return;
        }
        if (fingers != 2 || penId != -1) return;
        float limit = fingerLimit(e.getEventTime());
        if (isPen(e, 0) || isPen(e, 1) || e.getTouchMajor(0) > limit || e.getTouchMajor(1) > limit) return;
        dropGrab();
        pinchA = e.getPointerId(0);
        pinchB = e.getPointerId(1);
        startSpan = Math.max(1, (float) Math.hypot(e.getX(0) - e.getX(1), e.getY(0) - e.getY(1)));
        startMidX = (e.getX(0) + e.getX(1)) / 2;
        startMidY = (e.getY(0) + e.getY(1)) / 2;
    }

    private void pinch(MotionEvent e) {
        if (pinchA == -1) return;
        int a = e.findPointerIndex(pinchA), b = e.findPointerIndex(pinchB);
        if (a < 0 || b < 0) return;
        float span = Math.max(1, (float) Math.hypot(e.getX(a) - e.getX(b), e.getY(a) - e.getY(b)));
        float midX = (e.getX(a) + e.getX(b)) / 2, midY = (e.getY(a) + e.getY(b)) / 2;
        if (!pinching) {
            // Until the fingers clearly move apart or along, this may still be an undo tap.
            if (Math.abs(span - startSpan) < scrollSlop * 2 && Math.hypot(midX - startMidX, midY - startMidY) < scrollSlop * 2.5f) {
                return;
            }
            pinching = true;
            taps.spoil("pinch");
            stopFling();
            scrollId = -1;
            scrolling = false;
            startSpan = span;
            startZoom = zoom;
            anchorX = pageX(midX);
            anchorY = pageY(midY);
            // Fingers on the chosen things size those; anywhere else they zoom the page.
            sizing = selection != null && selection.contains(pageX(startMidX), pageY(startMidY));
            if (sizing) {
                drag = 2;
                pinX = selection.centerX();
                pinY = selection.centerY();
                grow = 1;
                moveX = moveY = 0;
                lift();
            }
        }
        if (sizing) {
            grow = Math.max(0.15f, Math.min(8, span / startSpan));
            invalidate();
            return;
        }
        zoom = Math.max(SMALLEST_ZOOM, Math.min(LARGEST_ZOOM, startZoom * span / startSpan));
        scale = base * zoom;
        // The bit of page that was between the fingers stays between them.
        scrollX = clampX(anchorX - midX / scale);
        scrollY = clampY(anchorY - midY / scale);
        if (selection != null) reportSelection();
        invalidate();
    }

    private void endPinch() {
        pinchA = pinchB = -1;
        if (!pinching) return;
        pinching = false;
        if (sizing) {
            sizing = false;
            dropLasso();
            return;
        }
        // Close to fitting the screen means fitting the screen.
        if (zoom > 0.92f && zoom < 1.09f) {
            float midX = scrollX + getWidth() / scale / 2, midY = scrollY + getHeight() / scale / 2;
            zoom = 1;
            scale = base;
            scrollX = clampX(midX - getWidth() / scale / 2);
            scrollY = clampY(midY - getHeight() / scale / 2);
        }
        if (Math.abs(scrollX - naturalX(scrollX)) < getWidth() / scale * 0.035f) scrollX = naturalX(scrollX);
        Log.i(TAG, "zoom " + Math.round(zoom * 100) + "% at " + (int) scrollX + "," + (int) scrollY);
        if (selection != null) reportSelection();
        redraw();
    }

    // ---- Fingers on things ----

    /** The topmost sticker, picture or sticky note under a point. */
    private Stroke thingAt(float x, float y) {
        for (int i = history.strokes.size() - 1; i >= 0; i--) {
            Stroke s = history.strokes.get(i);
            if (!s.boxed()) continue;
            if (s.tool == Stroke.TEXT && TextBox.unpack(s.payload).back == 0) continue;
            float[] b = s.bounds();
            if (x >= b[0] && x <= b[2] && y >= b[1] && y <= b[3]) return s;
        }
        return null;
    }

    /**
     * Takes hold, for a finger drag, of the chosen things or of a sticker or picture under the finger.
     */
    private boolean grab(float x, float y) {
        if (previewing) keepTidy();
        if (selection != null) {
            int corner = cornerAt(x, y);
            if (corner >= 0 || selection.contains(x, y)) {
                hold(x, y, corner);
                return true;
            }
        }
        Stroke s = thingAt(x, y);
        if (s == null) return false;
        choose(s);
        hold(x, y, -1);
        return true;
    }

    private void choose(Stroke s) {
        selected.clear();
        selected.add(s);
        boundSelection();
    }

    private void dropGrab() {
        if (fingerPulls) {
            cancelPull();
            scrollId = -1;
        }
        if (!grabbed) return;
        grabbed = false;
        scrollId = -1;
        drag = 0;
        grow = 1;
        moveX = moveY = 0;
        held.clear();
        redraw();
        reportSelection();
    }

    /** A finger tap: peels tape, opens or places text, or chooses a sticker or picture. */
    private void fingerTap(float viewX, float viewY) {
        if (zbox == null || viewY < writeTop()) touchedAt(pageY(viewY));
        // With the writing box open, a tap on the page brings it there; the box itself ignores taps.
        if (zbox != null) {
            if (viewY < writeTop()) {
                removeCallbacks(moveOn);
                zbox.centre(pageX(viewX), pageY(viewY));
                showBox();
            }
            return;
        }
        float x = pageX(viewX), y = pageY(viewY);
        if (selection != null) {
            if (!selection.contains(x, y)) dropSelection();
            return;
        }
        if (previewing) keepTidy();
        if (picked != null && picked.handleAt(x, y, 36 / scale) >= 0) return;
        picked = null;
        for (int i = history.strokes.size() - 1; i >= 0; i--) {
            Stroke link = history.strokes.get(i);
            if (link.tool != Stroke.LINK) continue;
            float[] b = link.bounds();
            if (x < b[0] || x > b[2] || y < b[1] || y > b[3]) continue;
            if (listener != null) listener.onLink(link.payload);
            return;
        }
        if (peel(x, y)) return;
        if (touched != null) {
            for (int i = history.strokes.size() - 1; i >= 0; i--) {
                Stroke s = history.strokes.get(i);
                if (s.writing() && s.near(x, y, 24 / scale) && touched.test(s)) return;
            }
        }
        if (textMode) {
            if (onPage(x, y)) textAt(viewX, viewY);
            return;
        }
        Stroke s = thingAt(x, y);
        if (s != null) {
            choose(s);
            invalidate();
            return;
        }
        pickShape(x, y);
    }

    /**
     * The shape whose line is at a point, the topmost one: a stamp is chosen whole, to be resized as
     * one; anything else shows its dots. False when there is neither.
     */
    private boolean pickShape(float x, float y) {
        for (int i = history.strokes.size() - 1; i >= 0; i--) {
            Stroke s = history.strokes.get(i);
            if (s.tool != Stroke.SHAPE || !s.near(x, y, 14 + s.width(1) / 2)) continue;
            List<Stroke> stamp = ShapeEdit.group(history.strokes, s, PAGE_H);
            if (stamp.size() > 1) {
                picked = null;
                selected.clear();
                selected.addAll(stamp);
                boundSelection();
                invalidate();
                return true;
            }
            ShapeEdit edit = ShapeEdit.of(s);
            if (edit != null) {
                picked = edit;
                invalidate();
                return true;
            }
        }
        return false;
    }

    /** The dotted frame round a picked shape; a drag inside it moves the shape. */
    private static RectF frameOf(ShapeEdit shown) {
        float[] around = shown.stroke.bounds();
        RectF frame = new RectF(around[0], around[1], around[2], around[3]);
        if (shown.sizeDot()) {
            float[] dots = shown.handles();
            frame.right = dots[dots.length - 2];
            frame.bottom = dots[dots.length - 1];
        }
        // A level or upright line still needs something to take hold of.
        frame.inset(Math.min(0, (frame.width() - 40) / 2), Math.min(0, (frame.height() - 40) / 2));
        return frame;
    }

    /** Takes a dot of the picked shape or, where {@code whole} allows, the shape inside its frame. */
    private boolean startPull(float x, float y, boolean whole) {
        if (picked == null) return false;
        pulled = picked.handleAt(x, y, 36 / scale);
        if (pulled < 0) {
            if (!whole || !frameOf(picked).contains(x, y)) return false;
            pulled = WHOLE;
            moveFromX = x;
            moveFromY = y;
        }
        // Out of the cached page while it is being dragged.
        held.add(picked.stroke);
        repaint(patchOf(Collections.singletonList(picked.stroke)));
        pulledTo = null;
        wasSquare = false;
        return true;
    }

    private boolean wasSquare;
    private final Paint angleInk = new Paint(Paint.ANTI_ALIAS_FLAG);

    /** While a corner is pulled, the angle at every corner of the shape, and green where it is exactly square. */
    private void drawAngles(Canvas c, ShapeEdit shown) {
        float[] marks = shown.angleLabels(42 / scale);
        float k = getResources().getDisplayMetrics().density / scale;
        angleInk.setTextSize(14 * k);
        angleInk.setTextAlign(Paint.Align.CENTER);
        for (int i = 0; i < marks.length; i += 3) {
            boolean right = Math.abs(marks[i + 2] - 90) < 0.6f;
            String words = Math.round(marks[i + 2]) + "\u00b0";
            float w = angleInk.measureText(words), h = 14 * k;
            angleInk.setStyle(Paint.Style.FILL);
            angleInk.setColor(0xE6222326);
            c.drawRoundRect(marks[i] - w / 2 - 7 * k, marks[i + 1] - h * 1.1f, marks[i] + w / 2 + 7 * k,
                    marks[i + 1] + h * 0.5f, 9 * k, 9 * k, angleInk);
            angleInk.setColor(right ? 0xFF30D158 : 0xFFFFFFFF);
            c.drawText(words, marks[i], marks[i + 1], angleInk);
        }
    }

    private void pull(float x, float y) {
        if (picked == null || pulled < 0) return;
        float high = book.pages.size() * PAGE_H;
        float toX = Math.max(0, Math.min(PAGE_W, x)), toY = Math.max(0, Math.min(high, y));
        pulledTo = pulled == WHOLE ? picked.stroke.moved(1, 0, 0, toX - moveFromX, toY - moveFromY)
                : picked.pull(pulled, toX, toY);
        // A tick under the finger when a corner locks to a right angle.
        boolean locked = pulled != WHOLE && picked.snapped;
        if (locked && !wasSquare) performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK);
        wasSquare = locked;
        invalidate();
    }

    private void endPull() {
        if (pulled < 0) return;
        Stroke from = picked.stroke, to = pulledTo;
        pulled = -1;
        pulledTo = null;
        fingerPulls = false;
        held.clear();
        if (to != null) {
            history.commit(Collections.singletonList(from), Collections.singletonList(to));
            picked = ShapeEdit.of(to);
            redraw();
            save();
        } else {
            redraw();
        }
    }

    private void cancelPull() {
        if (pulled < 0) return;
        pulled = -1;
        pulledTo = null;
        fingerPulls = false;
        held.clear();
        redraw();
    }

    private void drawDots(Canvas c) {
        if (picked == null) return;
        // Undone, erased or otherwise gone: its dots go with it.
        if (!history.strokes.contains(picked.stroke)) {
            picked = null;
            return;
        }
        ShapeEdit shown = picked;
        if (pulledTo != null) {
            brush.stroke(c, pulledTo);
            shown = ShapeEdit.of(pulledTo);
            if (shown == null) return;
        } else if (pulled >= 0) {
            brush.stroke(c, picked.stroke);
        }
        float[] dots = shown.handles();
        box.setStyle(Paint.Style.STROKE);
        box.setStrokeWidth(3 / scale);
        box.setColor(0xFF317AF7);
        // A faint frame: what can be dragged whole, with the size dot on its corner.
        box.setPathEffect(new DashPathEffect(new float[]{9 / scale, 11 / scale}, 0));
        c.drawRect(frameOf(shown), box);
        box.setPathEffect(null);
        knob.setStyle(Paint.Style.FILL);
        for (int i = 0; i < dots.length; i += 2) {
            // The one that sizes the whole shape is filled, to tell it from the corners.
            boolean size = shown.sizeDot() && i == dots.length - 2;
            knob.setColor(size ? 0xFF317AF7 : Color.WHITE);
            c.drawCircle(dots[i], dots[i + 1], 14 / scale, knob);
            box.setColor(size ? Color.WHITE : 0xFF317AF7);
            c.drawCircle(dots[i], dots[i + 1], 14 / scale, box);
        }
        if (pulled >= 0 && pulled != WHOLE && pulledTo != null) drawAngles(c, shown);
    }

    private void startPen(MotionEvent e, int index) {
        stopFling();
        removeCallbacks(moveOn);
        penInBox = inBoxArea(e.getY(index));
        touchedAt(inkY(e.getY(index)));
        strokeBegan = SystemClock.uptimeMillis();
        // The box is for writing and rubbing out; the other tools work on the page.
        if (penInBox && (selecting || lasso || textMode)) return;
        if (previewing) keepTidy();
        if (selecting) {
            penId = e.getPointerId(index);
            erasing = false;
            live = null;
            loop = new Stroke();
            loop.add(pageX(e.getX(index)), pageY(e.getY(index)), 0);
            return;
        }
        // A dot of the shape picked out is dragged; anywhere else the pen lets go of the shape.
        if (picked != null && !lasso && !textMode && !eraser && e.getToolType(index) != MotionEvent.TOOL_TYPE_ERASER
                && startPull(pageX(e.getX(index)), pageY(e.getY(index)), tool == Stroke.SHAPE)) {
            penId = e.getPointerId(index);
            erasing = false;
            live = null;
            return;
        }
        picked = null;
        // With the shape tool the pen may also move a chosen stamp, or size it by the corners of its box.
        if (selection != null && !lasso && tool == Stroke.SHAPE && !textMode && !eraser
                && e.getToolType(index) != MotionEvent.TOOL_TYPE_ERASER) {
            float x = pageX(e.getX(index)), y = pageY(e.getY(index));
            int corner = cornerAt(x, y);
            if (corner >= 0 || selection.contains(x, y)) {
                penId = e.getPointerId(index);
                erasing = false;
                live = null;
                hold(x, y, corner);
                return;
            }
        }
        // Something a finger chose is let go when the pen starts doing anything else.
        if (!lasso) dropSelection();
        // Off the page there is nothing to write on.
        if (!lasso && !onPage(inkX(e.getX(index)), inkY(e.getY(index)))) return;
        penId = e.getPointerId(index);
        if (textMode && e.getToolType(index) != MotionEvent.TOOL_TYPE_ERASER) {
            erasing = false;
            live = null;
            tapping = true;
            downX = e.getX(index);
            downY = e.getY(index);
            return;
        }
        if (lasso && e.getToolType(index) != MotionEvent.TOOL_TYPE_ERASER) {
            startLasso(pageX(e.getX(index)), pageY(e.getY(index)));
            return;
        }
        erasing = e.getToolType(index) == MotionEvent.TOOL_TYPE_ERASER || eraser;
        erased.clear();
        pieces.clear();
        eraseStarted = false;
        live = erasing || laser ? null : newStroke();
        alongEdge = ruler == null || live == null || penInBox ? 0
                : ruler.edge(e.getX(index), e.getY(index), 22 * getResources().getDisplayMetrics().density);
        snapped = false;
        stillX = stillY = -999;
        pointing = laser && !erasing;
        newTrail = true;
        point(e.getX(index), e.getY(index), e.getPressure(index));
        flushErase();
    }

    private Stroke newStroke() {
        Stroke s = new Stroke();
        s.tool = tool;
        s.color = penColor;
        s.weight = penWeight;
        // In the writing box the hand moves at the box's magnification, not the page's.
        float seen = penInBox ? mag() / base : zoom;
        s.round = seen != 1 && (tool == Stroke.FOUNTAIN || tool == Stroke.BRUSH) ? -seen : roundness;
        return s;
    }

    /** Opens the text box under a tap, or asks for a new one there. */
    private void textAt(float viewX, float viewY) {
        float x = pageX(viewX), y = pageY(viewY);
        Stroke found = null;
        for (int i = history.strokes.size() - 1; i >= 0 && found == null; i--) {
            Stroke s = history.strokes.get(i);
            float[] b = s.bounds();
            if (s.tool == Stroke.TEXT && x >= b[0] && x <= b[2] && y >= b[1] && y <= b[3]) found = s;
        }
        if (listener != null) listener.onTextAt(x, y, found);
    }

    /** The top of the part of the page in view, for putting new things where they can be seen. */
    float viewTop() {
        return Math.max(0, scrollY);
    }

    /** The middle of the part of the page in view, across. */
    float viewMiddle() {
        return Math.max(0, Math.min(PAGE_W, scrollX + getWidth() / scale / 2));
    }

    float viewHeight() {
        return getHeight() / scale;
    }

    /** Swaps one thing for another, or adds, or removes: any argument may be null. */
    void change(Stroke from, Stroke to) {
        dropSelection();
        history.commit(from == null ? Collections.<Stroke>emptyList() : Collections.singletonList(from),
                to == null ? Collections.<Stroke>emptyList() : Collections.singletonList(to));
        redraw();
        save();
    }

    // ---- For the study tools and collecting ----

    /** The strips the tape quiz is asking about, outlined. */
    private List<Stroke> spotted;
    private boolean spotWhole;

    /** Peels or covers one strip without it counting as an edit (the quiz puts things back). */
    void peek(Stroke tape, boolean peeled) {
        recolor(tape, tape.color & 0xFFFFFF | (peeled ? 0x30000000 : 0xFF000000));
    }

    void recolor(Stroke s, int color) {
        if (s.color == color) return;
        s.color = color;
        repaint(patchOf(Collections.singletonList(s)));
        invalidate();
    }

    /** Outlines these strokes and brings the first into view; null takes the outlines away. */
    void spot(List<Stroke> strokes) {
        spotted = strokes;
        spotWhole = false;
        if (strokes != null) {
            float[] b = strokes.get(0).bounds();
            if (b[1] < scrollY + 40 || b[3] > scrollY + getHeight() / scale - 140) showPlace(b[1]);
        }
        invalidate();
    }

    /**
     * Shows the first place that says these words, typed or written, outlined for a few seconds.
     * {@code read} is what was read from the handwriting.
     */
    void find(String words, List<InkIndex.Entry> read) {
        // Only the page of the first match is sorted into lines again: a long notebook would take too long.
        InkIndex.Entry hit = null;
        for (InkIndex.Entry e : read) {
            if (InkIndex.says(e.text, words)) {
                hit = e;
                break;
            }
        }
        List<Stroke> first = null;
        if (hit != null) {
            List<Stroke> there = new ArrayList<>();
            // A line starting just above a page's edge belongs to the page after.
            for (Stroke s : history.strokes) {
                int page = Book.pageOf(s);
                if (page == hit.page || page == hit.page + 1) there.add(s);
            }
            for (List<Stroke> line : InkIndex.linesOf(there, Templates.spacing(book.template))) {
                if (InkIndex.key(line).equals(hit.key)) {
                    first = line;
                    break;
                }
            }
        }
        for (Stroke s : history.strokes) {
            if (s.tool != Stroke.TEXT || !InkIndex.says(TextBox.unpack(s.payload).text, words)) continue;
            if (first == null || s.bounds()[1] < InkIndex.top(first)) first = Collections.singletonList(s);
        }
        if (first == null) return;
        spot(first);
        // One frame round the words, not one round each pen stroke.
        spotWhole = true;
        final List<Stroke> outlined = first;
        // Unless something else has been outlined since.
        postDelayed(() -> {
            if (spotted == outlined) spot(null);
        }, 4000);
    }

    /** Scrolls so that this height of the notebook is a third of the way down. */
    void showPlace(float y) {
        stopFling();
        scrollY = Math.max(0, Math.min(maxScroll(), y - getHeight() / scale / 3));
        if (selection != null) reportSelection();
        invalidate();
    }

    /** Puts these strokes in as one edit that undo takes back. */
    void add(List<Stroke> strokes) {
        dropSelection();
        for (Stroke s : strokes) while (book.pages.size() <= Book.pageOf(s)) book.pages.add(new Book.Page());
        history.commit(Collections.<Stroke>emptyList(), strokes);
        writeBook();
        redraw();
        save();
    }

    /** Swaps one set of things for another, as one edit that undo takes back. */
    void replace(List<Stroke> old, List<Stroke> with) {
        dropSelection();
        history.commit(old, with);
        redraw();
        save();
    }

    /** The things chosen at the moment, copies. */
    List<Stroke> chosen() {
        return new ArrayList<>(selected);
    }

    private void drawSpot(Canvas c) {
        if (spotted == null) return;
        // The canvas is already in page units here.
        lassoPaint.setStrokeWidth(4);
        float left = Float.MAX_VALUE, top = Float.MAX_VALUE, right = 0, bottom = 0;
        for (Stroke s : spotted) {
            float[] b = s.bounds();
            float pad = s.width(1) / 2 + 5;
            if (spotWhole) {
                left = Math.min(left, b[0] - 6);
                top = Math.min(top, b[1] - pad);
                right = Math.max(right, b[2] + 6);
                bottom = Math.max(bottom, b[3] + pad);
            } else {
                c.drawRoundRect(b[0] - 6, b[1] - pad, b[2] + 6, b[3] + pad, 8, 8, lassoPaint);
            }
        }
        if (spotWhole) c.drawRoundRect(left, top, right, bottom, 8, 8, lassoPaint);
        lassoPaint.setStrokeWidth(3);
    }

    /** Peels every strip of tape, or sticks them all back, as one step that undo takes back. */
    void tapes(boolean peeled) {
        List<Stroke> from = new ArrayList<>(), to = new ArrayList<>();
        for (Stroke s : history.strokes) {
            if (s.tool != Stroke.TAPE || (s.color >>> 24 != 255) == peeled) continue;
            Stroke other = s.moved(1, 0, 0, 0, 0);
            other.color = s.color & 0xFFFFFF | (peeled ? 0x30000000 : 0xFF000000);
            from.add(s);
            to.add(other);
        }
        if (from.isEmpty()) return;
        dropSelection();
        history.commit(from, to);
        redraw();
        save();
    }

    /** Whether a tap at this spot peeled or stuck back a strip of tape. */
    private boolean peel(float x, float y) {
        for (int i = history.strokes.size() - 1; i >= 0; i--) {
            Stroke s = history.strokes.get(i);
            if (s.tool != Stroke.TAPE || !s.near(x, y, s.width(1) / 2)) continue;
            Stroke other = s.moved(1, 0, 0, 0, 0);
            other.color = s.color & 0xFFFFFF | (s.color >>> 24 == 255 ? 0x30000000 : 0xFF000000);
            change(s, other);
            return true;
        }
        return false;
    }

    private void movePen(MotionEvent e, int index) {
        if (tapping) {
            if (Math.hypot(e.getX(index) - downX, e.getY(index) - downY) > scrollSlop) tapping = false;
            return;
        }
        if (pulled >= 0) {
            pull(pageX(e.getX(index)), pageY(e.getY(index)));
            return;
        }
        if (textMode && live == null && drag == 0 && loop == null && !erasing) return;
        if (drag != 0) {
            dragLasso(pageX(e.getX(index)), pageY(e.getY(index)));
            return;
        }
        if (loop != null) {
            loop.add(pageX(e.getX(index)), pageY(e.getY(index)), 0);
            return;
        }
        for (int h = 0; h < e.getHistorySize(); h++) {
            point(e.getHistoricalX(index, h), e.getHistoricalY(index, h), e.getHistoricalPressure(index, h));
        }
        point(e.getX(index), e.getY(index), e.getPressure(index));
        flushErase();
    }

    // ---- The zoom writing box ----

    private ZoomBox zbox;
    /** Whether the stroke under the pen is being written in the box; a touch on the box's buttons. */
    private boolean penInBox, onButtons;
    private final Runnable moveOn = () -> {
        if (zbox == null) return;
        zbox.advance(Templates.spacing(book.template));
        showBox();
    };
    private final Paint boxPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private static final String[] BUTTONS = {"\u2039", "\u203a", "New line", "Close"};

    boolean zoomBoxShown() {
        return zbox != null;
    }

    void showZoomBox(boolean on) {
        removeCallbacks(moveOn);
        zbox = null;
        boxPicture = null;
        if (on) {
            zbox = new ZoomBox(PAGE_W / 3, scrollY + getHeight() / scale * 0.3f);
            showBox();
        }
        invalidate();
    }

    private float stripHeight() {
        return 48 * getResources().getDisplayMetrics().density;
    }

    private float writeTop() {
        return getHeight() - stripHeight() - getHeight() * 0.3f;
    }

    /** Screen pixels to a page unit inside the zbox. */
    private float mag() {
        return getWidth() / ZoomBox.WIDE;
    }

    private boolean inBoxArea(float viewY) {
        return zbox != null && viewY >= writeTop();
    }

    /** Sizes the window to the panel and scrolls the page so the window can be seen above it. */
    private void showBox() {
        boxStale = true;
        zbox.tall = getHeight() * 0.3f / mag();
        float seen = writeTop() / scale;
        if (zbox.y < scrollY || zbox.y + zbox.tall > scrollY + seen) {
            stopFling();
            scrollY = Math.max(0, Math.min(maxScroll() + getHeight() / scale - seen, zbox.y - seen * 0.55f));
        }
        invalidate();
    }

    private float inkX(float viewX) {
        return penInBox ? zbox.x + viewX / mag() : pageX(viewX);
    }

    private float inkY(float viewY) {
        return penInBox ? zbox.y + (viewY - writeTop()) / mag() : pageY(viewY);
    }

    /** A touch that begins on the box's buttons works them and does nothing else. */
    private boolean boxButtons(MotionEvent e) {
        int action = e.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            onButtons = zbox != null && e.getY() >= getHeight() - stripHeight();
            if (!onButtons) return false;
            float each = 96 * getResources().getDisplayMetrics().density;
            int which = BUTTONS.length - 1 - (int) ((getWidth() - e.getX()) / each);
            removeCallbacks(moveOn);
            if (which == 0) zbox.back();
            else if (which == 1) zbox.advance(Templates.spacing(book.template));
            else if (which == 2) zbox.newLine(Templates.spacing(book.template));
            if (which == 3) showZoomBox(false);
            else if (which >= 0) showBox();
            return true;
        }
        boolean mine = onButtons;
        if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) onButtons = false;
        return mine;
    }

    /** The window's frame on the page; drawn in page units. */
    private void drawBoxFrame(Canvas c) {
        if (zbox == null) return;
        boxPaint.setStyle(Paint.Style.STROKE);
        boxPaint.setStrokeWidth(3 / scale);
        boxPaint.setColor(0xFF2F6FDB);
        c.drawRect(zbox.x, zbox.y, zbox.x + ZoomBox.WIDE, zbox.y + zbox.tall, boxPaint);
    }

    private Bitmap boxPicture;
    private boolean boxStale = true;
    /** The window has moved since the kept picture was painted; where it was then, and when. */
    private boolean boxMoved;
    private float paintedX, paintedY;
    private long paintedAt;
    /** The finger dragging the window, where it began and last was, and whether it has gone far enough. */
    private int boxDragId = -1;
    private boolean boxDragging, boxWary;
    private float boxDownX, boxDownY, boxLastX, boxLastY;
    /** A drag begun on the page carries the frame itself, holding it where it was grabbed. */
    private boolean boxOnPage;
    private float grabX, grabY;

    /** A finger on the writing panel may drag the window about; a palm or a second finger may not. */
    private void startBoxDrag(MotionEvent e, int index) {
        boxDragId = -1;
        boxDragging = false;
        if (e.getActionMasked() != MotionEvent.ACTION_DOWN || e.getPointerCount() > 1 || penId != -1) return;
        if (e.getTouchMajor(index) > fingerLimit(e.getEventTime())) return;
        boxDragId = e.getPointerId(index);
        boxWary = penNear(e.getEventTime());
        boxDownX = boxLastX = e.getX(index);
        boxDownY = boxLastY = e.getY(index);
        boxOnPage = boxDownY < writeTop();
    }

    /** Whether a touch on the page is inside the writing box's frame, with a little to spare. */
    private boolean insideFrame(float viewX, float viewY) {
        if (zbox == null) return false;
        float slack = 12 * getResources().getDisplayMetrics().density / scale;
        float x = pageX(viewX), y = pageY(viewY);
        return x >= zbox.x - slack && x <= zbox.x + ZoomBox.WIDE + slack
                && y >= zbox.y - slack && y <= zbox.y + zbox.tall + slack;
    }

    /** Puts the frame where the finger holds it, and keeps the page turning while the finger is near an edge. */
    private void carryFrame() {
        zbox.x = Math.max(0, Math.min(PAGE_W - ZoomBox.WIDE, pageX(boxLastX) + grabX));
        zbox.y = Math.max(0, Math.min(book.pages.size() * PAGE_H - zbox.tall, pageY(boxLastY) + grabY));
        boxMoved = true;
        invalidate();
        postOnAnimation(edgeScroll);
    }

    /** Low on the page the page scrolls up, and high on it down, faster the nearer the edge. */
    private final Runnable edgeScroll = new Runnable() {
        @Override
        public void run() {
            if (!boxDragging || !boxOnPage || zbox == null) return;
            float seen = writeTop(), zone = seen * 0.2f, v = 0;
            if (boxLastY < zone) v = -(zone - boxLastY) / zone;
            else if (boxLastY > seen - zone) v = (boxLastY - (seen - zone)) / zone;
            if (v == 0) return;
            float limit = maxScroll() + getHeight() / scale - seen / scale;
            float to = Math.max(0, Math.min(limit, scrollY + v * 12 / scale));
            if (to == scrollY) return;
            stopFling();
            scrollY = to;
            carryFrame();
        }
    };

    private void boxFinger(MotionEvent e, int i) {
        float x = e.getX(i), y = e.getY(i);
        if (e.getTouchMajor(i) > (boxDragging ? PALM_SIZE : fingerLimit(e.getEventTime()))) {
            endBoxDrag();
            return;
        }
        if (!boxDragging) {
            if (Math.hypot(x - boxDownX, y - boxDownY) < (boxWary ? 2 * scrollSlop : scrollSlop)) return;
            boxDragging = true;
            removeCallbacks(moveOn);
            taps.spoil("box");
            boxLastX = x;
            boxLastY = y;
            if (boxOnPage) {
                grabX = zbox.x - pageX(x);
                grabY = zbox.y - pageY(y);
            }
            return;
        }
        if (boxOnPage) {
            boxLastX = x;
            boxLastY = y;
            carryFrame();
            return;
        }
        float mag = mag();
        zbox.x = Math.max(0, Math.min(PAGE_W - ZoomBox.WIDE, zbox.x - (x - boxLastX) / mag));
        zbox.y = Math.max(0, Math.min(book.pages.size() * PAGE_H - zbox.tall, zbox.y - (y - boxLastY) / mag));
        boxLastX = x;
        boxLastY = y;
        // The page follows, so that the window stays in sight above the panel.
        float seen = writeTop() / scale;
        if (zbox.y < scrollY || zbox.y + zbox.tall > scrollY + seen) {
            scrollY = Math.max(0, Math.min(maxScroll() + getHeight() / scale - seen, zbox.y - seen * 0.55f));
        }
        boxMoved = true;
        invalidate();
    }

    private void endBoxDrag() {
        removeCallbacks(edgeScroll);
        if (boxDragging) {
            boxStale = true;
            invalidate();
        }
        boxDragId = -1;
        boxDragging = false;
    }

    /** The box's window without the stroke still under the pen. */
    private void paintBox(Canvas c, float mag) {
        RectF window = new RectF(zbox.x, zbox.y, zbox.x + ZoomBox.WIDE, zbox.y + zbox.tall);
        c.drawColor(book.paper);
        c.scale(mag, mag);
        c.translate(-zbox.x, -zbox.y);
        for (int i = (int) (window.top / PAGE_H); i < book.pages.size() && i * PAGE_H < window.bottom; i++) {
            Book.Page page = book.pages.get(i);
            c.save();
            c.translate(0, i * PAGE_H);
            c.clipRect(0, 0, PAGE_W, PAGE_H);
            if (page.pdf.isEmpty()) {
                templates.draw(c, book.templateOf(i), book.paper, i * PAGE_H);
            } else {
                Bitmap picture = sheets.get(page.pdf, page.pdfPage);
                if (picture != null) c.drawBitmap(picture, null, sheetBox(picture), sheet);
            }
            c.restore();
        }
        for (Stroke s : history.strokes) {
            if (erased.contains(s) || held.contains(s) || !touches(s, window)) continue;
            Stroke as = shown(s);
            if (as != null) brush.stroke(c, as);
        }
        for (Stroke s : pieces) if (touches(s, window)) brush.stroke(c, s);
    }

    private void drawZoomBox(Canvas c) {
        if (zbox == null) return;
        float top = writeTop(), bottom = getHeight() - stripHeight(), mag = mag();
        float density = getResources().getDisplayMetrics().density;
        // What is already written is painted once and kept: painting it anew for every move of the pen lags.
        int tall = Math.max(1, Math.round(bottom - top));
        if (boxPicture == null || boxPicture.getWidth() != getWidth() || boxPicture.getHeight() != tall) {
            boxPicture = Bitmap.createBitmap(getWidth(), tall, Bitmap.Config.ARGB_8888);
            boxStale = true;
        }
        long now = SystemClock.uptimeMillis();
        if (boxStale || boxMoved && now - paintedAt > 70) {
            paintBox(new Canvas(boxPicture), mag);
            boxStale = false;
            boxMoved = false;
            paintedX = zbox.x;
            paintedY = zbox.y;
            paintedAt = now;
        }
        // While a finger drags the window the kept picture slides with it, and is painted anew now and then.
        c.save();
        c.clipRect(0, top, getWidth(), bottom);
        if (paintedX != zbox.x || paintedY != zbox.y) {
            boxPaint.setStyle(Paint.Style.FILL);
            boxPaint.setColor(book.paper);
            c.drawRect(0, top, getWidth(), bottom, boxPaint);
        }
        c.drawBitmap(boxPicture, (paintedX - zbox.x) * mag, top + (paintedY - zbox.y) * mag, null);
        c.restore();
        if (live != null) {
            c.save();
            c.clipRect(0, top, getWidth(), bottom);
            c.translate(0, top);
            c.scale(mag, mag);
            c.translate(-zbox.x, -zbox.y);
            brush.stroke(c, live);
            c.restore();
        }
        // The part that moves the window on once written in.
        boxPaint.setStyle(Paint.Style.FILL);
        boxPaint.setColor(0x142F6FDB);
        c.drawRect(getWidth() * 0.75f, top, getWidth(), bottom, boxPaint);
        boxPaint.setColor(0xFF2F6FDB);
        c.drawRect(0, top - 2 * density, getWidth(), top, boxPaint);
        boxPaint.setColor(0xF2222326);
        c.drawRect(0, bottom, getWidth(), getHeight(), boxPaint);
        boxPaint.setColor(0xFFE8EAF0);
        boxPaint.setTextSize(17 * density);
        boxPaint.setTextAlign(Paint.Align.CENTER);
        float each = 96 * density;
        for (int i = 0; i < BUTTONS.length; i++) {
            c.drawText(BUTTONS[i], getWidth() - each * (BUTTONS.length - i - 0.5f), bottom + 30 * density, boxPaint);
        }
    }

    // ---- The ruler ----

    private Ruler ruler;
    /** The fingers holding it, and where they and it were when the hold began or changed. */
    private int rulerA = -1, rulerB = -1;
    private float holdX, holdY, holdAngle, wasX, wasY, wasAngle;
    /** The edge the stroke being drawn runs along, or 0. */
    private int alongEdge;
    /** Whether the fingers on the ruler have travelled far enough to be moving it, not tapping. */
    private boolean rulerMoving;

    boolean rulerShown() {
        return ruler != null;
    }

    void showRuler(boolean on) {
        float density = getResources().getDisplayMetrics().density;
        ruler = on ? new Ruler(getWidth() / 2f, getHeight() / 2f, 38 * density) : null;
        rulerA = rulerB = -1;
        invalidate();
    }

    /** Fingers that start on the ruler move and turn it; true when the event was only theirs. */
    private boolean rulerTouch(MotionEvent e) {
        if (ruler == null) return false;
        int action = e.getActionMasked(), index = e.getActionIndex(), id = e.getPointerId(index);
        if ((action == MotionEvent.ACTION_DOWN || action == MotionEvent.ACTION_POINTER_DOWN)) {
            if (isPen(e, index) || penId != -1 && !penIsFinger || e.getTouchMajor(index) > fingerLimit(e.getEventTime())) {
                return false;
            }
            if (rulerA == -1 && action == MotionEvent.ACTION_DOWN && ruler.on(e.getX(index), e.getY(index))) {
                rulerA = id;
                rulerMoving = false;
                taps.reset();
                taps.down(id, e.getX(index), e.getY(index), e.getEventTime());
                scrollId = -1;
                holdRuler(e, -1);
                return true;
            }
            if (rulerA != -1) {
                taps.down(id, e.getX(index), e.getY(index), e.getEventTime());
                if (rulerB == -1) rulerB = id;
                holdRuler(e, -1);
                return true;
            }
            return false;
        }
        if (rulerA == -1) return false;
        if (action == MotionEvent.ACTION_MOVE) {
            int a = e.findPointerIndex(rulerA), b = e.findPointerIndex(rulerB);
            // A hand steadying it while the pen draws does not shift it.
            for (int i = 0; i < e.getPointerCount(); i++) {
                if (e.getPointerId(i) != penId) taps.move(e.getPointerId(i), e.getX(i), e.getY(i));
            }
            float slop = 12 * getResources().getDisplayMetrics().density;
            // Where the hold is now: the finger, or midway between the two.
            if (a >= 0 && !rulerMoving && Math.hypot((b >= 0 ? (e.getX(a) + e.getX(b)) / 2 : e.getX(a)) - holdX,
                    (b >= 0 ? (e.getY(a) + e.getY(b)) / 2 : e.getY(a)) - holdY) > slop) {
                rulerMoving = true;
                taps.spoil("moved");
                // From here, so it does not jump.
                holdRuler(e, -1);
            }
            if (a >= 0 && penId == -1 && rulerMoving) {
                float x = e.getX(a), y = e.getY(a);
                if (b >= 0) {
                    x = (x + e.getX(b)) / 2;
                    y = (y + e.getY(b)) / 2;
                    ruler.turn(wasAngle + (float) Math.atan2(e.getY(b) - e.getY(a), e.getX(b) - e.getX(a)) - holdAngle);
                }
                ruler.x = wasX + x - holdX;
                ruler.y = wasY + y - holdY;
                invalidate();
            }
            return penId == -1;
        }
        if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
            tapOnRuler(e, id, action == MotionEvent.ACTION_UP);
            rulerA = rulerB = -1;
            return penId == -1;
        }
        if (action == MotionEvent.ACTION_POINTER_UP && id != penId) tapOnRuler(e, id, false);
        if (action == MotionEvent.ACTION_POINTER_UP && (id == rulerA || id == rulerB)) {
            if (id == rulerA) rulerA = rulerB;
            rulerB = -1;
            if (rulerA != -1) holdRuler(e, index);
            return true;
        }
        return false;
    }

    /** Two and three finger taps undo and redo on the ruler as anywhere else. */
    private void tapOnRuler(MotionEvent e, int id, boolean lifted) {
        int tapped = taps.up(id, e.getEventTime(), lifted);
        if (tapped == 2) gesture("2 fingers: undo", undo());
        if (tapped == 3) gesture("3 fingers: redo", redo());
    }

    private void holdRuler(MotionEvent e, int leaving) {
        int a = e.findPointerIndex(rulerA), b = e.findPointerIndex(rulerB);
        if (a < 0 || a == leaving) return;
        holdX = e.getX(a);
        holdY = e.getY(a);
        if (b >= 0 && b != leaving) {
            holdAngle = (float) Math.atan2(e.getY(b) - holdY, e.getX(b) - holdX);
            holdX = (holdX + e.getX(b)) / 2;
            holdY = (holdY + e.getY(b)) / 2;
        }
        wasX = ruler.x;
        wasY = ruler.y;
        wasAngle = ruler.angle;
    }

    private final Paint rulerPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private void drawRuler(Canvas c) {
        if (ruler == null) return;
        float density = getResources().getDisplayMetrics().density;
        float far = (float) Math.hypot(getWidth(), getHeight()) * 1.5f, half = ruler.half;
        c.save();
        c.translate(ruler.x, ruler.y);
        c.rotate((float) Math.toDegrees(ruler.angle));
        rulerPaint.setStyle(Paint.Style.FILL);
        rulerPaint.setColor(0xB8DDE3EC);
        c.drawRect(-far, -half, far, half, rulerPaint);
        rulerPaint.setColor(0xFF3A404C);
        rulerPaint.setStrokeWidth(density);
        c.drawLine(-far, -half, far, -half, rulerPaint);
        c.drawLine(-far, half, far, half, rulerPaint);
        // Millimetres of the paper: its 210 mm are the page's 1200 units.
        float mm = PAGE_W / 210f * scale;
        rulerPaint.setTextSize(11 * density);
        rulerPaint.setTextAlign(Paint.Align.CENTER);
        int ticks = (int) (far / mm);
        for (int i = -ticks; i <= ticks; i++) {
            float x = i * mm, len = (i % 10 == 0 ? 11 : i % 5 == 0 ? 8 : 4) * density;
            if (i % 10 != 0 && mm < 3 * density) continue;
            c.drawLine(x, -half, x, -half + len, rulerPaint);
            c.drawLine(x, half, x, half - len, rulerPaint);
            if (i % 10 == 0 && Math.abs(x) > 32 * density) c.drawText(String.valueOf(Math.abs(i / 10)), x, -half + 23 * density, rulerPaint);
        }
        rulerPaint.setTextSize(17 * density);
        c.drawText(ruler.degrees() + "\u00b0", 0, 7 * density, rulerPaint);
        c.restore();
    }

    private void flushErase() {
        if (dirty != null) repaint(dirty);
        dirty = null;
    }

    private void point(float viewX, float viewY, float p) {
        if (alongEdge != 0 && ruler != null && live != null) {
            float[] on = ruler.along(viewX, viewY, alongEdge);
            viewX = on[0];
            viewY = on[1];
        }
        float x = inkX(viewX), y = inkY(viewY);
        // Ink stops at the paper's edge.
        if (!erasing && !pointing) {
            x = Math.max(0, Math.min(PAGE_W, x));
            y = Math.max(0, Math.min(book.pages.size() * PAGE_H, y));
        }
        if (erasing) {
            erase(x, y);
        } else if (pointing) {
            trail.add(new float[]{x, y, 0, newTrail ? 1 : 0});
            trail.get(trail.size() - 1)[2] = SystemClock.uptimeMillis() - since;
            newTrail = false;
        } else if (live != null && (straight && live.tool == Stroke.HIGHLIGHTER || live.tool == Stroke.TAPE)
                && live.size() > 0) {
            Stroke to = newStroke();
            to.add(live.x(0), live.y(0), live.p(0));
            to.add(x, y, p);
            live = to;
        } else if (live != null && !snapped) {
            live.add(x, y, p);
            if (!live.overlay()) drawLive(live.size() - 1);
            if (live.tool == Stroke.SHAPE ? pauseShape : holdToShape && live.writing()) {
                if (Math.hypot(x - stillX, y - stillY) > 7 / zoom) {
                    stillX = x;
                    stillY = y;
                    removeCallbacks(settleShape);
                    postDelayed(settleShape, 550);
                }
            }
        }
    }

    /** Rubs out along the path from the last eraser position to this one. */
    private void erase(float x, float y) {
        float fromX = eraseStarted ? eraseX : x, fromY = eraseStarted ? eraseY : y, r = eraserRadius;
        eraseX = x;
        eraseY = y;
        eraseStarted = true;
        RectF patch = null;
        float widest = 14;
        for (int i = 0; i < pieces.size(); i++) {
            List<Stroke> left = pieces.get(i).erase(fromX, fromY, x, y, r);
            if (left == null) continue;
            widest = Math.max(widest, pieces.get(i).reach());
            patch = grow(patch, pieces.remove(i));
            pieces.addAll(i, left);
            i += left.size() - 1;
        }
        for (Stroke s : history.strokes) {
            if (erased.contains(s) || onlyHighlighter && !s.wash()) continue;
            List<Stroke> left = s.erase(fromX, fromY, x, y, r);
            if (left == null) continue;
            erased.add(s);
            if (eraseArea) pieces.addAll(left);
            widest = Math.max(widest, s.reach());
            patch = grow(patch, s);
        }
        if (patch == null) return;
        // In area mode only the neighbourhood of the eraser can have changed.
        if (eraseArea) {
            float pad = r + widest + 4;
            patch.set(Math.min(fromX, x) - pad, Math.min(fromY, y) - pad,
                    Math.max(fromX, x) + pad, Math.max(fromY, y) + pad);
        }
        if (dirty == null) dirty = patch;
        else dirty.union(patch);
    }

    private static RectF grow(RectF patch, Stroke s) {
        float[] b = s.bounds();
        float r = Math.max(14, s.reach());
        RectF box = new RectF(b[0] - r, b[1] - r, b[2] + r, b[3] + r);
        if (patch != null) box.union(patch);
        return box;
    }

    private void endPen() {
        boxStale = true;
        if (penId == -1) return;
        penUpTime = SystemClock.uptimeMillis();
        removeCallbacks(settleShape);
        if (pulled >= 0) {
            penId = -1;
            endPull();
            return;
        }
        // A tap of the shape tool on a shape picks it out.
        if (live != null && live.tool == Stroke.SHAPE && !snapped && live.size() > 0) {
            float[] b = live.bounds();
            if (b[2] - b[0] < 14 && b[3] - b[1] < 14 && pickShape(live.x(0), live.y(0))) {
                penId = -1;
                live = null;
                return;
            }
        }
        if (tapping) {
            tapping = false;
            penId = -1;
            textAt(downX, downY);
            return;
        }
        if (tapeMode && live != null && live.size() > 0) {
            float[] b = live.bounds();
            if (b[2] - b[0] < 14 && b[3] - b[1] < 14) {
                float x = live.x(0), y = live.y(0);
                penId = -1;
                live = null;
                if (!peel(x, y)) redraw();
                return;
            }
        }
        if (drag != 0) {
            penId = -1;
            dropLasso();
            return;
        }
        if (loop != null) {
            penId = -1;
            if (selecting) finishLoop();
            else pickUp();
            return;
        }
        if (live != null && live.tool == Stroke.SHAPE && !snapped) snapShape();
        if (live != null && scribbleErase && live.writing() && scribbledOut()) {
            penId = -1;
            live = null;
            redraw();
            save();
            return;
        }
        if (erasing) history.commit(new ArrayList<>(erased), pieces);
        else if (live != null) history.commit(Collections.<Stroke>emptyList(), Collections.singletonList(live));
        if (written != null && !erasing && live != null && !pointing) written.accept(live);
        boolean wasErasing = erasing, wasPointing = pointing;
        // A highlight only now goes into the cached page, and a brush stroke only now gets its tail.
        RectF settle = live != null && (live.overlay() || live.tool == Stroke.BRUSH || live.tool == Stroke.FOUNTAIN
                || live.tool == Stroke.FELT) ? grow(null, live) : null;
        penId = -1;
        live = null;
        pointing = false;
        erased.clear();
        pieces.clear();
        if (wasErasing) redraw();
        else if (settle != null) repaint(settle);
        if (!wasPointing) save();
        if (penInBox && zbox != null && !wasErasing && !history.strokes.isEmpty()
                && zbox.nearEnd(history.strokes.get(history.strokes.size() - 1).bounds()[2])) postDelayed(moveOn, 800);
        penInBox = false;
    }

    private void cancelPen() {
        boxStale = true;
        if (penId == -1) return;
        penId = -1;
        removeCallbacks(settleShape);
        tapping = false;
        cancelPull();
        if (drag != 0) {
            drag = 0;
            grow = 1;
            moveX = moveY = 0;
            held.clear();
            reportSelection();
        }
        live = null;
        pointing = false;
        loop = null;
        erased.clear();
        pieces.clear();
        redraw();
    }

    /** Turns the stroke under the pen into the shape it looks like, if it looks like one. */
    private void snapShape() {
        if (live == null || snapped) return;
        Shapes.Fit fit = Shapes.fit(live);
        if (fit == null) return;
        Stroke s = newStroke();
        if (live.tool != Stroke.SHAPE) {
            // A pen held still: keep its ink and roughly its thickness.
            s.weight = live.width(live.press(live.size() / 2)) / 4.2f;
        }
        s.tool = Stroke.SHAPE;
        for (int i = 0; i < fit.points.length; i += 2) s.add(fit.points[i], fit.points[i + 1], 0.15f);
        boolean wasDrawn = !live.overlay();
        live = s;
        snapped = true;
        if (wasDrawn) redraw(); // The rough ink is already in the tiles.
        invalidate();
    }

    /**
     * Whether the finished stroke was a scribble over other things; if so, they are removed. It must
     * turn back on itself many times in a small space, which handwriting rarely does.
     */
    private boolean scribbledOut() {
        float[] b = live.bounds();
        float wide = b[2] - b[0], high = b[3] - b[1];
        if (wide < 40 && high < 40) return false;
        boolean across = wide >= high;
        int turns = 0, way = 0;
        float last = across ? live.x(0) : live.y(0), length = 0;
        for (int i = 1; i < live.size(); i++) {
            length += (float) Math.hypot(live.x(i) - live.x(i - 1), live.y(i) - live.y(i - 1));
            float v = across ? live.x(i) : live.y(i);
            if (Math.abs(v - last) < 6) continue;
            int now = v > last ? 1 : -1;
            if (way != 0 && now != way) turns++;
            way = now;
            last = v;
        }
        if (turns < 6 || length < 3.2f * Math.hypot(wide, high)) return false;
        List<Stroke> gone = new ArrayList<>();
        for (Stroke s : history.strokes) {
            if (s.boxed()) continue;
            int inside = 0;
            for (int i = 0; i < s.size(); i++) {
                if (s.x(i) >= b[0] - 4 && s.x(i) <= b[2] + 4 && s.y(i) >= b[1] - 4 && s.y(i) <= b[3] + 4) inside++;
            }
            if (inside * 2 > s.size()) gone.add(s);
        }
        if (gone.isEmpty()) return false;
        history.commit(gone, Collections.<Stroke>emptyList());
        return true;
    }

    // ---- Lasso ----

    private void startLasso(float x, float y) {
        erasing = false;
        live = null;
        if (selection != null) {
            int corner = cornerAt(x, y);
            if (corner >= 0 || selection.contains(x, y)) {
                hold(x, y, corner);
                return;
            }
            dropSelection();
        }
        loop = new Stroke();
        loop.add(x, y, 0);
    }

    /** Which corner handle of the choice is at a point, or -1. */
    private int cornerAt(float x, float y) {
        for (int i = 0; i < 4; i++) {
            float cx = (i & 1) == 0 ? selection.left : selection.right, cy = i < 2 ? selection.top : selection.bottom;
            if (Math.hypot(x - cx, y - cy) <= 36 / scale) return i;
        }
        return -1;
    }

    /** Starts dragging the choice: by a corner to resize it, anywhere else (-1) to move it. */
    private void hold(float x, float y, int corner) {
        if (corner >= 0) {
            // The opposite corner stays where it is while this one is dragged.
            pinX = (corner & 1) == 0 ? selection.right : selection.left;
            pinY = corner < 2 ? selection.bottom : selection.top;
        }
        drag = corner >= 0 ? 2 : 1;
        dragX = x;
        dragY = y;
        lift();
    }

    /** Takes the chosen things out of the cached page, to be drawn loose while they are dragged. */
    private void lift() {
        held.addAll(selected);
        repaint(patchOf(selected));
        if (listener != null) listener.onSelection(null);
    }

    private void dragLasso(float x, float y) {
        if (drag == 1) {
            moveX = x - dragX;
            moveY = y - dragY;
        } else {
            double before = Math.hypot(dragX - pinX, dragY - pinY);
            grow = (float) Math.max(0.15, Math.min(8, Math.hypot(x - pinX, y - pinY) / Math.max(1, before)));
        }
    }

    private void dropLasso() {
        boolean changed = drag == 1 ? Math.hypot(moveX, moveY) > 2 : Math.abs(grow - 1) > 0.01f;
        List<Stroke> fresh = new ArrayList<>();
        if (changed) {
            for (Stroke s : selected) fresh.add(s.moved(grow, pinX, pinY, moveX, moveY));
            history.commit(selected, fresh);
            selected.clear();
            selected.addAll(fresh);
        }
        drag = 0;
        grow = 1;
        moveX = moveY = pinX = pinY = 0;
        held.clear();
        boundSelection();
        repaint(patchOf(selected));
        if (changed) {
            redraw();
            save();
        }
    }

    private void pickUp() {
        selected.clear();
        if (loop.size() < 6 || tiny(loop)) {
            // A tap picks the single thing under the pen.
            float x = loop.x(0), y = loop.y(0);
            for (int i = history.strokes.size() - 1; i >= 0 && selected.isEmpty(); i--) {
                Stroke s = history.strokes.get(i);
                float[] b = s.bounds();
                if (pickable[s.kind()] && (s.boxed() ? x >= b[0] && x <= b[2] && y >= b[1] && y <= b[3]
                        : s.near(x, y, 14 + s.width(1) / 2))) selected.add(s);
            }
        } else {
            for (Stroke s : history.strokes) {
                if (!pickable[s.kind()]) continue;
                if (s.boxed()) {
                    float[] b = s.bounds();
                    if (Lasso.contains(loop, (b[0] + b[2]) / 2, (b[1] + b[3]) / 2)) selected.add(s);
                } else {
                    int inside = 0;
                    for (int i = 0; i < s.size(); i++) if (Lasso.contains(loop, s.x(i), s.y(i))) inside++;
                    if (inside * 2 >= s.size()) selected.add(s);
                }
            }
        }
        loop = null;
        boundSelection();
        invalidate();
    }

    private static boolean tiny(Stroke s) {
        float[] b = s.bounds();
        return b[2] - b[0] < 12 && b[3] - b[1] < 12;
    }

    private void boundSelection() {
        selection = null;
        for (Stroke s : selected) {
            float[] b = s.bounds();
            float r = s.boxed() ? 0 : s.width(1) / 2;
            RectF one = new RectF(b[0] - r, b[1] - r, b[2] + r, b[3] + r);
            if (selection == null) selection = one;
            else selection.union(one);
        }
        if (selection != null) selection.inset(-10, -10);
        reportSelection();
    }

    private void reportSelection() {
        if (listener == null) return;
        listener.onSelection(selection == null ? null : new RectF((selection.left - scrollX) * scale,
                (selection.top - scrollY) * scale, (selection.right - scrollX) * scale,
                (selection.bottom - scrollY) * scale));
    }

    private RectF patchOf(List<Stroke> strokes) {
        RectF patch = null;
        for (Stroke s : strokes) patch = grow(patch, s);
        return patch == null ? new RectF() : patch;
    }

    void dropSelection() {
        if (selection == null && selected.isEmpty()) return;
        selected.clear();
        selection = null;
        held.clear();
        reportSelection();
        redraw();
    }

    boolean hasSelection() { return selection != null; }

    static boolean canPaste() { return !clipboard.isEmpty(); }

    void copySelection() {
        clipboard.clear();
        clipboard.addAll(selected);
        // Pictures are set aside too, so they can be pasted into another notebook.
        File shelf = new File(getContext().getFilesDir(), "clipboard");
        File[] old = shelf.listFiles();
        if (old != null) for (File f : old) f.delete();
        for (Stroke s : selected) carry(s, brush.folder, shelf);
    }

    /** Copies the file behind a picture from one folder to another, if it is not there yet. */
    private static void carry(Stroke s, File from, File to) {
        if (s.tool != Stroke.IMAGE || s.payload.startsWith(Stickers.PREFIX) || from == null || to == null) return;
        File source = new File(from, s.payload), copy = new File(to, s.payload);
        if (copy.exists() || !source.exists()) return;
        to.mkdirs();
        try (java.io.InputStream in = new java.io.FileInputStream(source);
             java.io.OutputStream out = new java.io.FileOutputStream(copy)) {
            Imports.copy(in, out);
        } catch (java.io.IOException ex) {
            android.util.Log.e("Inkleaf", "could not carry a picture", ex);
            copy.delete();
        }
    }

    void deleteSelection() {
        history.commit(selected, Collections.<Stroke>emptyList());
        dropSelection();
        save();
    }

    /** Puts a copy just beside the original, chosen and ready to drag. */
    void duplicateSelection() {
        List<Stroke> copies = new ArrayList<>();
        for (Stroke s : selected) copies.add(s.moved(1, 0, 0, 30, 30));
        place(copies);
    }

    /** Puts what was copied in the middle of the screen. */
    void paste() {
        if (clipboard.isEmpty()) return;
        RectF from = null;
        for (Stroke s : clipboard) {
            float[] b = s.bounds();
            if (from == null) from = new RectF(b[0], b[1], b[2], b[3]);
            else from.union(b[0], b[1], b[2], b[3]);
        }
        float dx = viewMiddle() - from.centerX(), dy = scrollY + getHeight() / scale / 2 - from.centerY();
        List<Stroke> copies = new ArrayList<>();
        for (Stroke s : clipboard) {
            carry(s, new File(getContext().getFilesDir(), "clipboard"), brush.folder);
            copies.add(s.moved(1, 0, 0, dx, dy));
        }
        place(copies);
    }

    /** Adds things to the page and leaves them chosen. */
    void place(List<Stroke> things) {
        ShapeEdit.regroup(things);
        history.commit(Collections.<Stroke>emptyList(), things);
        selected.clear();
        selected.addAll(things);
        boundSelection();
        redraw();
        save();
    }

    /** Turns the chosen lines a twelfth of the way round, about their middle. */
    void turnSelection() {
        if (selection == null) return;
        for (Stroke s : selected) {
            if (!s.boxed()) continue;
            Toast.makeText(getContext(), "Pictures and text boxes cannot be turned", Toast.LENGTH_SHORT).show();
            return;
        }
        List<Stroke> fresh = new ArrayList<>();
        float cx = selection.centerX(), cy = selection.centerY();
        for (Stroke s : selected) fresh.add(s.turned(Math.PI / 6, cx, cy));
        history.commit(selected, fresh);
        selected.clear();
        selected.addAll(fresh);
        boundSelection();
        redraw();
        save();
    }

    /** Places ready-drawn lines in the middle of the view, chosen so they can be moved and resized. */
    void stamp(List<float[]> lines, float unit, int color, float weight) {
        float cx = viewMiddle(), cy = viewTop() + Math.min(viewHeight(), PAGE_H) / 2;
        List<Stroke> things = new ArrayList<>();
        for (float[] line : lines) {
            Stroke s = new Stroke();
            s.tool = Stroke.SHAPE;
            s.color = color;
            s.weight = weight;
            s.round = 1; // One stamp; place() gives it its own number.
            for (int i = 0; i < line.length; i += 2) s.add(cx + line[i] * unit, cy + line[i + 1] * unit, 0.15f);
            things.add(s);
        }
        place(things);
    }

    void recolorSelection(int color) {
        List<Stroke> fresh = new ArrayList<>();
        for (Stroke s : selected) {
            Stroke t = s.moved(1, 0, 0, 0, 0);
            if (t.tool != Stroke.IMAGE) t.color = s.color & 0xFF000000 | color & 0xFFFFFF;
            fresh.add(t);
        }
        history.commit(selected, fresh);
        selected.clear();
        selected.addAll(fresh);
        boundSelection();
        redraw();
        save();
    }

    private void drawSelection(Canvas c) {
        if (selection == null) return;
        c.save();
        if (drag == 1) c.translate(moveX, moveY);
        if (drag == 2) c.scale(grow, grow, pinX, pinY);
        if (drag != 0) for (Stroke s : selected) brush.stroke(c, s);
        box.setStyle(Paint.Style.STROKE);
        box.setStrokeWidth(3 / scale);
        box.setColor(0xFF317AF7);
        box.setPathEffect(new DashPathEffect(new float[]{19 / scale, 13 / scale}, 0));
        c.drawRect(selection, box);
        knob.setColor(Color.WHITE);
        knob.setStyle(Paint.Style.FILL);
        for (int i = 0; i < 4; i++) {
            float x = (i & 1) == 0 ? selection.left : selection.right, y = i < 2 ? selection.top : selection.bottom;
            c.drawCircle(x, y, 17 / scale, knob);
            box.setPathEffect(null);
            c.drawCircle(x, y, 17 / scale, box);
        }
        c.restore();
    }

    /** Tidy button: the next pen loop picks what to tidy. Pressing again backs out. */
    void startTidy() {
        dropSelection();
        if (previewing) keepTidy();
        selecting = !selecting;
        loop = null;
        report();
        invalidate();
    }

    /** Test hook (debug builds, driven from adb): tidy everything on the page. */
    void tidyAll() {
        selecting = true;
        loop = new Stroke();
        float right = PAGE_W + 10, bottom = book.pages.size() * PAGE_H;
        loop.add(-10, -10, 0);
        loop.add(right, -10, 0);
        loop.add(right, bottom, 0);
        loop.add(-10, bottom, 0);
        finishLoop();
    }

    private void finishLoop() {
        List<Stroke> picked = Lasso.select(loop, history.strokes), fresh = new ArrayList<>();
        for (Stroke s : picked) if (!s.tidied && s.writing()) fresh.add(s);
        loop = null;
        Log.i(TAG, "tidy selection: picked=" + picked.size() + " fresh=" + fresh.size());
        if (fresh.isEmpty()) {
            Toast.makeText(getContext(), picked.isEmpty() ? "Draw a loop around some writing" : "Already tidied",
                    Toast.LENGTH_SHORT).show();
        } else {
            dump(fresh);
            List<Stroke> others = new ArrayList<>(history.strokes);
            others.removeAll(fresh);
            for (Iterator<Stroke> it = others.iterator(); it.hasNext(); ) if (!it.next().writing()) it.remove();
            List<Stroke> neat;
            try {
                int page = Math.min(book.pages.size() - 1, Book.pageOf(fresh.get(0)));
                String template = book.templateOf(page);
                // Tidy puts lines on multiples of the spacing; the printed lines start somewhere else.
                float shift = template.equals("ruled") ? 0 : page * PAGE_H + Templates.firstLine(template);
                neat = new ArrayList<>();
                for (Stroke s : Tidy.tidy(shifted(fresh, -shift), Templates.spacing(template), shifted(others, -shift))) {
                    neat.add(s.moved(1, 0, 0, 0, shift));
                }
            } catch (RuntimeException ex) {
                // A bug in Tidy must never close the app. The writing is left as it was.
                Log.e(TAG, "tidy failed", ex);
                Toast.makeText(getContext(), "Tidy could not handle that selection", Toast.LENGTH_SHORT).show();
                invalidate();
                return;
            }
            history.commit(fresh, neat);
            selecting = false;
            previewing = true;
            report();
        }
        redraw();
    }

    private static List<Stroke> shifted(List<Stroke> strokes, float dy) {
        List<Stroke> out = new ArrayList<>();
        for (Stroke s : strokes) out.add(s.moved(1, 0, 0, 0, dy));
        return out;
    }

    void keepTidy() {
        previewing = false;
        report();
        save();
    }

    void cancelTidy() {
        if (previewing) history.cancelLast();
        previewing = false;
        report();
        redraw();
        save();
    }

    private void report() {
        if (listener != null) listener.onTidyState(selecting, previewing);
    }

    /** While a tidy preview is showing, undo cancels it. */
    boolean undo() {
        dropSelection();
        if (previewing) {
            cancelTidy();
            return true;
        }
        boolean changed = history.undo();
        redraw();
        save();
        return changed;
    }

    boolean redo() {
        dropSelection();
        if (previewing) keepTidy();
        boolean changed = history.redo();
        redraw();
        save();
        return changed;
    }

    void save() {
        boxStale = true;
        growIfWrittenToTheEnd();
        write(file, history.strokes);
        if (listener != null) listener.onHistory();
    }

    /** Keeps the untidied input of the last Tidy, to tune it against real handwriting. */
    private void dump(List<Stroke> strokes) {
        write(new File(file.getParentFile(), "last_tidy.txt"), strokes);
    }

    /** Writes on a background thread: a full page takes long enough to make the pen stutter. */
    private void write(File target, List<Stroke> strokes) {
        final List<Stroke> copy = new ArrayList<>(strokes);
        disk.execute(() -> {
            File temp = new File(target.getPath() + ".tmp");
            try (PrintWriter out = new PrintWriter(temp, "UTF-8")) {
                out.println(Library.INK_HEADER);
                for (Stroke s : copy) out.println(s.toLine());
                if (out.checkError()) throw new IOException("write error");
            } catch (IOException ex) {
                Log.e(TAG, "save failed: " + target, ex);
                return;
            }
            if (!temp.renameTo(target)) Log.e(TAG, "save failed: cannot replace " + target);
        });
    }

    private void load() {
        try {
            long began = SystemClock.uptimeMillis();
            history.strokes.addAll(Library.readInk(file));
            Log.i(TAG, "read " + history.strokes.size() + " strokes in " + (SystemClock.uptimeMillis() - began) + " ms");
        } catch (IOException | RuntimeException ex) {
            // Keep the unreadable file: saving over it would lose what is in it.
            Log.e(TAG, "load failed", ex);
            file.renameTo(new File(file.getPath() + ".unreadable"));
        }
    }

    /** Removes everything on the page in the middle of the screen. Undo brings it back. */
    void clearPage() {
        dropSelection();
        if (previewing) keepTidy();
        int page = (int) ((scrollY + getHeight() / scale / 2) / PAGE_H);
        List<Stroke> gone = new ArrayList<>();
        for (Stroke s : history.strokes) {
            float[] b = s.bounds();
            if ((int) ((b[1] + b[3]) / 2 / PAGE_H) == page) gone.add(s);
        }
        history.commit(gone, Collections.<Stroke>emptyList());
        redraw();
        save();
    }
}
