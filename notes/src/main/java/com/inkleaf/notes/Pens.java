package com.inkleaf.notes;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.view.MotionEvent;
import android.view.View;

/**
 * The pens standing in a tool's menu, shaded to look round. All drawn here, on a grid where the
 * axis is x = 0, the tip is y = 0 and the tray's floor is at FLOOR; the raised pen shows RAISE more.
 */
final class Pens extends View {
    interface Picked { void kind(int kind); }

    private static final float FLOOR = 462, RAISE = 168, WIDE = 300, UNIT_DP = 0.11f;

    private final int[] kinds;
    private final Picked picked;
    private final float[] lift;
    private final Bitmap[] art;
    private final Paint picture = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private int chosen, tint = -1;
    private ValueAnimator moving;

    Pens(Context c, int[] kinds, int chosen, Picked picked) {
        super(c);
        this.kinds = kinds;
        this.chosen = chosen;
        this.picked = picked;
        lift = new float[kinds.length];
        lift[chosen] = 1;
        art = new Bitmap[kinds.length];
    }

    /** The height the tray needs, in dp. */
    static float height() {
        return (FLOOR + RAISE + 24) * UNIT_DP;
    }

    /** The ink in hand colours the highlighter tips. */
    void show(Stroke ink) {
        if (tint == (ink.color | 0xFF000000)) return;
        tint = ink.color | 0xFF000000;
        for (int i = 0; i < art.length; i++) {
            if (kinds[i] == Stroke.HIGHLIGHTER || kinds[i] == Stroke.MARKER) art[i] = null;
        }
        invalidate();
    }

