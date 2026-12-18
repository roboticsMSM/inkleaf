package com.inkleaf.notes;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.view.View;

import java.util.Random;

/**
 * Winter on the home screen: a few faint snowflakes drifting down behind everything (a view that passes every
 * touch through), and the pile of snow on top of a notebook, which is deeper the more times the app has been opened.
 */
final class Snow extends View {
    private static final int FLAKES = 26;
    private static final int PICTURE = 72;
    private final float[] x = new float[FLAKES], y = new float[FLAKES], scale = new float[FLAKES],
            fall = new float[FLAKES], sway = new float[FLAKES], phase = new float[FLAKES],
            spin = new float[FLAKES], turn = new float[FLAKES];
    private final int[] faint = new int[FLAKES];
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Matrix place = new Matrix();
    private final Bitmap flake;
    private long last;
    private boolean wanted, resumed;

    Snow(Context context) {
        super(context);
        float density = context.getResources().getDisplayMetrics().density;
        flake = crystal();
        Random random = new Random(12);
        for (int i = 0; i < FLAKES; i++) {
            x[i] = random.nextFloat();
            y[i] = random.nextFloat();
            // Far flakes are small, slow and very faint; near ones a little larger, still faint.
            float near = random.nextFloat();
            scale[i] = (9 + 13 * near) * density / PICTURE;
            fall[i] = 0.030f + 0.035f * near;
            sway[i] = (10 + 24 * random.nextFloat()) * density;
            phase[i] = random.nextFloat() * 6.28f;
            spin[i] = (random.nextFloat() - 0.5f) * 40f;
            turn[i] = random.nextFloat() * 60f;
            faint[i] = Math.round(26 + 44 * near);
        }
        setWillNotDraw(false);
        setClickable(false);
        setFocusable(false);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    /** One six-armed snow crystal, white on clear, drawn once and reused. */
    private static Bitmap crystal() {
        Bitmap b = Bitmap.createBitmap(PICTURE, PICTURE, Bitmap.Config.ALPHA_8);
        Canvas c = new Canvas(b);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeWidth(3.4f);
        p.setColor(0xFFFFFFFF);
        float m = PICTURE / 2f, r = m - 4;
        Path arm = new Path();
        arm.moveTo(0, 0);
        arm.lineTo(0, -r);
        // Two small branches on each arm.
        arm.moveTo(0, -r * 0.45f);
        arm.lineTo(-r * 0.24f, -r * 0.69f);
        arm.moveTo(0, -r * 0.45f);
        arm.lineTo(r * 0.24f, -r * 0.69f);
        arm.moveTo(0, -r * 0.72f);
        arm.lineTo(-r * 0.15f, -r * 0.87f);
        arm.moveTo(0, -r * 0.72f);
        arm.lineTo(r * 0.15f, -r * 0.87f);
        c.translate(m, m);
        for (int i = 0; i < 6; i++) {
            c.drawPath(arm, p);
            c.rotate(60);
        }
        return b;
    }

    /** Whether the snow is switched on in Settings. */
    void wanted(boolean on) {
        wanted = on;
        update();
    }

    /** Whether the screen is in front; nothing is drawn while it is not. */
    void resumed(boolean on) {
        resumed = on;
        update();
    }

    private void update() {
        setVisibility(wanted ? VISIBLE : GONE);
        last = 0;
        if (wanted && resumed) postInvalidateOnAnimation();
    }

    @Override
    protected void onDraw(Canvas c) {
        if (!wanted || !resumed) return;
        long now = System.nanoTime();
        float dt = last == 0 ? 0 : Math.min(0.05f, (now - last) / 1e9f);
        last = now;
        int w = getWidth(), h = getHeight();
        for (int i = 0; i < FLAKES; i++) {
            y[i] += fall[i] * dt;
            phase[i] += dt * 0.7f;
            turn[i] += spin[i] * dt;
            if (y[i] > 1.04f) {
                y[i] = -0.04f;
                x[i] = (x[i] * 7.31f + 0.37f) % 1f;
            }
            float fx = x[i] * w + (float) Math.sin(phase[i]) * sway[i];
            place.reset();
            place.postTranslate(-PICTURE / 2f, -PICTURE / 2f);
            place.postRotate(turn[i]);
            place.postScale(scale[i], scale[i]);
            place.postTranslate(fx, y[i] * h);
            paint.setColor(0xFFDCE9FF);
            paint.setAlpha(faint[i]);
            c.drawBitmap(flake, place, paint);
        }
        postInvalidateOnAnimation();
    }

    // ---- The pile on a notebook ----

    /** How deep the snow on a notebook lies, in dp: a little always, more with every opening. */
    static float depth(int opens) {
        return 7 + 9 * (1 - (float) Math.exp(-opens / 10.0));
    }

    /**
     * A cap of snow on the top of a notebook, in the style of a cartoon winter border: a puffy white cap that
     * follows the notebook's rounded corners, light blue underneath, with icicles hanging over the cover.
     */
    static final class Pile extends android.graphics.drawable.Drawable {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path = new Path();
        private final float rise, corner, overhang, longest, density;
        private final int seed;

        /**
         * {@code rise} is how thick the cap is, {@code corner} the notebook's corner radius, {@code overhang} how
         * far the cap reaches past each side and {@code longest} the longest icicle, all in pixels.
         */
        Pile(int seed, float rise, float corner, float overhang, float longest, float density) {
            this.seed = seed;
            this.rise = rise;
            this.corner = corner;
            this.overhang = overhang;
            this.longest = longest;
            this.density = density;
        }

        /** How far below the notebook's top edge its outline is, {@code across} pixels from its left edge. */
        private float outline(float across, float page) {
            float a = Math.max(0, Math.min(page, across));
            float edge = Math.min(a, page - a);
            if (edge >= corner) return 0;
            float dx = corner - edge;
            return corner - (float) Math.sqrt(Math.max(0, corner * corner - dx * dx));
        }

        @Override
        public void draw(Canvas c) {
            float w = getBounds().width();
            float page = w - 2 * overhang, y0 = rise;
            Random random = new Random(seed);
            float ph1 = random.nextFloat() * 6.28f, ph2 = random.nextFloat() * 6.28f, ph3 = random.nextFloat() * 6.28f;
            float puffs = Math.max(3, w / (15 * density)), hangs = Math.max(3, w / (11 * density));
            int steps = Math.max(48, Math.round(w / (1.5f * density)));
            float[] x = new float[steps + 1], upper = new float[steps + 1], lower = new float[steps + 1], bell = new float[steps + 1];
            for (int i = 0; i <= steps; i++) {
                float t = i / (float) steps;
                x[i] = t * w;
                float edge = outline(x[i] - overhang, page);
                bell[i] = (float) Math.pow(Math.sin(Math.PI * t), 0.6);
                // Round puffs along the top; a swell or two where the seed puts them.
                float puff = (float) Math.pow(Math.abs(Math.sin(t * puffs * Math.PI + ph1)), 0.7);
                float swell = 0.86f + 0.14f * (float) Math.sin(ph2 + t * 5);
                float height = 1.2f * density + (rise - 1.6f * density) * bell[i] * swell * (0.8f + 0.2f * puff);
                // The underside hangs in rounded blobs.
                float blob = (float) Math.pow(Math.abs(Math.sin(t * hangs * Math.PI + ph3)), 0.8);
                float lip = 1.0f * density + 0.42f * rise * bell[i] * (0.3f + 0.7f * blob);
                upper[i] = y0 + edge - height;
                lower[i] = y0 + edge + lip;
            }
            paint.setStyle(Paint.Style.FILL);
            paint.setStrokeJoin(Paint.Join.ROUND);
            // Icicles first, so the cap overlaps their tops.
            float at = 3 * density;
            while (at < w - 3 * density) {
                int i = Math.min(steps, Math.round(at / w * steps));
                float wd = (2.2f + 2.6f * random.nextFloat()) * density;
                float len = longest * (0.18f + 0.82f * (float) Math.pow(random.nextFloat(), 1.7)) * (0.45f + 0.55f * bell[i]);
                float top = lower[i] - 1.5f * density, tip = lower[i] + len;
                float lean = (random.nextFloat() - 0.5f) * 1.2f * density;
                path.reset();
                path.moveTo(at - wd / 2, top);
                path.lineTo(at + wd / 2, top);
                path.lineTo(at + lean, tip);
                path.close();
                paint.setColor(0xFFB6D8F2);
                c.drawPath(path, paint);
                // The lit side.
                path.reset();
                path.moveTo(at - wd / 2, top);
                path.lineTo(at - wd * 0.05f, top);
                path.lineTo(at + lean * 0.9f, tip - len * 0.04f);
                path.close();
                paint.setColor(0xFFDCEEFB);
                c.drawPath(path, paint);
                at += (5 + 6 * random.nextFloat()) * density;
            }
            // The cap.
            path.reset();
            path.moveTo(x[0], lower[0]);
            for (int i = 0; i <= steps; i++) path.lineTo(x[i], upper[i]);
            for (int i = steps; i >= 0; i--) path.lineTo(x[i], lower[i]);
            path.close();
            paint.setColor(0xFFFAFDFF);
            c.drawPath(path, paint);
            // Light blue under the white, as in a cartoon cap.
            path.reset();
            path.moveTo(x[0], lower[0]);
            for (int i = 0; i <= steps; i++) {
                float u = 0.5f + 0.5f * (float) Math.sin(i * 0.9f + ph2);
                path.lineTo(x[i], lower[i] - (lower[i] - upper[i]) * (0.28f + 0.14f * u));
            }
            for (int i = steps; i >= 0; i--) path.lineTo(x[i], lower[i]);
            path.close();
            paint.setColor(0xFFCFE5F8);
            c.drawPath(path, paint);
            // Small blue creases in the white, where the puffs meet.
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeWidth(1.1f * density);
            paint.setColor(0xFFA9CCEC);
            for (int k = 0; k < 7; k++) {
                int i = steps / 10 + random.nextInt(steps * 4 / 5);
                int j = Math.min(steps, i + 4 + random.nextInt(6));
                float y = upper[i] + (lower[i] - upper[i]) * 0.45f;
                c.drawLine(x[i], y, x[j], upper[j] + (lower[j] - upper[j]) * 0.45f, paint);
            }
            paint.setStyle(Paint.Style.FILL);
        }

        @Override public void setAlpha(int alpha) { }
        @Override public void setColorFilter(android.graphics.ColorFilter f) { }
        @Override public int getOpacity() { return android.graphics.PixelFormat.TRANSLUCENT; }
    }
}
