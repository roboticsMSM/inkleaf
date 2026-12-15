package com.inkleaf.notes;

import android.app.Activity;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;

/**
 * A frosted-glass panel that springs out of whatever opened it. The glass is a blurred picture of the
 * screen, taken once as the panel opens, so it costs nothing while the panel is up.
 */
final class Popover extends FrameLayout {
    private static final int SHRINK = 16;
    private static Popover open;

    final LinearLayout panel;
    /** A sub-menu beside the panel, or null. It goes when the panel does. */
    private LinearLayout side;
    private final Bitmap frost;
    private final View dim;
    private boolean closing;
    /** Run once when the panel goes away. */
    Runnable onClose;

    /** Closes the open panel, if there is one. Returns false when there was nothing to close. */
    static boolean dismiss() {
        if (open == null) return false;
        open.close();
        return true;
    }

    /** Opens under {@code anchor}, or in the upper middle of the screen when it is null. */
    static Popover show(Activity activity, View anchor, int widthDp) {
        dismiss();
        ViewGroup content = activity.findViewById(android.R.id.content);
        long begin = android.os.SystemClock.uptimeMillis();
        Popover p = new Popover(activity, snapshot(content.getChildAt(0)));
        android.util.Log.i("InkleafUi", "glass made in " + (android.os.SystemClock.uptimeMillis() - begin) + " ms");
        content.addView(p);
        p.place(content, anchor, Ui.dp(activity, widthDp));
        open = p;
        return p;
    }

    /**
     * Opens to the left of {@code side}, and at one of three fixed heights (top, middle or bottom of the
     * screen) by where {@code anchor} is. It never goes off the screen.
     */
    static Popover showBeside(Activity activity, View side, View anchor, int widthDp) {
        dismiss();
        ViewGroup content = activity.findViewById(android.R.id.content);
        Popover p = new Popover(activity, snapshot(content.getChildAt(0)));
        content.addView(p);
        p.placeBeside(content, side, anchor, Ui.dp(activity, widthDp));
        open = p;
        return p;
    }

    private void placeBeside(ViewGroup content, View side, View anchor, int width) {
        int[] s = new int[2], a = new int[2], c = new int[2];
        side.getLocationInWindow(s);
        anchor.getLocationInWindow(a);
        content.getLocationInWindow(c);
        int edge = Ui.dp(getContext(), 12), gap = Ui.dp(getContext(), 8);
        LayoutParams at = new LayoutParams(width, LayoutParams.WRAP_CONTENT);
        at.leftMargin = Math.max(edge, s[0] - c[0] - width - gap);
        float where = (a[1] - c[1] + anchor.getHeight() / 2f) / Math.max(1, content.getHeight());
        final float pivotY;
        if (where < 0.34f) {
            at.gravity = android.view.Gravity.TOP;
            at.topMargin = edge;
            pivotY = 0;
        } else if (where > 0.66f) {
            at.gravity = android.view.Gravity.BOTTOM;
            at.bottomMargin = edge;
            pivotY = 1;
        } else {
            at.gravity = android.view.Gravity.CENTER_VERTICAL;
            pivotY = 0.5f;
        }
        addView(panel, at);
        dim.setAlpha(0);
        dim.animate().alpha(1).setDuration(220).start();
        panel.setAlpha(0);
        final float pivotX = width;
        panel.post(() -> {
            panel.setPivotX(pivotX);
            panel.setPivotY(panel.getHeight() * pivotY);
            panel.setScaleX(0.82f);
            panel.setScaleY(0.82f);
            panel.animate().alpha(1).scaleX(1).scaleY(1).setDuration(460).setInterpolator(Ui.SPRING)
                    .withLayer().start();
        });
    }

    private Popover(Context c, Bitmap glass) {
        super(c);
        dim = new View(c);
        dim.setBackgroundColor(0x66000000);
        dim.setOnClickListener(v -> close());
        addView(dim);
        frost = glass;
        panel = new Glass(c, glass);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setClickable(true);
        int pad = Ui.dp(c, 10);
        panel.setPadding(pad, pad, pad, pad);
        panel.setElevation(Ui.dp(c, 18));
    }

