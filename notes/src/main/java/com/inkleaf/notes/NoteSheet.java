package com.inkleaf.notes;

import android.app.Activity;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;

/** The card a new notebook is set up on: name, cover, paper and template. */
final class NoteSheet {
    interface Made { void with(String name, Book book); }

    static void show(Activity a, Made made) {
        a.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING);
        boolean wide = a.getResources().getDisplayMetrics().widthPixels
                > a.getResources().getDisplayMetrics().heightPixels;
        Popover p = Popover.show(a, null, wide ? 680 : 420);
        FrameLayout.LayoutParams where = (FrameLayout.LayoutParams) p.panel.getLayoutParams();
        where.topMargin = Ui.dp(a, 24);
        p.panel.setLayoutParams(where);
        p.panel.setPadding(Ui.dp(a, 16), Ui.dp(a, 12), Ui.dp(a, 16), Ui.dp(a, 6));

        final String[] cover = {""};
        // The paper chosen last time is offered again.
        final android.content.SharedPreferences last = a.getSharedPreferences("library", Context.MODE_PRIVATE);
        final int[] paper = {last.getInt("paper", Templates.WHITE)}, colour = {0};
        final String[] pattern = {""}, template = {last.getString("template", "ruled")};

        p.panel.addView(Ui.text(a, "New notebook", 19, Ui.TEXT, true));
        LinearLayout body = new LinearLayout(a);
        body.setOrientation(wide ? LinearLayout.HORIZONTAL : LinearLayout.VERTICAL);
        LinearLayout left = new LinearLayout(a);
        left.setOrientation(LinearLayout.VERTICAL);
        left.setGravity(Gravity.CENTER_HORIZONTAL);

        EditText name = Dialogs.field(a, "");
        name.setHint("Untitled");
        LinearLayout.LayoutParams gap = new LinearLayout.LayoutParams(-1, -2);
        gap.setMargins(0, Ui.dp(a, 10), 0, Ui.dp(a, 8));
        left.addView(name, gap);

        final View preview = new View(a) {
            private final Templates templates = new Templates();

            @Override
            protected void onDraw(Canvas c) {
                Path round = new Path();
                round.addRoundRect(new RectF(0, 0, getWidth(), getHeight()), Ui.dp(a, 10), Ui.dp(a, 10),
                        Path.Direction.CW);
                c.clipPath(round);
                if (!cover[0].isEmpty()) {
                    Templates.cover(c, cover[0], getWidth(), getHeight());
                    return;
                }
                c.drawColor(paper[0]);
                c.scale(getWidth() / (float) Book.PAGE_W, getHeight() / (float) Book.PAGE_H);
                for (int pass = 0; pass < 2; pass++) {
                    templates.draw(c, template[0], paper[0], 0);
                    c.translate(1.6f, 2.4f);
                }
            }
        };
        left.addView(preview, new LinearLayout.LayoutParams(Ui.dp(a, 140), Ui.dp(a, 190)));

        LinearLayout patterns = new LinearLayout(a), colours = new LinearLayout(a);
        final Runnable[] choices = new Runnable[1];
        choices[0] = () -> {
            cover[0] = pattern[0].isEmpty() ? "" : pattern[0] + ":" + colour[0];
            preview.invalidate();
            patterns.removeAllViews();
            for (int i = -1; i < Templates.COVERS.length; i++) {
                final String kind = i < 0 ? "" : Templates.COVERS[i];
                View tile = tile(a, kind, colour[0], kind.equals(pattern[0]));
                tile.setOnClickListener(v -> {
                    pattern[0] = kind;
                    choices[0].run();
                });
                patterns.addView(tile, new LinearLayout.LayoutParams(Ui.dp(a, 40), Ui.dp(a, 52)));
            }
            colours.removeAllViews();
            for (int i = 0; i < Templates.COVER_COLORS.length; i++) {
                final int at = i;
                Widgets.Swatch s = new Widgets.Swatch(a, Templates.COVER_COLORS[i][0], i == colour[0]);
                s.setOnClickListener(v -> {
                    colour[0] = at;
                    if (pattern[0].isEmpty()) pattern[0] = "plain";
                    choices[0].run();
                });
                colours.addView(s, new LinearLayout.LayoutParams(0, Ui.dp(a, 32), 1));
            }
        };
        choices[0].run();
        left.addView(Ui.text(a, "Cover", 12, Ui.DIM, false));
        HorizontalScrollView strip = new HorizontalScrollView(a);
        strip.setHorizontalScrollBarEnabled(false);
        strip.addView(patterns);
        left.addView(strip, new LinearLayout.LayoutParams(-1, -2));
        left.addView(colours, new LinearLayout.LayoutParams(-1, -2));

        PaperChooser chooser = new PaperChooser(a, paper[0], template[0], new PaperChooser.Picked() {
            @Override
            public void paper(int color) {
                paper[0] = color;
                preview.invalidate();
            }

            @Override
            public void template(String id) {
                template[0] = id;
                preview.invalidate();
            }
        });
        if (wide) {
            body.addView(left, new LinearLayout.LayoutParams(Ui.dp(a, 250), -2));
            LinearLayout.LayoutParams right = new LinearLayout.LayoutParams(0, -2, 1);
            right.setMargins(Ui.dp(a, 18), Ui.dp(a, 10), 0, 0);
            body.addView(chooser, right);
            p.panel.addView(body);
        } else {
            body.addView(left);
            body.addView(chooser);
            ScrollView scroll = new ScrollView(a);
            scroll.addView(body);
            p.panel.addView(scroll, new LinearLayout.LayoutParams(-1,
                    a.getResources().getDisplayMetrics().heightPixels - Ui.dp(a, 200)));
        }

        LinearLayout buttons = new LinearLayout(a);
        buttons.setGravity(Gravity.END);
        buttons.addView(Dialogs.button(a, "Cancel", Ui.DIM, p::close));
        buttons.addView(Dialogs.button(a, "Create", Ui.BLUE, () -> {
            String typed = name.getText().toString().trim();
            p.close();
            Book book = Book.blank(Book.BEFORE);
            book.template = template[0];
            book.paper = paper[0];
            book.cover = cover[0];
            last.edit().putInt("paper", paper[0]).putString("template", template[0]).apply();
            made.with(typed.isEmpty() ? "Untitled" : typed, book);
        }));
        p.panel.addView(buttons);
    }

    private static View tile(Context c, String kind, int colour, boolean chosen) {
        return new View(c) {
            private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

            @Override
            protected void onDraw(Canvas canvas) {
                float in = Ui.dp(getContext(), 4), w = getWidth() - 2 * in, h = getHeight() - 2 * in;
                canvas.save();
                canvas.translate(in, in);
                canvas.clipRect(0, 0, w, h);
                if (kind.isEmpty()) {
                    // No cover: the first page shows instead.
                    canvas.drawColor(0xFFFFFFFF);
                    paint.setColor(0xFFC9CFDA);
                    paint.setStrokeWidth(2);
                    for (float y = h / 5; y < h; y += h / 6) canvas.drawLine(0, y, w, y, paint);
                } else {
                    Templates.cover(canvas, kind + ":" + colour, w, h);
                }
                canvas.restore();
                if (chosen) {
                    paint.setStyle(Paint.Style.STROKE);
                    paint.setStrokeWidth(Ui.dp(getContext(), 2));
                    paint.setColor(Ui.BLUE);
                    canvas.drawRoundRect(1, 1, getWidth() - 1, getHeight() - 1, in * 1.5f, in * 1.5f, paint);
                    paint.setStyle(Paint.Style.FILL);
                }
            }
        };
    }
}
