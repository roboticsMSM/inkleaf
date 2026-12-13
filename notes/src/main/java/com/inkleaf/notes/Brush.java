package com.inkleaf.notes;

import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.BlendMode;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;

import java.util.Random;

/** How each tool's ink looks. The page, the live stroke and the menu previews all draw through here. */
final class Brush {
    /** How many points a brush or fountain line takes to reach its width, and to leave it. */
    private static final int TAPER = 6, NIB_TAPER = 4;

    private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG), nib = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint wash = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final RectF tip = new RectF();
    /** Made once, when the first pencil line is drawn: menus build a Brush every time they open. */
    private static Shader soft, dark;

    /** Set while a see-through stroke is being built up solid. */
    private boolean solid;

    private int colorOf(Stroke s) {
        return solid ? s.color | 0xFF000000 : s.color;
    }

    /** On dark paper a highlighter has to lighten, not darken. */
    boolean night;

    Brush() {
        line.setStrokeCap(Paint.Cap.ROUND);
        wash.setStyle(Paint.Style.STROKE);
        wash.setStrokeJoin(Paint.Join.ROUND);
    }

    /**
     * Pencil grain: a speckle whose dots are either fully there or not at all, so that going over
     * the same dot twice (as joined segments do) changes nothing.
     */
    private static Shader grain(float cover, int seed) {
        int size = 256; // Big enough that its repeats do not show along a line.
        Random random = new Random(seed);
        byte[] dots = new byte[size * size];
        for (int i = 0; i < dots.length; i++) dots[i] = random.nextFloat() < cover ? (byte) 0xFF : 0;
        Bitmap b = Bitmap.createBitmap(size, size, Bitmap.Config.ALPHA_8);
        b.copyPixelsFromBuffer(java.nio.ByteBuffer.wrap(dots));
        return new BitmapShader(b, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT);
    }

    private static synchronized Shader soft() {
        if (soft == null) soft = grain(0.68f, 1);
        return soft;
    }

    private static synchronized Shader dark() {
        if (dark == null) dark = grain(0.86f, 2);
        return dark;
    }

    /** The notebook's folder, where inserted pictures are kept. */
    java.io.File folder;
    /** Pictures in use, shared by every brush so a page, its thumbnail and export load them once. */
    private static final android.util.LruCache<String, Bitmap> PICTURES =
            new android.util.LruCache<String, Bitmap>(32 * 1024 * 1024) {
                @Override
                protected int sizeOf(String key, Bitmap b) {
                    return b.getByteCount();
                }
            };

    /**
     * Set by the page on screen: pictures are then read away from its thread, and this is told
     * which patch of the page to draw again when one arrives. Left null (thumbnails, export),
     * they are read on the spot.
     */
    java.util.function.Consumer<RectF> arrived;
    /** Screen pixels to a page unit, for the page on screen. */
    float pixels;
    private static final java.util.concurrent.ExecutorService READER =
            java.util.concurrent.Executors.newSingleThreadExecutor();
    /** Being read, or unreadable: not asked for again. */
    private static final java.util.Set<String> ASKED =
            java.util.Collections.synchronizedSet(new java.util.HashSet<String>());

    private static Bitmap read(String path) {
        android.graphics.BitmapFactory.Options o = new android.graphics.BitmapFactory.Options();
        // Photos have no see-through parts, and take half the room this way.
        if (path.endsWith(".jpg")) o.inPreferredConfig = Bitmap.Config.RGB_565;
        Bitmap b = android.graphics.BitmapFactory.decodeFile(path, o);
        if (b != null) {
            b.prepareToDraw();
            PICTURES.put(path, b);
        }
        return b;
    }

    private void picture(Canvas c, Stroke s) {
        float[] b = s.bounds();
        tip.set(b[0], b[1], b[2], b[3]);
        if (s.payload.startsWith(Stickers.PREFIX)) {
            Stickers.draw(c, s.payload.substring(Stickers.PREFIX.length()), tip);
            return;
        }
        if (folder == null) return;
        String path = new java.io.File(folder, s.payload).getPath();
        // The page's tiles are painted without the graphics chip, which is slow at resizing a
        // photo. So a copy the exact size it appears at is made once and then only copied across.
        int wide = arrived != null && !c.isHardwareAccelerated() ? Math.round(tip.width() * pixels) : 0;
        String sized = path + "#" + wide;
        Bitmap bitmap = wide > 0 ? PICTURES.get(sized) : null;
        if (bitmap != null) {
            c.drawBitmap(bitmap, null, tip, smooth);
            return;
        }
        bitmap = PICTURES.get(path);
        if (bitmap == null && arrived == null) bitmap = read(path);
        if (bitmap == null) {
            if (arrived == null) return;
            if (ASKED.add(path)) {
                final java.util.function.Consumer<RectF> then = arrived;
                final RectF where = new RectF(tip);
                READER.execute(() -> {
                    if (read(path) == null) return;
                    ASKED.remove(path);
                    new android.os.Handler(android.os.Looper.getMainLooper()).post(() -> then.accept(where));
                });
            }
            // A plain patch holds its place for the moment it takes.
            wash.setBlendMode(null);
            wash.setStyle(Paint.Style.FILL);
            wash.setColor(0x22808080);
            c.drawRect(tip, wash);
            wash.setStyle(Paint.Style.STROKE);
            return;
        }
        if (wide > 0 && wide < bitmap.getWidth()) {
            bitmap = Bitmap.createScaledBitmap(bitmap, wide,
                    Math.max(1, Math.round(tip.height() * pixels)), true);
            PICTURES.put(sized, bitmap);
        }
        c.drawBitmap(bitmap, null, tip, smooth);
    }

    private final Paint smooth = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG);

    /** The words laid out at the box's own width. */
    static android.text.StaticLayout layout(TextBox t, int colour) {
        android.text.TextPaint p = new android.text.TextPaint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
        p.setTextSize(t.size);
        p.setColor(colour);
        p.setUnderlineText(t.underline);
        p.setTypeface(android.graphics.Typeface.create("sans-serif",
                (t.bold ? android.graphics.Typeface.BOLD : 0) | (t.italic ? android.graphics.Typeface.ITALIC : 0)));
        String words = t.shown();
        int wide = Math.max(40, Math.round(t.width - 24 - t.indent * t.size * 1.4f));
        return android.text.StaticLayout.Builder.obtain(words, 0, words.length(), p, wide)
                .setAlignment(t.align == 1 ? android.text.Layout.Alignment.ALIGN_CENTER
                        : t.align == 2 ? android.text.Layout.Alignment.ALIGN_OPPOSITE
                        : android.text.Layout.Alignment.ALIGN_NORMAL)
                .build();
    }

    static float height(TextBox t) {
        return layout(t, 0xFF000000).getHeight() + 24;
    }

    private void words(Canvas c, Stroke s) {
        TextBox t = TextBox.unpack(s.payload);
        float[] b = s.bounds();
        android.text.StaticLayout layout = layout(t, s.color);
        c.save();
        c.translate(b[0], b[1]);
        // A box resized with the lasso scales its words with it.
        float k = (b[2] - b[0]) / t.width;
        c.scale(k, k);
        if (t.back != 0) {
            wash.setBlendMode(null);
            wash.setStyle(Paint.Style.FILL);
            wash.setColor(t.back);
            tip.set(0, 0, t.width, Math.max(layout.getHeight() + 24, (b[3] - b[1]) / k));
            c.drawRoundRect(tip, 10, 10, wash);
            wash.setStyle(Paint.Style.STROKE);
        }
        c.translate(12 + t.indent * t.size * 1.4f, 12);
        layout.draw(c);
        c.restore();
    }

    /** A link: a soft chip with an arrow and its words, underlined. */
    private void link(Canvas c, Stroke s) {
        float[] b = s.bounds();
        Link to = Link.of(s.payload);
        float h = b[3] - b[1];
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(s.color & 0xFFFFFF | 0x1F000000);
        tip.set(b[0], b[1], b[2], b[3]);
        c.drawRoundRect(tip, h / 3, h / 3, p);
        p.setColor(s.color);
        p.setTextSize(h * 0.5f);
        String words = "\u2197  " + to.label;
        float room = b[2] - b[0] - h * 0.6f, wide = p.measureText(words);
        if (wide > room) p.setTextSize(h * 0.5f * room / wide);
        p.setUnderlineText(true);
        c.drawText(words, b[0] + h * 0.3f, b[1] + h * 0.68f, p);
    }

    void stroke(Canvas c, Stroke s) {
        if (s.tool == Stroke.IMAGE) {
            if (s.size() > 1) picture(c, s);
            return;
        }
        if (s.tool == Stroke.LINK) {
            link(c, s);
            return;
        }
        if (s.tool == Stroke.TEXT) {
            if (s.size() > 1) words(c, s);
            return;
        }
        if (s.wash()) {
            wash(c, s);
            return;
        }
        int n = s.size();
        if (s.tool == Stroke.SHAPE || s.tool == Stroke.TAPE) {
            outline(c, s);
            return;
        }
        if (flowing(s) && n > 0) {
            flowing(c, s);
            return;
        }
        if (s.sheer() && n > 0) {
            // Drawn solid on a sheet of its own and laid down once, so joints do not darken.
            float[] b = s.bounds();
            float r = s.reach();
            c.saveLayerAlpha(b[0] - r, b[1] - r, b[2] + r, b[3] + r, s.color >>> 24);
            solid = true;
            for (int i = 0; i < n; i++) segment(c, s, i, n);
            solid = false;
            c.restore();
            return;
        }
        for (int i = 0; i < n; i++) segment(c, s, i, n);
    }

    /**
     * The part of a pen or pencil stroke that ends at point i. {@code total} is the stroke's length
     * once it is finished, or -1 while it is still being drawn.
     */
    void segment(Canvas c, Stroke s, int i, int total) {
        int from = Math.max(0, i - 1);
        float x0 = s.x(from), y0 = s.y(from), x = s.x(i), y = s.y(i);
        float width = s.width(s.press(i));
        line.setColor(colorOf(s));
        line.setShader(s.tool == Stroke.HB ? soft() : s.tool == Stroke.TWO_B ? dark() : null);
        if (flowing(s)) {
            float before = widthAt(s, from, total);
            path.rewind();
            if (i == 0) path.addCircle(x, y, before / 2, Path.Direction.CW);
            else bead(x0, y0, before, x, y, widthAt(s, i, total));
            nib.setColor(colorOf(s));
            c.drawPath(path, nib);
            return;
        }
        if (s.tool == Stroke.FELT) {
            felt(c, s, i, total, width);
            return;
        }
        line.setStrokeWidth(width);
        c.drawLine(x0, y0, x, y, line);
    }

    /** The fountain pen and brush come to soft points at both ends. */
    private static float taper(Stroke s, int i, int total) {
        if (s.tool == Stroke.FOUNTAIN && !Stroke.classicFountain) {
            // Nearly full at the start, a little finer where the pen lifts.
            float head = 0.92f + 0.08f * Math.min(1, (i + 1f) / NIB_TAPER);
            float tail = total > 0 ? 0.8f + 0.2f * Math.min(1, (total - i) / (float) NIB_TAPER) : 1;
            return Math.min(head, tail);
        }
        boolean brush = s.tool == Stroke.BRUSH;
        int over = brush ? TAPER : NIB_TAPER;
        float t = Math.min(1, (i + 1f) / over);
        if (total > 0) t = Math.min(t, (total - i) / (float) over);
        return brush ? Math.max(0.2f, t) : 0.45f + 0.55f * t;
    }

    /**
     * Adds a length of line whose width changes along it: a round end at the far point and a sloped
     * side to it from the last one. Every piece winds the same way, so filled together they are one
     * shape, with one clean edge however many points it has.
     */
    private void bead(float x0, float y0, float w0, float x, float y, float w) {
        float dx = x - x0, dy = y - y0, length = (float) Math.hypot(dx, dy);
        if (length > 0.01f) {
            float nx = -dy / length, ny = dx / length;
            path.moveTo(x0 - nx * w0 / 2, y0 - ny * w0 / 2);
            path.lineTo(x - nx * w / 2, y - ny * w / 2);
            path.lineTo(x + nx * w / 2, y + ny * w / 2);
            path.lineTo(x0 + nx * w0 / 2, y0 + ny * w0 / 2);
            path.close();
        }
        path.addCircle(x, y, w / 2, Path.Direction.CW);
    }

    /** Whether this tool's width follows the pen's speed. */
    private static boolean flowing(Stroke s) {
        return s.tool == Stroke.FOUNTAIN || s.tool == Stroke.BRUSH;
    }

    private float widthAt(Stroke s, int i, int total) {
        return s.width(s.press(i)) * taper(s, i, total);
    }

    /** A whole fountain or brush line, filled once: see-through ink needs no sheet of its own. */
    private void flowing(Canvas c, Stroke s) {
        int n = s.size();
        path.rewind();
        float last = widthAt(s, 0, n);
        path.addCircle(s.x(0), s.y(0), last / 2, Path.Direction.CW);
        for (int i = 1; i < n; i++) {
            float w = widthAt(s, i, n);
            bead(s.x(i - 1), s.y(i - 1), last, s.x(i), s.y(i), w);
            last = w;
        }
        nib.setColor(s.color);
        c.drawPath(path, nib);
    }

    /**
     * The felt tip draws one even width. Its roundness shapes the two ends of the line: square-cut
     * at 0, fully round at the most. The far end is added once the stroke is finished.
     */
    private void felt(Canvas c, Stroke s, int i, int total, float width) {
        int from = Math.max(0, i - 1);
        line.setStrokeWidth(width);
        line.setStrokeCap(Paint.Cap.BUTT);
        c.drawLine(s.x(from), s.y(from), s.x(i), s.y(i), line);
        line.setStrokeCap(Paint.Cap.ROUND);
        nib.setColor(colorOf(s));
        // Fill the notch between this segment and the one before it.
        if (i > 1) c.drawCircle(s.x(from), s.y(from), width / 2, nib);
        if (i == Math.min(1, s.size() - 1)) end(c, s, 0, 1, width);
        if (total > 0 && i == total - 1) end(c, s, total - 1, -1, width);
    }

    /** Caps one end of a felt line, looking {@code step} points along it to find which way it runs. */
    private void end(Canvas c, Stroke s, int at, int step, float width) {
        float x = s.x(at), y = s.y(at), dx = 1, dy = 0;
        for (int k = at + step; k >= 0 && k < s.size(); k += step) {
            dx = x - s.x(k);
            dy = y - s.y(k);
            if (dx * dx + dy * dy > 16) break;
        }
        float half = width / 2, corner = half * s.round / Stroke.ROUNDEST;
        c.save();
        c.translate(x, y);
        c.rotate((float) Math.toDegrees(Math.atan2(dy, dx)));
        // Only the outer half sticks out past the line; the inner half lies under it.
        tip.set(-half, -half, half, half);
        c.drawRoundRect(tip, corner, corner, nib);
        c.restore();
    }

    /** A shape or a strip of tape: one even path. */
    private void outline(Canvas c, Stroke s) {
        int n = s.size();
        if (n == 0) return;
        path.rewind();
        path.moveTo(s.x(0), s.y(0));
        for (int i = 1; i < n; i++) path.lineTo(s.x(i), s.y(i));
        if (n == 1) path.lineTo(s.x(0) + 0.1f, s.y(0));
        boolean tape = s.tool == Stroke.TAPE;
        wash.setColor(s.color);
        wash.setStrokeWidth(s.width(1));
        wash.setStrokeCap(tape ? Paint.Cap.BUTT : Paint.Cap.ROUND);
        wash.setBlendMode(null);
        c.drawPath(path, wash);
    }

    /** See-through ink goes down as one shape, so it never darkens where its own segments meet. */
    private void wash(Canvas c, Stroke s) {
        int n = s.size();
        if (n == 0) return;
        path.rewind();
        path.moveTo(s.x(0), s.y(0));
        for (int i = 1; i < n; i++) path.lineTo(s.x(i), s.y(i));
        if (n == 1) path.lineTo(s.x(0) + 0.1f, s.y(0));
        boolean highlighter = s.tool == Stroke.HIGHLIGHTER;
        wash.setColor(s.color);
        wash.setStrokeWidth(s.width(1));
        wash.setStrokeCap(highlighter ? Paint.Cap.BUTT : Paint.Cap.ROUND);
        // A highlighter tints the paper and leaves dark writing dark, whichever came first.
        wash.setBlendMode(highlighter ? night ? BlendMode.SCREEN : BlendMode.MULTIPLY : null);
        c.drawPath(path, wash);
    }
}