    private void place(ViewGroup content, View anchor, int width) {
        LayoutParams at = new LayoutParams(width, LayoutParams.WRAP_CONTENT);
        float pivotX = width / 2f, pivotY = 0;
        if (anchor == null) {
            at.leftMargin = (content.getWidth() - width) / 2;
            at.topMargin = content.getHeight() / 5;
        } else {
            int[] a = new int[2], c = new int[2];
            anchor.getLocationInWindow(a);
            content.getLocationInWindow(c);
            int edge = Ui.dp(getContext(), 12);
            int centre = a[0] - c[0] + anchor.getWidth() / 2;
            at.leftMargin = Math.max(edge, Math.min(content.getWidth() - width - edge, centre - width / 2));
            at.topMargin = a[1] - c[1] + anchor.getHeight() + Ui.dp(getContext(), 6);
            // Near the bottom of the screen the panel goes above its anchor instead.
            if (at.topMargin > content.getHeight() * 0.62f) {
                at.topMargin = 0;
                at.gravity = android.view.Gravity.BOTTOM;
                at.bottomMargin = content.getHeight() - (a[1] - c[1]) + Ui.dp(getContext(), 6);
                pivotY = -1;
            }
            pivotX = centre - at.leftMargin;
        }
        addView(panel, at);
        final float x = pivotX, y = pivotY;
        dim.setAlpha(0);
        dim.animate().alpha(1).setDuration(220).start();
        panel.setAlpha(0);
        final boolean under = anchor != null && at.gravity != android.view.Gravity.BOTTOM;
        panel.post(() -> {
            // The rows are in by now. A long menu under its anchor moves up as far as it must to fit.
            if (under) {
                panel.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                        View.MeasureSpec.UNSPECIFIED);
                int edge = Ui.dp(getContext(), 8);
                int most = Math.max(edge, content.getHeight() - panel.getMeasuredHeight() - edge);
                if (at.topMargin > most) at.topMargin = most;
                panel.setLayoutParams(at);
            }
            panel.setPivotX(x);
            panel.setPivotY(y < 0 ? panel.getHeight() : 0);
            panel.setScaleX(0.82f);
            panel.setScaleY(0.82f);
            panel.animate().alpha(1).scaleX(1).scaleY(1).setDuration(460).setInterpolator(Ui.SPRING)
                    .withLayer().start();
        });
    }

    /** Opens, or empties for filling again, a second panel next to the first, level with its top. */
    LinearLayout beside(int widthDp) {
        if (side != null) {
            side.removeAllViews();
            return side;
        }
        Context c = getContext();
        side = new Glass(c, frost);
        side.setOrientation(LinearLayout.VERTICAL);
        side.setClickable(true);
        side.setPadding(Ui.dp(c, 16), Ui.dp(c, 12), Ui.dp(c, 16), Ui.dp(c, 12));
        side.setElevation(Ui.dp(c, 18));
        int width = Ui.dp(c, widthDp), gap = Ui.dp(c, 8);
        LayoutParams at = new LayoutParams(width, LayoutParams.WRAP_CONTENT);
        // To the left if there is room there, as the menus hang from the right-hand corner.
        at.leftMargin = panel.getLeft() >= width + gap ? panel.getLeft() - width - gap
                : Math.min(getWidth() - width, panel.getRight() + gap);
        at.topMargin = panel.getTop();
        addView(side, at);
        side.setAlpha(0);
        side.setTranslationX(Ui.dp(c, 24));
        side.animate().alpha(1).translationX(0).setDuration(420).setInterpolator(Ui.SPRING).start();
        return side;
    }

    /** Replaces the panel's contents, letting the new rows slide in one after another. */
    void swap(Runnable fill, boolean forward) {
        panel.removeAllViews();
        fill.run();
        float from = Ui.dp(getContext(), forward ? 36 : -36);
        for (int i = 0; i < panel.getChildCount(); i++) {
            View child = panel.getChildAt(i);
            child.setAlpha(0);
            child.setTranslationX(from);
            child.animate().alpha(1).translationX(0).setStartDelay(i * 25L).setDuration(400)
                    .setInterpolator(Ui.SPRING).start();
        }
    }

    void close() {
        if (closing) return;
        closing = true;
        if (open == this) open = null;
        if (onClose != null) onClose.run();
        View focus = findFocus();
        if (focus != null) {
            ((android.view.inputmethod.InputMethodManager) getContext().getSystemService(Context.INPUT_METHOD_SERVICE))
                    .hideSoftInputFromWindow(getWindowToken(), 0);
        }
        dim.animate().alpha(0).setDuration(150).start();
        if (side != null) side.animate().alpha(0).setDuration(150).setInterpolator(null).start();
        panel.animate().alpha(0).scaleX(0.9f).scaleY(0.9f).setDuration(150).setInterpolator(null).withLayer()
                .withEndAction(() -> {
                    ViewGroup parent = (ViewGroup) getParent();
                    if (parent != null) parent.removeView(this);
                }).start();
    }

    private static Bitmap snapshot(View screen) {
        Bitmap small = Bitmap.createBitmap(Math.max(1, screen.getWidth() / SHRINK),
                Math.max(1, screen.getHeight() / SHRINK), Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(small);
        c.drawColor(Ui.BACKGROUND);
        c.scale(1f / SHRINK, 1f / SHRINK);
        screen.draw(c);
        int w = small.getWidth(), h = small.getHeight();
        int[] a = new int[w * h], b = new int[w * h];
        small.getPixels(a, 0, w, 0, 0, w, h);
        for (int pass = 0; pass < 3; pass++) {
            blur(a, b, w, h, 1, w);
            blur(b, a, h, w, w, 1);
        }
        small.setPixels(a, 0, w, 0, 0, w, h);
        return small;
    }

    /** One box blur along rows or columns, depending on the strides given. */
    private static void blur(int[] in, int[] out, int length, int lines, int step, int lineStep) {
        final int r = 2;
        for (int line = 0; line < lines; line++) {
            int start = line * lineStep;
            for (int i = 0; i < length; i++) {
                int red = 0, green = 0, blue = 0;
                for (int k = -r; k <= r; k++) {
                    int v = in[start + Math.max(0, Math.min(length - 1, i + k)) * step];
                    red += (v >> 16) & 255;
                    green += (v >> 8) & 255;
                    blue += v & 255;
                }
                int n = 2 * r + 1;
                out[start + i * step] = 0xFF000000 | (red / n << 16) | (green / n << 8) | (blue / n);
            }
        }
    }

    private static final class Glass extends LinearLayout {
        private final Paint picture = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        private final Paint tint = new Paint(Paint.ANTI_ALIAS_FLAG), edge = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final BitmapShader shader;
        private final Matrix matrix = new Matrix();
        private final float radius;
        private int litHeight;

        Glass(Context c, Bitmap glass) {
            super(c);
            setWillNotDraw(false);
            shader = new BitmapShader(glass, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
            picture.setShader(shader);
            tint.setColor(0xF7222326);
            edge.setStyle(Paint.Style.STROKE);
            edge.setStrokeWidth(2);
            edge.setColor(Color.WHITE);
            radius = Ui.dp(c, 18);
            setOutlineProvider(new android.view.ViewOutlineProvider() {
                @Override
                public void getOutline(View v, android.graphics.Outline o) {
                    o.setRoundRect(0, 0, v.getWidth(), v.getHeight(), radius);
                }
            });
        }

        @Override
        protected void onDraw(Canvas c) {
            RectF r = new RectF(0, 0, getWidth(), getHeight());
            matrix.setScale(SHRINK, SHRINK);
            matrix.postTranslate(-getLeft(), -getTop());
            shader.setLocalMatrix(matrix);
            c.drawRoundRect(r, radius, radius, picture);
            c.drawRoundRect(r, radius, radius, tint);
            r.inset(1, 1);
            // Light catches the top edge and fades away down the sides.
            if (litHeight != getHeight()) {
                litHeight = getHeight();
                edge.setShader(new android.graphics.LinearGradient(0, 0, 0, litHeight, 0x55FFFFFF, 0x10FFFFFF,
                        Shader.TileMode.CLAMP));
            }
            c.drawRoundRect(r, radius, radius, edge);
        }
    }
}