    /** A finger that has moved this far is swiping, not tapping. */
    private float downX;
    private boolean swiping;

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downX = e.getX();
                swiping = false;
                if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(true);
                if (moving != null) moving.cancel();
                break;
            case MotionEvent.ACTION_MOVE:
                if (!swiping && Math.abs(e.getX() - downX) > getResources().getDisplayMetrics().density * 8) swiping = true;
                if (swiping) {
                    // The pen under the finger rises and the one it left sinks, as the finger goes.
                    float slot = getWidth() / (float) kinds.length;
                    for (int k = 0; k < kinds.length; k++) {
                        lift[k] = Math.max(0, 1 - Math.abs(e.getX() - slot * (k + 0.5f)) / slot);
                    }
                    invalidate();
                }
                break;
            case MotionEvent.ACTION_UP: {
                int i = Math.max(0, Math.min(kinds.length - 1, (int) (e.getX() * kinds.length / getWidth())));
                choose(i);
                break;
            }
            case MotionEvent.ACTION_CANCEL:
                choose(chosen);
                break;
            default:
                break;
        }
        return true;
    }

    /** Springs the pens to rest with {@code i} raised; the change is told only when it is a new pen. */
    private void choose(int i) {
        final boolean fresh = i != chosen;
        chosen = i;
        final float[] from = lift.clone();
        if (moving != null) moving.cancel();
        moving = ValueAnimator.ofFloat(0, 1);
        moving.setDuration(460);
        moving.setInterpolator(Ui.SPRING);
        moving.addUpdateListener(a -> {
            float t = (float) a.getAnimatedValue();
            for (int k = 0; k < lift.length; k++) lift[k] = from[k] + ((k == chosen ? 1 : 0) - from[k]) * t;
            invalidate();
        });
        moving.start();
        if (fresh) picked.kind(kinds[i]);
    }

    @Override
    protected void onDraw(Canvas c) {
        float unit = getResources().getDisplayMetrics().density * UNIT_DP;
        float slot = getWidth() / (float) kinds.length;
        c.save();
        c.clipRect(0, 0, getWidth(), getHeight());
        float floor = getHeight();
        for (int i = 0; i < kinds.length; i++) {
            if (art[i] == null) art[i] = paint(kinds[i], tint, unit);
            float x = slot * (i + 0.5f), tip = floor - (FLOOR + lift[i] * RAISE) * unit;
            c.drawBitmap(art[i], x - art[i].getWidth() / 2f, tip, picture);
        }
        c.restore();
    }

    private static Bitmap paint(int kind, int ink, float unit) {
        Bitmap b = Bitmap.createBitmap(Math.round(WIDE * unit), Math.round((FLOOR + RAISE + 8) * unit),
                Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        c.scale(unit, unit);
        c.translate(WIDE / 2, 0);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        float end = FLOOR + RAISE + 8;
        switch (kind) {
            case Stroke.BALL: {
                silver(c, p, shape(-9, 4, 9, 4, 25, 80, -25, 80));
                black(c, p, shape(-31, 80, 31, 80, 34, 96, -34, 96));
                silver(c, p, shape(-33, 96, 33, 96, 68, 200, -68, 200));
                Path body = new Path();
                body.moveTo(-68, 200);
                body.lineTo(68, 200);
                body.cubicTo(92, 270, 106, 360, 106, FLOOR);
                body.lineTo(106, end);
                body.lineTo(-104, end);
                body.lineTo(-104, FLOOR);
                body.cubicTo(-102, 360, -90, 270, -68, 200);
                black(c, p, body);
                break;
            }
            case Stroke.FOUNTAIN: {
                Path wings = new Path();
                wings.moveTo(-52, 140);
                wings.lineTo(52, 140);
                wings.cubicTo(92, 210, 84, 320, 66, 372);
                wings.lineTo(-66, 372);
                wings.cubicTo(-84, 320, -92, 210, -52, 140);
                black(c, p, wings);
                Path nib = shape(0, 0, 57, 128, 56, 152, 40, 370, -40, 370, -56, 152, -57, 128);
                down(c, p, nib, 0, 370, 0xFF909196, 0xFF77787D, 0xFF222327);
                p.setColor(0xFF08080A);
                p.setStrokeWidth(5);
                p.setStyle(Paint.Style.STROKE);
                c.drawLine(0, 16, 0, 232, p);
                c.drawLine(-50, 190, -28, 368, p);
                c.drawLine(50, 190, 28, 368, p);
                p.setStyle(Paint.Style.FILL);
                c.drawCircle(0, 240, 13, p);
                black(c, p, shape(-93, 372, 93, 372, 93, 398, -93, 398));
                black(c, p, shape(-86, 398, 86, 398, 104, end, -104, end));
                break;
            }
            case Stroke.FELT: {
                black(c, p, shape(-2, 0, 2, 0, 23, 88, -23, 88));
                silver(c, p, shape(-30, 84, 30, 84, 36, 120, -36, 120));
                silver(c, p, shape(-46, 118, 46, 118, 74, 236, -74, 236));
                black(c, p, shape(-84, 236, 84, 236, 90, 374, -90, 374));
                black(c, p, shape(-104, 374, 104, 374, 104, end, -104, end));
                rim(c, p, 374, 104);
                break;
            }
            case Stroke.BRUSH: {
                Path hair = new Path();
                hair.moveTo(0, 0);
                hair.cubicTo(30, 80, 94, 200, 94, 330);
                hair.lineTo(90, 364);
                hair.lineTo(-90, 364);
                hair.lineTo(-94, 330);
                hair.cubicTo(-94, 200, -30, 80, 0, 0);
                down(c, p, hair, 0, 364, 0xFF4E4F54, 0xFF6C6D72, 0xFFB9BABF);
                shade(c, p, hair, 0x00000000, 0x00000000, 0x00000000, 0x55000000, 0xBB000000);
                black(c, p, shape(-97, 364, 97, 364, 99, end, -99, end));
                break;
            }
            case Stroke.HB:
            case Stroke.TWO_B: {
                black(c, p, shape(-105, 380, 105, 380, 105, end, -105, end));
                flat(c, p, 0xFF161618, shape(-34, 400, 40, 400, 40, end, -34, end));
                Path wood = new Path();
                wood.moveTo(-26, 90);
                wood.lineTo(26, 90);
                wood.lineTo(105, 394);
                wood.quadTo(72, 420, 40, 396);
                wood.quadTo(4, 428, -34, 396);
                wood.quadTo(-70, 420, -105, 394);
                wood.close();
                flat(c, p, 0xFFA9AAAF, wood);
                flat(c, p, 0xFF66676C, shape(-6, 90, 14, 90, 40, 400, -34, 400));
                flat(c, p, 0xFF808186, shape(14, 90, 26, 90, 105, 394, 40, 396));
                flat(c, p, 0xFF0C0C0E, shape(0, 0, 28, 92, -26, 92));
                flat(c, p, 0xFF77787D, shape(2, 14, 26, 90, 6, 90));
                p.setColor(0xFF8E8F94);
                p.setTypeface(Typeface.DEFAULT_BOLD);
                p.setTextSize(58);
                p.setTextAlign(Paint.Align.CENTER);
                c.save();
                c.rotate(90, 3, 495);
                c.drawText(kind == Stroke.HB ? "HB" : "2B", 3, 515, p);
                c.restore();
                break;
            }
            case Stroke.MARKER: {
                Path tip = new Path();
                tip.moveTo(-52, 122);
                tip.lineTo(-52, 60);
                tip.cubicTo(-46, -20, 46, -20, 52, 60);
                tip.lineTo(52, 122);
                tip.close();
                tinted(c, p, ink, tip);
                black(c, p, shape(-74, 120, 74, 120, 74, 166, -74, 166));
                Path neck = new Path();
                neck.moveTo(-74, 166);
                neck.lineTo(74, 166);
                neck.cubicTo(92, 210, 112, 270, 112, 370);
                neck.lineTo(-112, 370);
                neck.cubicTo(-112, 270, -92, 210, -74, 166);
                black(c, p, neck);
                black(c, p, shape(-124, 370, 124, 370, 124, end, -124, end));
                rim(c, p, 370, 120);
                break;
            }
            default: { // Highlighter: a pale tip in a clear collar.
                Path tip = new Path();
                tip.moveTo(-38, 110);
                tip.cubicTo(-34, -34, 34, -34, 38, 110);
                tip.close();
                tinted(c, p, mix(ink, 0xFFBBBBBB, 0.3f), tip);
                Path flare = new Path();
                flare.moveTo(-47, 186);
                flare.lineTo(47, 186);
                flare.cubicTo(52, 300, 100, 372, 140, 394);
                flare.lineTo(-140, 394);
                flare.cubicTo(-100, 372, -52, 300, -47, 186);
                shade(c, p, flare, 0x88808187, 0xAAB0B1B6, 0x88808187, 0x77707177, 0x66606167);
                flat(c, p, mix(ink, 0xFF808085, 0.75f), shape(-33, 190, 33, 190, 33, 392, -33, 392));
                shade(c, p, shape(-47, 110, 47, 110, 47, 188, -47, 188),
                        0xCC9A9BA0, 0xEED5D6DA, 0xCCB0B1B6, 0xCC9A9BA0, 0xCC808187);
                black(c, p, shape(-145, 390, 145, 390, 145, end, -145, end));
                break;
            }
        }
        return b;
    }

    private static Path shape(float... xy) {
        Path path = new Path();
        path.moveTo(xy[0], xy[1]);
        for (int i = 2; i < xy.length; i += 2) path.lineTo(xy[i], xy[i + 1]);
        path.close();
        return path;
    }

    private static void black(Canvas c, Paint p, Path shape) {
        shade(c, p, shape, 0xFF1C1C1F, 0xFF4C4D52, 0xFF151517, 0xFF0A0A0C, 0xFF35363A);
    }

    private static void silver(Canvas c, Paint p, Path shape) {
        shade(c, p, shape, 0xFF55565B, 0xFFD6D7DB, 0xFF85868B, 0xFF66676C, 0xFF4C4D52);
    }

    private static void tinted(Canvas c, Paint p, int ink, Path shape) {
        shade(c, p, shape, ink, mix(ink, 0xFFFFFFFF, 0.3f), ink, ink, mix(ink, 0xFF000000, 0.25f));
    }

    /** Fills a shape as a round thing lit from the left of its middle. */
    private static void shade(Canvas c, Paint p, Path shape, int a, int b, int mid, int d, int e) {
        RectF box = new RectF();
        shape.computeBounds(box, true);
        p.setColor(0xFF000000);
        p.setShader(new LinearGradient(box.left, 0, box.right, 0, new int[]{a, b, mid, d, e},
                new float[]{0, 0.24f, 0.5f, 0.8f, 1}, Shader.TileMode.CLAMP));
        c.drawPath(shape, p);
        p.setShader(null);
    }

    private static void down(Canvas c, Paint p, Path shape, float top, float bottom, int a, int b, int d) {
        p.setColor(0xFF000000);
        p.setShader(new LinearGradient(0, top, 0, bottom, new int[]{a, b, d}, null, Shader.TileMode.CLAMP));
        c.drawPath(shape, p);
        p.setShader(null);
    }

    private static void flat(Canvas c, Paint p, int color, Path shape) {
        p.setColor(color);
        c.drawPath(shape, p);
    }

    /** The thin catch of light where one part of a barrel meets the next. */
    private static void rim(Canvas c, Paint p, float y, float half) {
        p.setColor(0x44FFFFFF);
        c.drawRect(-half, y, half, y + 6, p);
    }

    static int mix(int a, int b, float t) {
        int out = 0xFF000000;
        for (int shift = 0; shift <= 16; shift += 8) {
            int from = (a >> shift) & 255, to = (b >> shift) & 255;
            out |= Math.round(from + (to - from) * t) << shift;
        }
        return out;
    }
}
