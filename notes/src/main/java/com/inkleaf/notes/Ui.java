package com.inkleaf.notes;

import android.animation.TimeInterpolator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.view.MotionEvent;
import android.view.View;
import android.widget.TextView;

/** The dark look: colours, shapes, motion and the app's own icons. */
final class Ui {
    /**
     * Test hook for debug builds: turns this app sideways from inside, so a test never has to change
     * the tablet's rotation setting. "turnBackMs" turns it upright again after that long.
     */
    static void testTurn(android.app.Activity activity) {
        if ((activity.getApplicationInfo().flags & android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) == 0
                || !activity.getIntent().getBooleanExtra("landscape", false)) return;
        activity.setRequestedOrientation(android.content.pm.ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE);
        int back = activity.getIntent().getIntExtra("turnBackMs", 0);
        if (back > 0) {
            activity.getWindow().getDecorView().postDelayed(() -> activity.setRequestedOrientation(
                    android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT), back);
        }
    }

    static final int BACKGROUND = 0xFF0B0C11, SURFACE = 0xFF14151D, RAISED = 0xFF262834;
    static final int TEXT = 0xFFF3F4F8, DIM = 0xFF8B8D9B, DANGER = 0xFFFF7A72;
    /** The accent runs from periwinkle to aqua. */
    static final int ACCENT = 0xFF317AF7; // The one blue: the same as BLUE.
    static final int HAIRLINE = 0x1FFFFFFF;
    /** The notebook's toolbar and menus are plain neutral greys, with blue for what is chosen. */
    static final int TOOLBAR = 0xFF222326, BLUE = 0xFF317AF7, CHOSEN = 0xFF26467E;

    static GradientDrawable accent(float radius) {
        return round(BLUE, radius);
    }

    /** A faint pane of glass: barely lighter than what is behind, with a fine edge. */
    static GradientDrawable pane(Context c, float radius) {
        GradientDrawable d = round(0x0FFFFFFF, radius);
        d.setStroke(Math.max(1, dp(c, 0.7f)), 0x17FFFFFF);
        return d;
    }

