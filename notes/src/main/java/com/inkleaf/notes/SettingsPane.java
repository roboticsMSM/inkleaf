package com.inkleaf.notes;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.io.File;
import java.util.Locale;

/**
 * The home screen's settings page. The pen switches are kept in the same {@code pen} preferences the
 * editor's own menus use, so changing one here or there is the same thing.
 */
final class SettingsPane extends ScrollView {
    private final LibraryActivity home;
    private final LinearLayout column;
    private final SharedPreferences pen, library;
    private LinearLayout group;

    SettingsPane(LibraryActivity home, Runnable backUp, Runnable restore, Runnable drive, Runnable about,
                 Runnable bringBack, Runnable passphrase) {
        super(home);
        this.home = home;
        pen = home.getSharedPreferences("pen", Context.MODE_PRIVATE);
        library = home.getSharedPreferences("library", Context.MODE_PRIVATE);
        setBackgroundColor(Color.BLACK);
        setClickable(true); // Nothing behind is to be tapped through the gaps.

        column = new LinearLayout(home);
        column.setOrientation(LinearLayout.VERTICAL);
        column.setPadding(dp(20), dp(22), dp(20), dp(40));
        LinearLayout centre = new LinearLayout(home);
        centre.setGravity(Gravity.CENTER_HORIZONTAL);
        centre.addView(column, new LinearLayout.LayoutParams(
                Math.min(dp(640), home.getResources().getDisplayMetrics().widthPixels - dp(204)), -2));
        addView(centre);
        TextView title = Ui.text(home, "Settings", 32, Ui.TEXT, true);
        title.setLetterSpacing(-0.015f);
        column.addView(title);

        section("Pens");
        fountain();
        toggle("Stroke prediction", "Draws slightly ahead of the pen", pen, "prediction", true);
        toggle("Hold still to make a shape", "Pause at the end of a line to straighten it", pen, "holdToShape", false);
        toggle("Scribble to erase", "Scratch over writing to remove it", pen, "scribbleErase", false);
        toggle("Fade when undoing", "Two and three finger taps fade the change instead of jumping", pen, "fadeUndo", true);

        section("Winter");
        toggle("Snow and frost", "Flakes fall on the home screen and frost gathers on the notebooks", library, "snow", true);
        action("Thaw the frost", "It builds up a little each time the app opens", () -> library.edit().putInt("snowOpens", 0).apply());

        section("Notebooks");
        toggle("Open where I left off", "Otherwise every notebook opens at its first page", library, "reopen", true);
        toggle("Keep the screen on while writing", null, library, "awake", true);
        LinearLayout order = row("Order on the home screen", null);
        order.addView(Widgets.segments(home, new String[]{"Newest first", "By name"},
                library.getBoolean("byName", false) ? 1 : 0, v -> library.edit().putBoolean("byName", v == 1).apply()), new LinearLayout.LayoutParams(dp(230), -2));

        section("Backup");
        action("Google Drive", "Upload or fetch a backup", drive);
        action("Back up everything", "One file, saved where you choose", backUp);
        action("Restore a backup", null, restore);
        action("Backup passphrase", BackupKey.kept(home) == null
                ? "Asked for at your first backup. Backups are encrypted with it."
                : "Set. Tap to change it; older backups keep the old one.", passphrase);
        File[] copies = Backup.copies(home.getFilesDir());
        action("Weekly safety copy", (copies.length == 0 ? "None yet" : "Last made "
                + new java.text.SimpleDateFormat("d MMM", Locale.US).format(new java.util.Date(
                Backup.madeAt(copies[copies.length - 1])))) + "  ·  Tap to bring back missing notes. "
                + "Kept inside Inkleaf, so uninstalling removes it.", bringBack);

        section("About");
        File files = home.getFilesDir();
        row("Space used", "Notebooks " + size(new File(files, "notebooks")) + "  ·  PDFs " + size(new File(files, "pdfs"))
                + "  ·  Recently deleted " + size(new File(files, "trash")));
        action("Gestures and tips", null, about);
    }

