package com.inkleaf.notes;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.graphics.SweepGradient;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

/** The controls in the pen and eraser menus, drawn by hand to match the rest. */
final class Widgets {
    interface Changed { void to(float value); }

    /** A rounded track with a white knob. Values run from 0 to 1. */
    static final class Slider extends View {
        private final Paint track = new Paint(Paint.ANTI_ALIAS_FLAG), knob = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Changed changed;
        private int[] colors = {Ui.BLUE, Ui.BLUE};
        private float value;
        /** When set, the whole track shows the gradient, not just the part left of the knob. */
        boolean full;
        /** Run when the finger lifts, for work such as saving that need not happen on every move. */
        Runnable released;
        private LinearGradient shade;
        /** A track that widens to the right, for sizes. */
        boolean wedge;
        /** A thick track fading from clear to this colour, for opacity. 0 when not that kind. */
        int fade;

        Slider(Context c, float value, Changed changed) {
            super(c);
            this.value = value;
            this.changed = changed;
            knob.setShadowLayer(Ui.dp(c, 4), 0, Ui.dp(c, 1), 0x66000000);
            knob.setColor(Color.WHITE);
        }

        void colors(int from, int to) {
            colors = new int[]{from, to};
            shade = null;
            invalidate();
        }

        void set(float v) {
            value = v;
            invalidate();
        }

        @Override
        protected void onSizeChanged(int w, int h, int oldW, int oldH) {
            shade = null;
        }

        @Override
        protected void onDraw(Canvas c) {
            float r = Ui.dp(getContext(), 11), y = getHeight() / 2f, h = Ui.dp(getContext(), 3);
            float left = r + 2, right = getWidth() - r - 2, x = left + value * (right - left);
            if (wedge) {
                float thin = Ui.dp(getContext(), 2.5f), thick = Ui.dp(getContext(), 10);
                Path p = new Path();
                p.moveTo(left, y - thin);
                p.lineTo(right, y - thick);
                p.arcTo(right - thick, y - thick, right + thick, y + thick, -90, 180, false);
                p.lineTo(left, y + thin);
                p.arcTo(left - thin, y - thin, left + thin, y + thin, 90, 180, false);
                p.close();
                track.setShader(null);
                track.setColor(0xFF55565D);
                c.drawPath(p, track);
                c.drawCircle(x, y, r, knob);
                return;
            }
            if (fade != 0) {
                float t = Ui.dp(getContext(), 10);
                Path pill = new Path();
                pill.addRoundRect(left - t, y - t, right + t, y + t, t, t, Path.Direction.CW);
                c.save();
                c.clipPath(pill);
                track.setShader(null);
                float cell = t / 2;
                for (int row = 0; row < 4; row++) {
                    for (int col = 0; col * cell < right + t; col++) {
                        track.setColor((row + col) % 2 == 0 ? 0xFF4A4B50 : 0xFF333438);
                        c.drawRect(left - t + col * cell, y - t + row * cell, left - t + (col + 1) * cell,
                                y - t + (row + 1) * cell, track);
                    }
                }
                track.setColor(Color.WHITE);
                track.setShader(new LinearGradient(left, 0, right, 0, fade & 0xFFFFFF, 0xFF000000 | fade,
                        Shader.TileMode.CLAMP));
                c.drawRect(left - t, y - t, right + t, y + t, track);
                c.restore();
                c.drawCircle(x, y, r, knob);
                return;
            }
            track.setShader(null);
            track.setColor(0x24FFFFFF);
            c.drawRoundRect(left - h, y - h, right + h, y + h, h, h, track);
            track.setColor(Color.WHITE);
            if (shade == null) shade = new LinearGradient(left, 0, right, 0, colors[0], colors[1], Shader.TileMode.CLAMP);
            track.setShader(shade);
            c.drawRoundRect(left - h, y - h, (full ? right : x) + h, y + h, h, h, track);
            c.drawCircle(x, y, r, knob);
        }