    /** The toolbar strip: a soft vertical fade with a hairline under it. */
    static Drawable bar(Context c) {
        GradientDrawable fill = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{0xFF1C1E2A, SURFACE});
        android.graphics.drawable.LayerDrawable layers = new android.graphics.drawable.LayerDrawable(
                new Drawable[]{round(HAIRLINE, 0), fill});
        layers.setLayerInset(1, 0, 0, 0, Math.max(1, dp(c, 0.7f)));
        return layers;
    }

    /** Inkleaf's own mark: a leaf with its rib. */
    static final class Mark extends Drawable {
        private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG), rib = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final int size;

        Mark(Context c, float sizeDp) {
            size = dp(c, sizeDp);
            fill.setColor(BLUE);
            rib.setStyle(Paint.Style.STROKE);
            rib.setStrokeWidth(1.6f);
            rib.setStrokeCap(Paint.Cap.ROUND);
            rib.setColor(0xFF000000);
            setBounds(0, 0, size, size);
        }

        @Override
        public void draw(Canvas c) {
            c.save();
            c.translate(getBounds().left, getBounds().top);
            c.scale(getBounds().width() / 24f, getBounds().height() / 24f);
            Path leaf = new Path();
            leaf.moveTo(3, 21);
            leaf.cubicTo(2, 10, 9, 2.5f, 22, 2);
            leaf.cubicTo(21.5f, 15, 14, 22, 3, 21);
            c.drawPath(leaf, fill);
            c.drawLine(3, 21, 15, 9, rib);
            c.restore();
        }

        @Override public void setAlpha(int alpha) { fill.setAlpha(alpha); rib.setAlpha(alpha); }
        @Override public void setColorFilter(android.graphics.ColorFilter f) { fill.setColorFilter(f); }
        @Override public int getOpacity() { return android.graphics.PixelFormat.TRANSLUCENT; }
        @Override public int getIntrinsicWidth() { return size; }
        @Override public int getIntrinsicHeight() { return size; }
    }

    /** A lightly damped spring: overshoots by a hair, then settles. */
    static final TimeInterpolator SPRING = t -> (float) (1 - Math.exp(-7.5 * t) * Math.cos(7 * t));

    static int dp(Context c, float v) {
        return Math.round(v * c.getResources().getDisplayMetrics().density);
    }

    static GradientDrawable round(int color, float radius) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(radius);
        return d;
    }

    static TextView text(Context c, String s, float sp, int color, boolean bold) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        return t;
    }

    /** Sinks a little under a finger and springs back, without getting in the way of clicks. */
    static void pressable(View v) {
        v.setOnTouchListener((view, e) -> {
            int a = e.getActionMasked();
            if (a == MotionEvent.ACTION_DOWN) {
                view.animate().scaleX(0.94f).scaleY(0.94f).setDuration(90).setInterpolator(null).start();
            } else if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) {
                view.animate().scaleX(1).scaleY(1).setDuration(420).setInterpolator(SPRING).start();
            }
            return false;
        });
    }

    enum Icon { BACK, UNDO, REDO, PEN, PENCIL, HIGHLIGHTER, TAPE, ERASER, LASER, LASSO, SHAPE, TIDY, TEXTBOX, IMAGE, STICKER, PAPER, PAGES, BOOKMARK, MORE, PLUS, ALL, NOTEBOOK, DOCUMENT, TRASH, STAR, FOLDER, LOCK, SPLIT, DOWNLOAD, CHECK, SETTINGS }

    /** Line icons drawn on a 24 by 24 grid, so there are no image files to ship. */
    static final class Glyph extends Drawable {
        private final Icon icon;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final int size;
        /** When set, a dot of ink colour under the icon (used by the pen). */
        int dot;
        /** Filled in, as a bookmark is once it has been placed. */
        private boolean filled;

        void setFilled(boolean on) {
            filled = on;
        }

        Glyph(Context c, Icon icon, int color, float sizeDp) {
            this.icon = icon;
            size = dp(c, sizeDp);
            paint.setColor(color);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(1.8f);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeJoin(Paint.Join.ROUND);
            setBounds(0, 0, size, size);
        }

        void tint(int color) {
            paint.setColor(color);
            invalidateSelf();
        }

        @Override
        public void draw(Canvas c) {
            c.save();
            c.translate(getBounds().left, getBounds().top);
            c.scale(getBounds().width() / 24f, getBounds().height() / 24f);
            Path p = new Path();
            switch (icon) {
                case BACK:
                    p.moveTo(15, 5); p.lineTo(8, 12); p.lineTo(15, 19);
                    break;
                case UNDO:
                case REDO:
                    if (icon == Icon.REDO) c.scale(-1, 1, 12, 12);
                    p.moveTo(9, 5); p.lineTo(4, 10); p.lineTo(9, 15);
                    p.moveTo(4, 10); p.lineTo(14, 10);
                    p.cubicTo(18, 10, 20, 12.5f, 20, 15);
                    p.cubicTo(20, 17.5f, 18, 19.5f, 15, 19.5f);
                    break;
                case PEN:
                    // A fountain nib standing on its collar.
                    p.moveTo(12, 2); p.cubicTo(13, 6, 17.5f, 10, 17.5f, 13); p.lineTo(15, 17.5f);
                    p.lineTo(9, 17.5f); p.lineTo(6.5f, 13); p.cubicTo(6.5f, 10, 11, 6, 12, 2);
                    p.moveTo(12, 3); p.lineTo(12, 10);
                    p.addCircle(12, 11.5f, 1.3f, Path.Direction.CW);
                    p.addRect(8, 19.5f, 16, 22, Path.Direction.CW);
                    break;
                case PENCIL:
                    p.moveTo(12, 2); p.lineTo(17, 10); p.lineTo(17, 22); p.lineTo(7, 22);
                    p.lineTo(7, 10); p.close();
                    p.moveTo(7, 10); p.lineTo(9.5f, 12); p.lineTo(12, 10); p.lineTo(14.5f, 12); p.lineTo(17, 10);
                    p.moveTo(10.2f, 5); p.lineTo(13.8f, 5);
                    p.moveTo(12, 14); p.lineTo(12, 22);
                    break;
                case HIGHLIGHTER:
                    p.moveTo(9, 8); p.lineTo(9, 5.5f); p.lineTo(15, 2); p.lineTo(15, 8);
                    p.moveTo(8, 8); p.lineTo(16, 8); p.lineTo(17.5f, 13.5f); p.lineTo(17.5f, 22);
                    p.lineTo(6.5f, 22); p.lineTo(6.5f, 13.5f); p.close();
                    p.moveTo(6.5f, 13.5f); p.lineTo(17.5f, 13.5f);
                    break;
                case TAPE:
                    // A strip laid at a slant, torn at both ends.
                    p.moveTo(3, 15.5f); p.lineTo(15.5f, 3); p.lineTo(16.8f, 6.2f); p.lineTo(19.4f, 6.4f);
                    p.lineTo(21, 8.5f); p.lineTo(8.5f, 21); p.lineTo(7.2f, 17.8f); p.lineTo(4.6f, 17.6f);
                    p.close();
                    break;
                case LASER:
                    // A pointer held at a slant, its beam leaving as three short sparks.
                    p.moveTo(3.5f, 17.5f); p.lineTo(13, 8); p.lineTo(16, 11); p.lineTo(6.5f, 20.5f); p.close();
                    p.moveTo(10.5f, 10.5f); p.lineTo(13.5f, 13.5f);
                    p.moveTo(17.5f, 6.5f); p.lineTo(20, 4);
                    p.moveTo(15, 4.5f); p.lineTo(15, 2);
                    p.moveTo(19.5f, 9); p.lineTo(22, 9);
                    break;
                case LASSO:
                    // A dashed loop with its tail hanging.
                    p.addArc(new RectF(3.5f, 4, 20.5f, 16), 150, 45);
                    p.addArc(new RectF(3.5f, 4, 20.5f, 16), 215, 45);
                    p.addArc(new RectF(3.5f, 4, 20.5f, 16), 280, 45);
                    p.addArc(new RectF(3.5f, 4, 20.5f, 16), 345, 45);
                    p.addArc(new RectF(3.5f, 4, 20.5f, 16), 50, 60);
                    p.moveTo(7.5f, 15); p.cubicTo(5, 17, 9, 18.5f, 7, 21.5f);
                    break;
                case SHAPE:
                    p.addCircle(9, 9, 5.5f, Path.Direction.CW);
                    p.addRect(10.5f, 10.5f, 20.5f, 20.5f, Path.Direction.CW);
                    break;
                case PAPER:
                    // A sheet with rules on it.
                    p.addRoundRect(new RectF(5, 3, 19, 21), 2, 2, Path.Direction.CW);
                    p.moveTo(8, 9); p.lineTo(16, 9); p.moveTo(8, 13); p.lineTo(16, 13);
                    p.moveTo(8, 17); p.lineTo(13, 17);
                    break;
                case PAGES:
                    p.addRoundRect(new RectF(3, 4, 21, 20), 2.5f, 2.5f, Path.Direction.CW);
                    p.moveTo(14.5f, 4); p.lineTo(14.5f, 20);
                    p.moveTo(16.5f, 8); p.lineTo(19, 8); p.moveTo(16.5f, 12); p.lineTo(19, 12);
                    break;
                case BOOKMARK:
                    p.moveTo(7, 3.5f); p.lineTo(17, 3.5f); p.lineTo(17, 20.5f); p.lineTo(12, 16);
                    p.lineTo(7, 20.5f); p.close();
                    break;
                case MORE:
                    for (int x : new int[]{5, 12, 19}) p.addCircle(x, 12, 1.2f, Path.Direction.CW);
                    break;
                case TEXTBOX:
                    p.addRoundRect(new RectF(3.5f, 3.5f, 20.5f, 20.5f), 3, 3, Path.Direction.CW);
                    p.moveTo(8, 9); p.lineTo(8, 8); p.lineTo(16, 8); p.lineTo(16, 9);
                    p.moveTo(12, 8); p.lineTo(12, 16.5f); p.moveTo(10, 16.5f); p.lineTo(14, 16.5f);
                    break;
                case IMAGE:
                    p.addRoundRect(new RectF(3, 4.5f, 21, 19.5f), 3, 3, Path.Direction.CW);
                    p.addCircle(8.5f, 9.5f, 1.6f, Path.Direction.CW);
                    p.moveTo(4.5f, 18); p.lineTo(10, 13); p.lineTo(13, 15.5f); p.lineTo(16.5f, 11); p.lineTo(20.5f, 15);
                    break;
                case STICKER:
                    // A round label with one corner curling off.
                    p.moveTo(20.5f, 12); p.cubicTo(20.5f, 0.7f, 3.5f, 0.7f, 3.5f, 12);
                    p.cubicTo(3.5f, 18, 8, 20.5f, 12, 20.5f);
                    p.cubicTo(12, 15, 15, 12, 20.5f, 12); p.lineTo(12, 20.5f);
                    break;
                case STAR:
                    for (int i = 0; i < 10; i++) {
                        double a = Math.PI * i / 5 - Math.PI / 2;
                        float r = i % 2 == 0 ? 9.2f : 4.2f;
                        float x = 12 + (float) Math.cos(a) * r, y = 12.6f + (float) Math.sin(a) * r;
                        if (i == 0) p.moveTo(x, y);
                        else p.lineTo(x, y);
                    }
                    p.close();
                    break;
                case FOLDER:
                    p.moveTo(3, 7); p.quadTo(3, 5, 5, 5); p.lineTo(9, 5); p.lineTo(11.5f, 7.5f); p.lineTo(19, 7.5f);
                    p.quadTo(21, 7.5f, 21, 9.5f); p.lineTo(21, 17); p.quadTo(21, 19, 19, 19); p.lineTo(5, 19);
                    p.quadTo(3, 19, 3, 17); p.close();
                    break;
                case SPLIT:
                    p.addRoundRect(new RectF(3.5f, 5, 20.5f, 19), 2.5f, 2.5f, Path.Direction.CW);
                    p.moveTo(12, 5); p.lineTo(12, 19);
                    break;
                case LOCK:
                    p.addRoundRect(new RectF(5, 10.5f, 19, 20.5f), 2.5f, 2.5f, Path.Direction.CW);
                    p.moveTo(8, 10.5f); p.lineTo(8, 7.5f); p.cubicTo(8, 2.2f, 16, 2.2f, 16, 7.5f); p.lineTo(16, 10.5f);
                    break;
                case ERASER:
                    p.moveTo(8.5f, 19); p.lineTo(3.5f, 14); p.lineTo(13.5f, 4);
                    p.lineTo(20.5f, 11); p.lineTo(12.5f, 19); p.close();
                    p.moveTo(8.5f, 9); p.lineTo(15.5f, 16);
                    p.moveTo(12.5f, 19); p.lineTo(20, 19);
                    break;
                case TIDY:
                    p.moveTo(4, 7); p.lineTo(13, 7);
                    p.moveTo(4, 12.5f); p.lineTo(11, 12.5f);
                    p.moveTo(4, 18); p.lineTo(16, 18);
                    p.moveTo(17.5f, 3.5f); p.quadTo(18, 8, 22, 8.5f); p.quadTo(18, 9, 17.5f, 13.5f);
                    p.quadTo(17, 9, 13, 8.5f); p.quadTo(17, 8, 17.5f, 3.5f);
                    break;
                case PLUS:
                    p.moveTo(12, 5); p.lineTo(12, 19); p.moveTo(5, 12); p.lineTo(19, 12);
                    break;
                case ALL:
                    for (int x : new int[]{4, 14}) for (int y : new int[]{4, 14}) {
                        p.addRoundRect(new RectF(x, y, x + 6, y + 6), 1.5f, 1.5f, Path.Direction.CW);
                    }
                    break;
                case NOTEBOOK:
                    p.addRoundRect(new RectF(6, 3, 20, 21), 2.5f, 2.5f, Path.Direction.CW);
                    p.moveTo(9.5f, 3); p.lineTo(9.5f, 21);
                    p.moveTo(3.5f, 8); p.lineTo(6, 8); p.moveTo(3.5f, 16); p.lineTo(6, 16);
                    break;
                case DOCUMENT:
                    p.moveTo(6, 3); p.lineTo(14, 3); p.lineTo(19, 8); p.lineTo(19, 21);
                    p.lineTo(6, 21); p.close();
                    p.moveTo(14, 3); p.lineTo(14, 8); p.lineTo(19, 8);
                    p.moveTo(9, 13); p.lineTo(16, 13); p.moveTo(9, 17); p.lineTo(16, 17);
                    break;
                case DOWNLOAD:
                    p.moveTo(12, 4); p.lineTo(12, 15);
                    p.moveTo(7.5f, 11); p.lineTo(12, 15.5f); p.lineTo(16.5f, 11);
                    p.moveTo(5, 20); p.lineTo(19, 20);
                    break;
                case SETTINGS:
                    // Three sliders: clearer at this size than a toothed wheel.
                    p.moveTo(4, 6.5f); p.lineTo(20, 6.5f);
                    p.moveTo(4, 12); p.lineTo(20, 12);
                    p.moveTo(4, 17.5f); p.lineTo(20, 17.5f);
                    p.addCircle(9, 6.5f, 2.2f, Path.Direction.CW);
                    p.addCircle(15, 12, 2.2f, Path.Direction.CW);
                    p.addCircle(8, 17.5f, 2.2f, Path.Direction.CW);
                    break;
                case CHECK:
                    p.moveTo(5, 12.5f); p.lineTo(10, 17.5f); p.lineTo(19, 7);
                    break;
                case TRASH:
                    p.moveTo(4, 7); p.lineTo(20, 7);
                    p.moveTo(9, 7); p.lineTo(9.5f, 4); p.lineTo(14.5f, 4); p.lineTo(15, 7);
                    p.moveTo(6.5f, 7); p.lineTo(7.5f, 20); p.lineTo(16.5f, 20); p.lineTo(17.5f, 7);
                    break;
            }
            if (filled) {
                Paint solid = new Paint(paint);
                solid.setStyle(Paint.Style.FILL_AND_STROKE);
                solid.setColor(0xFFE5484D);
                c.drawPath(p, solid);
            } else {
                c.drawPath(p, paint);
            }
            if (dot != 0) {
                Paint d = new Paint(Paint.ANTI_ALIAS_FLAG);
                d.setColor(Color.WHITE);
                c.drawCircle(19, 19, 4.6f, d);
                d.setColor(dot);
                c.drawCircle(19, 19, 3.6f, d);
            }
            c.restore();
        }

        @Override public void setAlpha(int alpha) { paint.setAlpha(alpha); }
        @Override public void setColorFilter(android.graphics.ColorFilter f) { paint.setColorFilter(f); }
        @Override public int getOpacity() { return android.graphics.PixelFormat.TRANSLUCENT; }
        @Override public int getIntrinsicWidth() { return size; }
        @Override public int getIntrinsicHeight() { return size; }
    }

    /** A round-cornered touch target showing an icon. */
    static final class IconButton extends View {
        final Glyph glyph;
        private boolean active;

        IconButton(Context c, Icon icon) {
            super(c);
            glyph = new Glyph(c, icon, TEXT, 24);
            setClickable(true);
            setContentDescription(icon.name().toLowerCase());
            pressable(this);
        }

        /** For the bookmark: whether the page has one. */
        void setFilled(boolean on) {
            if (glyph != null) glyph.setFilled(on);
            invalidate();
        }

        void setActive(boolean on) {
            active = on;
            android.graphics.drawable.GradientDrawable disc = null;
            if (on) {
                disc = new android.graphics.drawable.GradientDrawable();
                disc.setShape(android.graphics.drawable.GradientDrawable.OVAL);
                disc.setColor(CHOSEN);
            }
            setBackground(disc);
            invalidate();
        }

        @Override
        protected void onDraw(Canvas c) {
            int w = glyph.getIntrinsicWidth();
            glyph.setBounds((getWidth() - w) / 2, (getHeight() - w) / 2, (getWidth() + w) / 2, (getHeight() + w) / 2);
            glyph.draw(c);
        }
    }
}