    private void section(String name) {
        TextView t = Ui.text(home, name, 11, Ui.DIM, true);
        t.setAllCaps(true);
        t.setLetterSpacing(0.14f);
        t.setPadding(dp(4), dp(24), 0, dp(8));
        column.addView(t);
        group = new LinearLayout(home);
        group.setOrientation(LinearLayout.VERTICAL);
        group.setBackground(Ui.round(0xFF111113, dp(18)));
        group.setPadding(dp(16), dp(4), dp(16), dp(4));
        column.addView(group);
    }

    /** A line of the current section: its name, a note under it, and room for a control at the right. */
    private LinearLayout row(String name, String note) {
        if (group.getChildCount() > 0) {
            View line = new View(home);
            line.setBackgroundColor(Ui.HAIRLINE);
            group.addView(line, new LinearLayout.LayoutParams(-1, Math.max(1, dp(0.7f))));
        }
        LinearLayout row = new LinearLayout(home);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(12), 0, dp(12));
        row.setMinimumHeight(dp(58));
        LinearLayout words = new LinearLayout(home);
        words.setOrientation(LinearLayout.VERTICAL);
        words.addView(Ui.text(home, name, 15, Ui.TEXT, false));
        if (note != null) words.addView(Ui.text(home, note, 12, Ui.DIM, false));
        row.addView(words, new LinearLayout.LayoutParams(0, -2, 1));
        group.addView(row);
        return row;
    }

    private void toggle(String name, String note, SharedPreferences in, String key, boolean unset) {
        row(name, note).addView(new Widgets.Toggle(home, in.getBoolean(key, unset),
                v -> in.edit().putBoolean(key, v == 1).apply()), new LinearLayout.LayoutParams(dp(42), dp(24)));
    }

    private void action(String name, String note, Runnable tap) {
        LinearLayout row = row(name, note);
        row.addView(Ui.text(home, "›", 22, Ui.DIM, false));
        row.setOnClickListener(v -> tap.run());
        Ui.pressable(row);
    }

    /** The two fountain lines, with a sample of the chosen one beside the ball pen's. */
    private void fountain() {
        LinearLayout choose = row("Fountain pen line", "Changes writing already on the page too");
        Widgets.Sample nib = new Widgets.Sample(home), ball = new Widgets.Sample(home);
        choose.addView(Widgets.segments(home, new String[]{"Even", "Lively"},
                Stroke.classicFountain ? 1 : 0, v -> {
                    Stroke.classicFountain = v == 1;
                    pen.edit().putBoolean("classicFountain", v == 1).apply();
                    nib.invalidate();
                }), new LinearLayout.LayoutParams(dp(270), -2));
        LinearLayout samples = new LinearLayout(home);
        sample(samples, nib, Stroke.FOUNTAIN, "Fountain");
        sample(samples, ball, Stroke.BALL, "Ball, same size");
        group.addView(samples);
    }

    private void sample(LinearLayout into, Widgets.Sample view, int tool, String name) {
        Stroke s = new Stroke();
        s.tool = tool;
        s.color = 0xFF000000;
        s.weight = 1;
        // As large as on a page held sideways.
        view.stroke(s, home.getResources().getDisplayMetrics().widthPixels / 1200f);
        LinearLayout box = new LinearLayout(home);
        box.setOrientation(LinearLayout.VERTICAL);
        box.addView(view, new LinearLayout.LayoutParams(-1, dp(62)));
        TextView t = Ui.text(home, name, 12, Ui.DIM, false);
        t.setPadding(dp(2), dp(4), 0, 0);
        box.addView(t);
        LinearLayout.LayoutParams half = new LinearLayout.LayoutParams(0, -2, 1);
        half.setMargins(0, 0, into.getChildCount() == 0 ? dp(10) : 0, dp(12));
        into.addView(box, half);
    }

    private static long bytes(File f) {
        if (f.isFile()) return f.length();
        long sum = 0;
        File[] in = f.listFiles();
        if (in != null) for (File child : in) sum += bytes(child);
        return sum;
    }

    private static String size(File f) {
        long b = bytes(f);
        return b < 1 << 20 ? Math.round(b / 1024f) + " KB" : String.format(Locale.US, "%.1f MB", b / 1048576f);
    }

    private int dp(float v) {
        return Ui.dp(home, v);
    }
}
