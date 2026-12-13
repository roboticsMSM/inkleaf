package com.inkleaf.notes;

import android.app.Activity;
import android.text.InputType;
import android.view.Gravity;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

/** The card a text box is typed and styled in. It sits high, clear of the keyboard. */
final class TextSheet {
    private static final int[] INKS = {0xFF111111, Stroke.NAVY, 0xFF1565C0, 0xFFC62828, 0xFF2E7D32, 0xFF7B1FA2};
    private static final int[] NOTES = {0, 0xFFFFF0A3, 0xFFCDEFC4, 0xFFFFD1E3, 0xFFCBE6FF};
    private static final float ROOM = Book.PAGE_W - 30;

    /**
     * Shows the card for a new box at (x, y), or for {@code old}. {@code note} starts a new box as a
     * sticky note.
     */
    static void show(Activity a, InkView ink, float x, float y, Stroke old, boolean note) {
        final TextBox t = old == null ? new TextBox() : TextBox.unpack(old.payload);
        final float[] at = old == null ? null : old.bounds();
        final float scale = old == null ? 1 : (at[2] - at[0]) / t.width;
        if (old == null) {
            t.width = Math.max(280, Math.min(note ? 420 : 700, ROOM - x));
            if (note) t.back = NOTES[1];
        }
        final int[] colour = {old == null ? 0xFF111111 : old.color};

        a.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING);
        Popover p = Popover.show(a, null, 600);
        FrameLayout.LayoutParams where = (FrameLayout.LayoutParams) p.panel.getLayoutParams();
        where.topMargin = Ui.dp(a, 6);
        p.panel.setLayoutParams(where);
        p.panel.setPadding(Ui.dp(a, 14), Ui.dp(a, 8), Ui.dp(a, 14), Ui.dp(a, 4));

        EditText field = Dialogs.field(a, t.text);
        field.setSingleLine(false);
        field.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
                | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        field.setImeOptions(EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        field.setSelectAllOnFocus(false);
        field.setGravity(Gravity.TOP);
        field.setLines(3);
        field.setHint("Type here");

        LinearLayout style = new LinearLayout(a);
        style.setGravity(Gravity.CENTER_VERTICAL);
        Runnable[] redraw = new Runnable[1];
        redraw[0] = () -> {
            style.removeAllViews();
            key(a, style, "B", t.bold, () -> t.bold = !t.bold, redraw[0]);
            key(a, style, "I", t.italic, () -> t.italic = !t.italic, redraw[0]);
            key(a, style, "U", t.underline, () -> t.underline = !t.underline, redraw[0]);
            key(a, style, "A−", false, () -> t.size = Math.max(18, t.size - 4), redraw[0]);
            TextView size = Ui.text(a, String.valueOf(Math.round(t.size)), 14, Ui.DIM, false);
            style.addView(size);
            key(a, style, "A+", false, () -> t.size = Math.min(120, t.size + 4), redraw[0]);
            key(a, style, t.align == 0 ? "Left" : t.align == 1 ? "Centre" : "Right", false,
                    () -> t.align = (t.align + 1) % 3, redraw[0]);
            key(a, style, t.list == 0 ? "List" : t.list == 1 ? "•" : t.list == 2 ? "1." : "a)", t.list != 0,
                    () -> t.list = (t.list + 1) % 4, redraw[0]);
            key(a, style, "⇤", false, () -> t.indent = Math.max(0, t.indent - 1), redraw[0]);
            key(a, style, "⇥", false, () -> t.indent = Math.min(5, t.indent + 1), redraw[0]);
            field.setTypeface(android.graphics.Typeface.create("sans-serif",
                    (t.bold ? android.graphics.Typeface.BOLD : 0) | (t.italic ? android.graphics.Typeface.ITALIC : 0)));
            field.setGravity(Gravity.TOP | (t.align == 1 ? Gravity.CENTER_HORIZONTAL
                    : t.align == 2 ? Gravity.END : Gravity.START));
        };
        redraw[0].run();
        p.panel.addView(style, new LinearLayout.LayoutParams(-1, Ui.dp(a, 38)));

        LinearLayout colours = new LinearLayout(a);
        colours.setGravity(Gravity.CENTER_VERTICAL);
        Runnable[] dots = new Runnable[1];
        dots[0] = () -> {
            colours.removeAllViews();
            for (final int c : INKS) {
                Widgets.Swatch s = new Widgets.Swatch(a, c, c == colour[0]);
                s.setOnClickListener(v -> {
                    colour[0] = c;
                    dots[0].run();
                });
                colours.addView(s, new LinearLayout.LayoutParams(Ui.dp(a, 34), Ui.dp(a, 36)));
            }
            colours.addView(Ui.text(a, "   Note ", 13, Ui.DIM, false));
            for (final int c : NOTES) {
                Widgets.Swatch s = new Widgets.Swatch(a, c == 0 ? 0xFF3A3B40 : c, c == t.back);
                s.setOnClickListener(v -> {
                    t.back = c;
                    dots[0].run();
                });
                colours.addView(s, new LinearLayout.LayoutParams(Ui.dp(a, 34), Ui.dp(a, 36)));
            }
        };
        dots[0].run();
        p.panel.addView(colours, new LinearLayout.LayoutParams(-1, Ui.dp(a, 38)));
        p.panel.addView(field, new LinearLayout.LayoutParams(-1, -2));

        final boolean[] dropped = {false};
        LinearLayout buttons = new LinearLayout(a);
        buttons.setGravity(Gravity.END);
        if (old != null) {
            buttons.addView(Dialogs.button(a, "Delete", Ui.DANGER, () -> {
                dropped[0] = true;
                p.close();
                ink.change(old, null);
            }));
            buttons.addView(new android.view.View(a), new LinearLayout.LayoutParams(0, 1, 1));
        }
        buttons.addView(Dialogs.button(a, "Cancel", Ui.DIM, () -> {
            dropped[0] = true;
            p.close();
        }));
        buttons.addView(Dialogs.button(a, "Done", Ui.BLUE, p::close));
        p.panel.addView(buttons);

        // Closing any other way keeps what was typed.
        p.onClose = () -> {
            if (dropped[0]) return;
            t.text = field.getText().toString();
            if (t.text.trim().isEmpty()) {
                if (old != null) ink.change(old, null);
                return;
            }
            Stroke s = new Stroke();
            s.tool = Stroke.TEXT;
            s.color = colour[0];
            s.payload = t.pack();
            float left = old == null ? Math.min(x, ROOM - t.width) : at[0], top = old == null ? y : at[1];
            s.add(left, top, 0);
            s.add(left + t.width * scale, top + Brush.height(t) * scale, 0);
            ink.change(old, s);
        };
        Dialogs.focus(a, field);
    }

    private static void key(Activity a, LinearLayout row, String label, boolean on, Runnable tap, Runnable redraw) {
        TextView k = Ui.text(a, label, 16, Ui.TEXT, true);
        k.setGravity(Gravity.CENTER);
        k.setMinWidth(Ui.dp(a, 34));
        k.setPadding(Ui.dp(a, 8), Ui.dp(a, 5), Ui.dp(a, 8), Ui.dp(a, 5));
        if (on) k.setBackground(Ui.round(Ui.CHOSEN, Ui.dp(a, 10)));
        k.setOnClickListener(v -> {
            tap.run();
            redraw.run();
        });
        row.addView(k);
    }
}
