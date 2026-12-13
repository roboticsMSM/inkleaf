package com.inkleaf.notes;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.SharedPreferences;
import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.HashSet;
import java.util.Set;
import java.util.function.Consumer;

/** The translation panel, with the list of languages (and their downloads) beside it. */
final class TranslateSheet {
    private final Activity activity;
    private final Popover sheet;
    private final String text;
    private final TextView fromButton, toButton, result, note;
    private final LinearLayout after;
    private String from = Translator.ENGLISH, to;
    private final boolean fromFixed;
    private final Set<String> here = new HashSet<>();
    private final Set<String> fetching = new HashSet<>();
    /** Counts requests, so that an answer to an older one is dropped. */
    private int asked;
    /** True while the side list is choosing the language to translate from. */
    private boolean choosingFrom;
    private String translated;

    /**
     * @param handwriting the words were read from handwriting, which only reads English
     * @param add         puts a text box with the translation on the page
     */
    static void show(Activity activity, String text, boolean handwriting, Consumer<String> add) {
        new TranslateSheet(activity, text, handwriting, add);
    }

    private TranslateSheet(Activity activity, String text, boolean handwriting, Consumer<String> add) {
        this.activity = activity;
        this.text = text.trim();
        fromFixed = handwriting;
        SharedPreferences prefs = activity.getSharedPreferences("translate", Context.MODE_PRIVATE);
        if (!fromFixed) from = prefs.getString("from", Translator.ENGLISH);
        to = prefs.getString("to", "fr");

        sheet = Popover.show(activity, null, 440);
        sheet.panel.setPadding(dp(22), dp(18), dp(22), dp(12));
        sheet.panel.addView(Ui.text(activity, "Translate", 19, Ui.TEXT, true));

        LinearLayout pair = new LinearLayout(activity);
        pair.setGravity(Gravity.CENTER_VERTICAL);
        fromButton = button(fromFixed ? Ui.DIM : Ui.BLUE);
        toButton = button(Ui.BLUE);
        if (!fromFixed) fromButton.setOnClickListener(v -> choose(true));
        toButton.setOnClickListener(v -> choose(false));
        pair.addView(fromButton);
        pair.addView(Ui.text(activity, "  →  ", 16, Ui.DIM, false));
        pair.addView(toButton);
        sheet.panel.addView(pair);

        sheet.panel.addView(box(this.text, Ui.DIM, 14), new LinearLayout.LayoutParams(-1, dp(80)));
        ScrollView out = box("", Ui.TEXT, 17);
        result = (TextView) out.getChildAt(0);
        sheet.panel.addView(out, new LinearLayout.LayoutParams(-1, dp(130)));
        note = Ui.text(activity, "", 13, Ui.DIM, false);
        note.setPadding(0, dp(4), 0, dp(4));
        sheet.panel.addView(note);

        after = new LinearLayout(activity);
        TextView copy = button(Ui.TEXT);
        copy.setText("Copy");
        copy.setOnClickListener(v -> {
            activity.getSystemService(ClipboardManager.class)
                    .setPrimaryClip(ClipData.newPlainText("Inkleaf", translated));
            sheet.close();
        });
        TextView put = button(Ui.TEXT);
        put.setText("Add to the page");
        put.setOnClickListener(v -> {
            add.accept(translated);
            sheet.close();
        });
        after.addView(copy);
        after.addView(put);
        sheet.panel.addView(after);

        label();
        Translator.downloaded(activity, codes -> {
            here.addAll(codes);
            run();
        });
    }

    private void label() {
        fromButton.setText(Translator.name(from) + (fromFixed ? "" : "  ›"));
        toButton.setText(Translator.name(to) + "  ›");
    }

    private void run() {
        final int mine = ++asked;
        translated = null;
        after.setVisibility(android.view.View.INVISIBLE);
        if (from.equals(to)) {
            result.setText("");
            note.setText("Choose a different language to translate into.");
            return;
        }
        result.setText("Translating…");
        boolean onTablet = here.contains(from) && here.contains(to);
        note.setText(onTablet ? "On the tablet" : "Online: the text is sent to MyMemory, a free service");
        Translator.translate(activity, text, from, to, (said, online) -> {
            if (mine != asked) return;
            translated = said;
            result.setText(said);
            note.setText(online ? "Online: the text was sent to MyMemory, a free service" : "On the tablet");
            after.setVisibility(android.view.View.VISIBLE);
        }, why -> {
            if (mine != asked) return;
            result.setText("");
            note.setText(why);
        });
    }

    private void choose(boolean source) {
        choosingFrom = source;
        list(sheet.beside(300), 0);
    }

