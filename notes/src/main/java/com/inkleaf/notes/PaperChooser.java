package com.inkleaf.notes;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Paper colour and template, shown as little pages. Used for a new notebook and to change one. */
final class PaperChooser extends LinearLayout {
    interface Picked {
        void paper(int color);
        void template(String id);
    }

    private static final int[] PAPERS = {Templates.WHITE, Templates.CREAM, Templates.BEIGE, Templates.NIGHT};
    private final Picked picked;
    private int paper;
    private String template;
    private int group;

    PaperChooser(Context c, int paper, String template, Picked picked) {
        super(c);
        setOrientation(VERTICAL);
        this.paper = paper;
        this.template = template;
        this.picked = picked;
        for (int g = 0; g < Templates.IDS.length; g++) {
            for (String id : Templates.IDS[g]) if (id.equals(template)) group = g;
        }
        show();
    }

    private int dp(float v) {
        return Ui.dp(getContext(), v);
    }

    private void show() {
        removeAllViews();
        Context c = getContext();
        LinearLayout colours = new LinearLayout(c);
        colours.setGravity(Gravity.CENTER_VERTICAL);
        colours.addView(Ui.text(c, "Paper", 14, Ui.DIM, false), new LayoutParams(0, -2, 1));
        boolean own = true;
        for (final int color : PAPERS) {
            Widgets.Swatch s = new Widgets.Swatch(c, color, color == paper);
            if (color == paper) own = false;
            s.setOnClickListener(v -> setPaper(color));
            colours.addView(s, new LayoutParams(dp(40), dp(40)));
        }
        Widgets.Swatch wheel = new Widgets.Swatch(c, null, own);
        wheel.setOnClickListener(v -> wheel());
        colours.addView(wheel, new LayoutParams(dp(40), dp(40)));
        addView(colours);

        LinearLayout tabs = new LinearLayout(c);
        for (int g = 0; g < Templates.GROUPS.length; g++) {
            final int at = g;
            TextView t = Ui.text(c, Templates.GROUPS[g], 14, g == group ? Ui.TEXT : Ui.DIM, g == group);
            t.setGravity(Gravity.CENTER);
            if (g == group) t.setBackground(Ui.round(0x22FFFFFF, dp(14)));
            t.setOnClickListener(v -> {
                group = at;
                show();
            });
            Ui.pressable(t);
            tabs.addView(t, new LayoutParams(0, dp(30), 1));
        }
        LayoutParams gap = new LayoutParams(-1, -2);
        gap.setMargins(0, dp(4), 0, dp(4));
        addView(tabs, gap);

        LinearLayout row = null;
        for (int i = 0; i < 8; i++) { // Always two rows, so the card keeps its size between tabs.
            if (i % 4 == 0) {
                row = new LinearLayout(c);
                addView(row);
            }
            LinearLayout cell = new LinearLayout(c);
            cell.setOrientation(VERTICAL);
            cell.setGravity(Gravity.CENTER_HORIZONTAL);
            if (i < Templates.IDS[group].length) {
                final String id = Templates.IDS[group][i];
                cell.addView(new Thumb(c, id, paper, id.equals(template)), new LayoutParams(dp(66), dp(98)));
                TextView name = Ui.text(c, Templates.NAMES[group][i], 10, id.equals(template) ? Ui.TEXT : Ui.DIM, false);
                name.setGravity(Gravity.CENTER);
                name.setSingleLine(true);
                cell.addView(name, new LayoutParams(-1, dp(18)));
                cell.setOnClickListener(v -> {
                    template = id;
                    picked.template(id);
                    show();
                });
                Ui.pressable(cell);
            }
            row.addView(cell, new LayoutParams(0, dp(122), 1));
        }
    }

    private void setPaper(int color) {
        paper = color;
        picked.paper(color);
        show();
    }

    private void wheel() {
        removeAllViews();
        Context c = getContext();
        TextView back = Ui.text(c, "‹  Paper colour", 15, Ui.TEXT, true);
        back.setPadding(0, 0, 0, dp(8));
        Ui.pressable(back);
        addView(back);
        final Widgets.Wheel[] wheel = new Widgets.Wheel[1];
        final Widgets.Slider[] light = new Widgets.Slider[1];
        final int[] now = {paper};
        wheel[0] = new Widgets.Wheel(c, paper, v -> {
            now[0] = 0xFF000000 | wheel[0].color();
            light[0].set(wheel[0].brightness());
        });
        light[0] = new Widgets.Slider(c, wheel[0].brightness(), v -> wheel[0].brightness(v));
        light[0].full = true;
        light[0].colors(Color.BLACK, Color.WHITE);
        addView(wheel[0], new LayoutParams(-1, dp(196)));
        addView(light[0], new LayoutParams(-1, dp(40)));
        TextView use = Ui.text(c, "Use this colour", 15, Ui.BLUE, true);
        use.setGravity(Gravity.CENTER);
        Ui.pressable(use);
        addView(use, new LayoutParams(-1, dp(44)));
        back.setOnClickListener(v -> show());
        use.setOnClickListener(v -> setPaper(now[0]));
    }

    /** A template drawn small. */
    private static final class Thumb extends View {
        private final String id;
        private final int paper;
        private final boolean chosen;
        private final Templates templates = new Templates();
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

        Thumb(Context c, String id, int paper, boolean chosen) {
            super(c);
            this.id = id;
            this.paper = paper;
            this.chosen = chosen;
        }

        @Override
        protected void onDraw(Canvas c) {
            float inset = Ui.dp(getContext(), 3);
            RectF page = new RectF(inset, inset, getWidth() - inset, getHeight() - inset);
            c.save();
            c.clipRect(page);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(paper);
            c.drawRect(page, paint);
            c.translate(page.left, page.top);
            c.scale(page.width() / Book.PAGE_W, page.height() / Book.PAGE_H);
            // Lines would vanish at this size; a heavier hand keeps them visible.
            for (int pass = 0; pass < 3; pass++) {
                templates.draw(c, id, paper, 0);
                c.translate(1.6f, 2.6f);
            }
            c.restore();
            if (chosen) {
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(Ui.dp(getContext(), 2));
                paint.setColor(Ui.BLUE);
                c.drawRoundRect(1, 1, getWidth() - 1, getHeight() - 1, inset * 2, inset * 2, paint);
            }
        }
    }
}
