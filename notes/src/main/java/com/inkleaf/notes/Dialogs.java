package com.inkleaf.notes;

import android.app.Activity;
import android.content.Context;
import android.text.InputType;
import android.view.Gravity;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Small floating cards that ask for something. */
final class Dialogs {
    interface Text { void with(String text); }

    /** Asks for one line of text; {@code done} only hears a non-empty answer. */
    static void ask(Activity a, String heading, String initial, String action, Text done) {
        ask(a, heading, initial, action, false, done);
    }

    /** Asks for the lock's number; it is not shown as it is typed. */
    static void number(Activity a, String heading, String action, Text done) {
        ask(a, heading, "", action, true, done);
    }

    /** Asks for a passphrase, with a line of explanation; it is not shown as it is typed. */
    static void secret(Activity a, String heading, String note, String action, Text done) {
        a.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING);
        Popover p = Popover.show(a, null, 380);
        p.panel.setPadding(Ui.dp(a, 20), Ui.dp(a, 18), Ui.dp(a, 20), Ui.dp(a, 12));
        p.panel.addView(Ui.text(a, heading, 19, Ui.TEXT, true));
        TextView text = Ui.text(a, note, 13, Ui.DIM, false);
        text.setPadding(0, Ui.dp(a, 8), 0, 0);
        p.panel.addView(text);
        EditText field = field(a, "");
        field.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        LinearLayout.LayoutParams gap = new LinearLayout.LayoutParams(-1, -2);
        gap.setMargins(0, Ui.dp(a, 12), 0, Ui.dp(a, 8));
        p.panel.addView(field, gap);
        LinearLayout buttons = new LinearLayout(a);
        buttons.setGravity(Gravity.END);
        buttons.addView(button(a, "Cancel", Ui.DIM, p::close));
        Runnable accept = () -> {
            String typed = field.getText().toString().trim();
            p.close();
            if (!typed.isEmpty()) done.with(typed);
        };
        buttons.addView(button(a, action, Ui.BLUE, accept));
        field.setOnEditorActionListener((v, id, event) -> {
            if (id != EditorInfo.IME_ACTION_DONE) return false;
            accept.run();
            return true;
        });
        p.panel.addView(buttons);
        focus(a, field);
    }

    /** Asks for a page's number. */
    static void page(Activity a, int pages, Text done) {
        page(a, "Go to page", "Go", pages, done);
    }

    static void page(Activity a, String heading, String action, int pages, Text done) {
        ask(a, heading + " (1 to " + pages + ")", "", action, false, true, done);
    }

    private static void ask(Activity a, String heading, String initial, String action, boolean secret, Text done) {
        ask(a, heading, initial, action, secret, false, done);
    }

    private static void ask(Activity a, String heading, String initial, String action, boolean secret,
                            boolean digits, Text done) {
        a.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING);
        Popover p = Popover.show(a, null, 340);
        p.panel.setPadding(Ui.dp(a, 20), Ui.dp(a, 18), Ui.dp(a, 20), Ui.dp(a, 12));
        p.panel.addView(Ui.text(a, heading, 19, Ui.TEXT, true));
        EditText field = field(a, initial);
        if (secret) field.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        if (digits) field.setInputType(InputType.TYPE_CLASS_NUMBER);
        LinearLayout.LayoutParams gap = new LinearLayout.LayoutParams(-1, -2);
        gap.setMargins(0, Ui.dp(a, 14), 0, Ui.dp(a, 8));
        p.panel.addView(field, gap);
        LinearLayout buttons = new LinearLayout(a);
        buttons.setGravity(Gravity.END);
        buttons.addView(button(a, "Cancel", Ui.DIM, p::close));
        Runnable accept = () -> {
            String text = field.getText().toString().trim();
            p.close();
            if (!text.isEmpty()) done.with(text);
        };
        buttons.addView(button(a, action, Ui.BLUE, accept));
        field.setOnEditorActionListener((v, id, event) -> {
            if (id != EditorInfo.IME_ACTION_DONE) return false;
            accept.run();
            return true;
        });
        p.panel.addView(buttons);
        focus(a, field);
    }

    /** Asks before doing something that cannot be taken back. */
    static void confirm(Activity a, String heading, String message, String action, Runnable done) {
        Popover p = Popover.show(a, null, 340);
        p.panel.setPadding(Ui.dp(a, 20), Ui.dp(a, 18), Ui.dp(a, 20), Ui.dp(a, 12));
        p.panel.addView(Ui.text(a, heading, 19, Ui.TEXT, true));
        TextView text = Ui.text(a, message, 14, Ui.DIM, false);
        text.setPadding(0, Ui.dp(a, 10), 0, Ui.dp(a, 8));
        p.panel.addView(text);
        LinearLayout buttons = new LinearLayout(a);
        buttons.setGravity(Gravity.END);
        buttons.addView(button(a, "Cancel", Ui.DIM, p::close));
        buttons.addView(button(a, action, Ui.DANGER, () -> {
            p.close();
            done.run();
        }));
        p.panel.addView(buttons);
    }

    static EditText field(Context c, String initial) {
        EditText field = new EditText(c);
        field.setText(initial);
        field.setSingleLine(true);
        field.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        field.setTextColor(Ui.TEXT);
        field.setHintTextColor(Ui.DIM);
        field.setBackground(Ui.round(0x33000000, Ui.dp(c, 12)));
        field.setPadding(Ui.dp(c, 14), Ui.dp(c, 12), Ui.dp(c, 14), Ui.dp(c, 12));
        field.setSelectAllOnFocus(true);
        // Sideways, the keyboard would otherwise cover the whole screen with its own text box.
        field.setImeOptions(EditorInfo.IME_FLAG_NO_EXTRACT_UI | EditorInfo.IME_ACTION_DONE);
        return field;
    }

    static void focus(Context c, EditText field) {
        field.postDelayed(() -> {
            field.requestFocus();
            ((InputMethodManager) c.getSystemService(Context.INPUT_METHOD_SERVICE)).showSoftInput(field, 0);
        }, 250);
    }

    static TextView button(Context c, String label, int color, Runnable tapped) {
        TextView b = Ui.text(c, label, 16, color, true);
        b.setPadding(Ui.dp(c, 16), Ui.dp(c, 12), Ui.dp(c, 16), Ui.dp(c, 12));
        b.setOnClickListener(v -> tapped.run());
        Ui.pressable(b);
        return b;
    }
}