        @Override
        public boolean onTouchEvent(MotionEvent e) {
            float r = Ui.dp(getContext(), 11) + 2;
            value = Math.max(0, Math.min(1, (e.getX() - r) / Math.max(1, getWidth() - 2 * r)));
            getParent().requestDisallowInterceptTouchEvent(true);
            invalidate();
            changed.to(value);
            if (e.getActionMasked() == MotionEvent.ACTION_UP && released != null) released.run();
            return true;
        }
    }

    /** A wavy sample stroke in the chosen ink, or a circle the size of the eraser. */
    static final class Sample extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG), back = new Paint(Paint.ANTI_ALIAS_FLAG);
        private float width = 4, scale = 1;
        private boolean circle;
        private Brush brush;
        private Stroke ink;

        Sample(Context c) {
            super(c);
            paint.setStrokeCap(Paint.Cap.ROUND);
            back.setColor(Color.WHITE); // Ink is judged on paper, not on the dark panel.
        }

        /** Shows a sample line drawn with this ink; {@code scale} is screen pixels per page unit. */
        void stroke(Stroke ink, float scale) {
            this.ink = ink;
            this.scale = scale;
            if (brush == null) brush = new Brush();
            circle = false;
            invalidate();
        }

        void circle(float radius) {
            width = radius;
            circle = true;
            invalidate();
        }

        @Override
        protected void onDraw(Canvas c) {
            float corner = Ui.dp(getContext(), 12), w = getWidth(), h = getHeight();
            c.drawRoundRect(0, 0, w, h, corner, corner, back);
            if (circle) {
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(2);
                paint.setColor(0xFF777780);
                c.drawCircle(w / 2, h / 2, Math.min(width, h / 2 - 3), paint);
                return;
            }
            if (ink == null) return;
            // One wave in page units, drawn quickly at the ends and slowly in the middle, as this pen
            // reports it: with no pressure to speak of.
            Stroke wave = ink.like();
            float left = w * 0.12f, span = w * 0.76f;
            for (int i = 0; i <= 160; i++) {
                float u = i / 160f, t = u - (float) Math.sin(2 * Math.PI * u) / 9;
                float y = h / 2 - (float) Math.sin(t * 2 * Math.PI) * h * 0.24f;
                wave.add((left + span * t) / scale, y / scale, 0.15f);
            }
            c.save();
            c.clipRect(0, 0, w, h);
            c.scale(scale, scale);
            brush.stroke(c, wave);
            c.restore();
        }
    }

    /** Hue around the circle, strength outwards from white in the middle. */
    static final class Wheel extends View {
        private final Paint hue = new Paint(Paint.ANTI_ALIAS_FLAG), wash = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG), dot = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final float[] hsv = new float[3];
        private final Changed changed;

        Wheel(Context c, int color, Changed changed) {
            super(c);
            this.changed = changed;
            Color.colorToHSV(color, hsv);
            ring.setStyle(Paint.Style.STROKE);
            ring.setStrokeWidth(Ui.dp(c, 3));
            ring.setColor(Color.WHITE);
        }

        float brightness() {
            return hsv[2];
        }

        int color() {
            return Color.HSVToColor(hsv);
        }

        void brightness(float v) {
            hsv[2] = v;
            invalidate();
            changed.to(v);
        }

        private float radius() {
            return Math.min(getWidth(), getHeight()) / 2f - Ui.dp(getContext(), 10);
        }

        @Override
        protected void onSizeChanged(int w, int h, int oldW, int oldH) {
            if (w <= 0 || h <= 0) return;
            hue.setShader(new SweepGradient(w / 2f, h / 2f, new int[]{Color.RED, Color.YELLOW, Color.GREEN,
                    Color.CYAN, Color.BLUE, Color.MAGENTA, Color.RED}, null));
            wash.setShader(new RadialGradient(w / 2f, h / 2f, Math.max(1, radius()), Color.WHITE, 0x00FFFFFF,
                    Shader.TileMode.CLAMP));
        }

        @Override
        protected void onDraw(Canvas c) {
            float x = getWidth() / 2f, y = getHeight() / 2f, r = radius();
            c.drawCircle(x, y, r, hue);
            c.drawCircle(x, y, r, wash);
            double a = Math.toRadians(hsv[0]);
            float px = x + (float) Math.cos(a) * hsv[1] * r, py = y + (float) Math.sin(a) * hsv[1] * r;
            dot.setColor(color());
            c.drawCircle(px, py, Ui.dp(getContext(), 9), dot);
            c.drawCircle(px, py, Ui.dp(getContext(), 9), ring);
        }

        @Override
        public boolean onTouchEvent(MotionEvent e) {
            float dx = e.getX() - getWidth() / 2f, dy = e.getY() - getHeight() / 2f;
            hsv[0] = (float) ((Math.toDegrees(Math.atan2(dy, dx)) + 360) % 360);
            hsv[1] = Math.min(1, (float) Math.hypot(dx, dy) / Math.max(1, radius()));
            // Picking a colour while it is black should not leave it black.
            if (hsv[2] < 0.25f) hsv[2] = 0.8f;
            getParent().requestDisallowInterceptTouchEvent(true);
            invalidate();
            changed.to(hsv[2]);
            return true;
        }
    }

    /** A colour choice: a filled dot, ringed when chosen. With no colour it shows a rainbow (the wheel). */
    static final class Swatch extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Integer color;
        private final boolean chosen;
        private SweepGradient rainbow;

        Swatch(Context c, Integer color, boolean chosen) {
            super(c);
            this.color = color;
            this.chosen = chosen;
            Ui.pressable(this);
            setClickable(true);
        }

        @Override
        protected void onDraw(Canvas c) {
            float x = getWidth() / 2f, y = getHeight() / 2f, r = Ui.dp(getContext(), 13);
            paint.setStyle(Paint.Style.FILL);
            if (color == null && rainbow == null) {
                rainbow = new SweepGradient(x, y, new int[]{0xFFFF5F6D, 0xFFFFC371, 0xFF56E39F, 0xFF4FC3F7,
                        0xFF8E7CFF, 0xFFFF5F6D}, null);
            }
            paint.setShader(rainbow);
            paint.setColor(color != null ? color : Color.WHITE);
            r = Ui.dp(getContext(), chosen ? 14 : 12);
            c.drawCircle(x, y, r, paint);
            paint.setShader(null);
            // The chosen colour is a ring; the wheel keeps a dark centre.
            if (chosen || color == null) {
                paint.setColor(0xFF222326);
                c.drawCircle(x, y, r * 0.52f, paint);
            }
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(Ui.dp(getContext(), 1));
            paint.setColor(0x44FFFFFF);
            c.drawCircle(x, y, r, paint);
        }
    }

    /** One of the quick choices on the toolbar: a line of some thickness, a colour, or an eraser size. */
    static final class Preset extends View {
        static final int LINE = 0, BAR = 1, COLOR = 2, SIZE = 3, DOT = 4, TRAIL = 5;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final int type, color;
        private final float amount;
        private final boolean chosen;

        /** {@code amount} is the tool's weight, or the eraser's radius for {@code SIZE}. */
        Preset(Context c, int type, int color, float amount, boolean chosen) {
            super(c);
            this.type = type;
            this.color = color;
            this.amount = amount;
            this.chosen = chosen;
            setClickable(true);
            Ui.pressable(this);
        }

        @Override
        protected void onDraw(Canvas c) {
            float d = Ui.dp(getContext(), 1), x = getWidth() / 2f, y = getHeight() / 2f;
            paint.setStyle(Paint.Style.FILL);
            if (chosen && type != COLOR) {
                paint.setColor(Ui.CHOSEN);
                c.drawCircle(x, y, 16 * d, paint);
            }
            if (type == COLOR) {
                float r = (chosen ? 13 : 11) * d;
                paint.setColor(0xFF000000 | color);
                c.drawCircle(x, y, r, paint);
                if (chosen) {
                    paint.setColor(Ui.TOOLBAR);
                    c.drawCircle(x, y, r * 0.5f, paint);
                }
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(d);
                paint.setColor(0x55FFFFFF);
                c.drawCircle(x, y, r, paint);
                return;
            }
            if (type == SIZE) {
                paint.setColor(0xFF8B8D93);
                c.drawCircle(x, y, Math.min(13 * d, amount * 0.34f * d), paint);
                return;
            }
            if (type == DOT) {
                paint.setColor(0x33FFFFFF);
                c.drawCircle(x, y, 7 * d, paint);
                paint.setColor(Ui.TEXT);
                c.drawCircle(x, y, 3.6f * d, paint);
                return;
            }
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setColor(Ui.TEXT);
            if (type == TRAIL) {
                // A streak that thickens and brightens towards its head.
                for (int i = 0; i < 12; i++) {
                    float t = i / 11f;
                    paint.setAlpha(Math.round(40 + 215 * t));
                    paint.setStrokeWidth((1 + 4 * t) * d);
                    float x0 = x + (-9 + 1.5f * i) * d, x1 = x0 + 1.5f * d;
                    c.drawLine(x0, y + (3.5f - 7 * t * t) * d, x1, y + (3.5f - 7 * (t + 0.09f) * (t + 0.09f)) * d, paint);
                }
                return;
            }
            paint.setStrokeWidth((type == BAR ? 1 + amount * 4.5f : 0.3f + amount * 1.7f) * d);
            c.drawLine(x - 9 * d, y, x + 9 * d, y, paint);
        }
    }

    /** An on/off switch whose knob slides across. */
    static final class Toggle extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private boolean on;
        private float at;
        private LinearGradient lit;

        Toggle(Context c, boolean on, Changed changed) {
            super(c);
            this.on = on;
            at = on ? 1 : 0;
            setOnClickListener(v -> {
                this.on = !this.on;
                android.animation.ValueAnimator a = android.animation.ValueAnimator.ofFloat(at, this.on ? 1 : 0);
                a.setDuration(360);
                a.setInterpolator(Ui.SPRING);
                a.addUpdateListener(u -> {
                    at = (float) u.getAnimatedValue();
                    invalidate();
                });
                a.start();
                changed.to(this.on ? 1 : 0);
            });
        }

        @Override
        protected void onDraw(Canvas c) {
            float h = getHeight(), w = getWidth(), r = h / 2;
            paint.setShader(null);
            paint.setColor(0x33FFFFFF);
            c.drawRoundRect(0, 0, w, h, r, r, paint);
            paint.setColor(Color.WHITE);
            if (lit == null) lit = new LinearGradient(0, 0, w, 0, Ui.BLUE, Ui.BLUE, Shader.TileMode.CLAMP);
            paint.setShader(lit);
            paint.setAlpha(Math.round(255 * Math.max(0, Math.min(1, at))));
            c.drawRoundRect(0, 0, w, h, r, r, paint);
            paint.setShader(null);
            paint.setAlpha(255);
            paint.setColor(Color.WHITE);
            c.drawCircle(r + at * (w - h), r, r - Ui.dp(getContext(), 2), paint);
        }
    }

    /** Two or more choices side by side, the chosen one raised. */
    static LinearLayout segments(Context c, String[] names, int chosen, Changed picked) {
        LinearLayout row = new LinearLayout(c);
        row.setBackground(Ui.round(0x33000000, Ui.dp(c, 14)));
        int pad = Ui.dp(c, 3);
        row.setPadding(pad, pad, pad, pad);
        TextView[] items = new TextView[names.length];
        for (int i = 0; i < names.length; i++) {
            TextView t = Ui.text(c, names[i], 14, i == chosen ? Ui.TEXT : Ui.DIM, true);
            t.setGravity(Gravity.CENTER);
            t.setBackground(i == chosen ? Ui.round(0x2EFFFFFF, Ui.dp(c, 11)) : null);
            final int index = i;
            t.setOnClickListener(v -> {
                for (int k = 0; k < items.length; k++) {
                    items[k].setTextColor(k == index ? Ui.TEXT : Ui.DIM);
                    items[k].setBackground(k == index ? Ui.round(0x2EFFFFFF, Ui.dp(c, 11)) : null);
                }
                picked.to(index);
            });
            Ui.pressable(t);
            items[i] = t;
            row.addView(t, new LinearLayout.LayoutParams(0, Ui.dp(c, 36), 1));
        }
        return row;
    }
}