    /** The side panel: every language, with what can be done to the ones on the tablet or not yet there. */
    private void list(LinearLayout side, int scrolled) {
        side.removeAllViews();
        side.addView(Ui.text(activity, choosingFrom ? "Translate from" : "Translate into", 17, Ui.TEXT, true));
        TextView about = Ui.text(activity, "Downloading is optional (about 30 MB each). It makes a language work "
                + "without the internet.", 12, Ui.DIM, false);
        about.setPadding(0, dp(4), 0, dp(6));
        side.addView(about);
        LinearLayout rows = new LinearLayout(activity);
        rows.setOrientation(LinearLayout.VERTICAL);
        ScrollView scroll = new ScrollView(activity);
        scroll.addView(rows);
        for (String code : Translator.languages()) rows.addView(row(side, scroll, code));
        side.addView(scroll, new LinearLayout.LayoutParams(-1, dp(340)));
        scroll.post(() -> scroll.scrollTo(0, scrolled));
    }

    private LinearLayout row(LinearLayout side, ScrollView scroll, String code) {
        LinearLayout row = new LinearLayout(activity);
        row.setGravity(Gravity.CENTER_VERTICAL);
        boolean chosen = code.equals(choosingFrom ? from : to);
        TextView name = Ui.text(activity, Translator.name(code), 15, chosen ? Ui.BLUE : Ui.TEXT, chosen);
        name.setPadding(dp(4), dp(10), dp(4), dp(10));
        Ui.pressable(name);
        name.setOnClickListener(v -> {
            if (choosingFrom) from = code;
            else to = code;
            SharedPreferences.Editor edit = activity.getSharedPreferences("translate", Context.MODE_PRIVATE).edit();
            edit.putString("to", to);
            if (!fromFixed) edit.putString("from", from);
            edit.apply();
            label();
            list(side, scroll.getScrollY());
            run();
        });
        row.addView(name, new LinearLayout.LayoutParams(0, -2, 1));
        if (code.equals(Translator.ENGLISH)) {
            row.addView(Ui.text(activity, "Built in", 12, Ui.DIM, false));
        } else if (fetching.contains(code)) {
            row.addView(Ui.text(activity, "Downloading…", 12, Ui.DIM, false));
        } else if (here.contains(code)) {
            row.addView(icon(Ui.Icon.CHECK, Ui.BLUE));
            TextView bin = icon(Ui.Icon.TRASH, Ui.DIM);
            bin.setContentDescription("Delete " + Translator.name(code));
            final boolean[] armed = {false};
            bin.setOnClickListener(v -> {
                if (!armed[0]) {
                    // The first tap only asks.
                    armed[0] = true;
                    bin.setCompoundDrawables(new Ui.Glyph(activity, Ui.Icon.TRASH, Ui.DANGER, 20), null, null, null);
                    name.setText("Tap the bin again");
                    return;
                }
                Translator.delete(activity, code, () -> {
                    here.remove(code);
                    refresh(side, scroll);
                }, why -> say(why));
            });
            row.addView(bin);
        } else {
            TextView get = icon(Ui.Icon.DOWNLOAD, Ui.DIM);
            get.setContentDescription("Download " + Translator.name(code));
            get.setOnClickListener(v -> {
                fetching.add(code);
                list(side, scroll.getScrollY());
                Translator.download(activity, code, () -> {
                    fetching.remove(code);
                    here.add(code);
                    refresh(side, scroll);
                }, why -> {
                    fetching.remove(code);
                    say(why);
                    refresh(side, scroll);
                });
            });
            row.addView(get);
        }
        return row;
    }

    /** After a download or delete ends, if the list is still there to be redrawn. */
    private void refresh(LinearLayout side, ScrollView scroll) {
        if (side.isAttachedToWindow()) list(side, ((ScrollView) side.getChildAt(2)).getScrollY());
    }

    private void say(String words) {
        android.widget.Toast.makeText(activity, words, android.widget.Toast.LENGTH_LONG).show();
    }

    private TextView icon(Ui.Icon which, int colour) {
        TextView t = new TextView(activity);
        t.setCompoundDrawables(new Ui.Glyph(activity, which, colour, 20), null, null, null);
        t.setPadding(dp(10), dp(8), dp(10), dp(8));
        Ui.pressable(t);
        return t;
    }

    private TextView button(int colour) {
        TextView t = Ui.text(activity, "", 15, colour, false);
        t.setPadding(dp(8), dp(10), dp(8), dp(10));
        Ui.pressable(t);
        return t;
    }

    private ScrollView box(String words, int colour, int size) {
        TextView t = Ui.text(activity, words, size, colour, false);
        t.setTextIsSelectable(true);
        t.setPadding(0, dp(6), 0, dp(6));
        ScrollView s = new ScrollView(activity);
        s.addView(t);
        return s;
    }

    private int dp(float v) {
        return Ui.dp(activity, v);
    }
}
