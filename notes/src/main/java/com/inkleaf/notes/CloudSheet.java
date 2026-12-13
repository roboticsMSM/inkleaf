package com.inkleaf.notes;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONException;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** Google Drive: one-tap sign-in, backing up, and bringing a backup back. */
final class CloudSheet {
    private static final String FOLDER = "Inkleaf backups";
    /** The activity passes the account pop-up's answer back to {@link #chosen}. */
    static final int PICK_ACCOUNT = 7;

    /** What to refresh once signed in or restored; kept while the account pop-up is in front. */
    private static Runnable waiting;

    private final Activity a;
    private final Drive drive;
    private final SharedPreferences prefs;
    private final Runnable restored;
    private Popover card;
    private TextView status;

    private CloudSheet(Activity a, Runnable restored) {
        this.a = a;
        this.restored = restored;
        drive = drive(a);
        prefs = a.getSharedPreferences("cloud", Context.MODE_PRIVATE);
    }

    static Drive drive(Context c) {
        return new Drive(c);
    }

    /** The account picked in the pop-up: ask for permission, then show the signed-in card. */
    static void chosen(Activity a, String account) {
        CloudSheet sheet = new CloudSheet(a, waiting);
        sheet.open();
        sheet.work("Signing in\u2026", () -> {
            sheet.drive.signIn(account);
            a.runOnUiThread(() -> {
                sheet.card.close();
                open(a, sheet.restored);
            });
            return null;
        });
    }

    static void open(Activity a, Runnable restored) {
        new CloudSheet(a, restored).show();
    }

    private void open() {
        card = Popover.show(a, null, 440);
        card.panel.setPadding(Ui.dp(a, 20), Ui.dp(a, 16), Ui.dp(a, 20), Ui.dp(a, 10));
        card.panel.addView(Ui.text(a, "Google Drive", 19, Ui.TEXT, true));
        status = Ui.text(a, "", 14, Ui.DIM, false);
        status.setPadding(0, Ui.dp(a, 8), 0, Ui.dp(a, 6));
        status.setTextIsSelectable(true);
        card.panel.addView(status);
    }

    private void show() {
        open();
        if (!drive.signedIn()) {
            status.setText("Sign in so Inkleaf can back up your notes, and turn Word, PowerPoint and Excel files "
                    + "into pages. It only sees the files it puts there itself.");
            row("Sign in with Google", Ui.BLUE, () -> {
                waiting = restored;
                card.close();
                try {
                    a.startActivityForResult(Drive.chooser(), PICK_ACCOUNT);
                } catch (android.content.ActivityNotFoundException none) {
                    android.widget.Toast.makeText(a, "This tablet has no Google accounts service. It needs Google Play "
                            + "services or microG.", android.widget.Toast.LENGTH_LONG).show();
                }
            });
            return;
        }
        String when = prefs.getString("last", null);
        status.setText("Signed in. " + (when == null ? "No backup made from here yet." : "Last backup: " + when + "."));
        row("Back up now", Ui.BLUE, this::backUp);
        row("Bring back the newest backup", Ui.TEXT, this::restore);
        row("Sign out", Ui.DANGER, () -> {
            drive.signOut();
            card.close();
        });
    }

    private TextView row(String label, int color, Runnable tapped) {
        TextView t = Ui.text(a, label, 15, color, true);
        t.setPadding(Ui.dp(a, 4), Ui.dp(a, 10), Ui.dp(a, 4), Ui.dp(a, 10));
        t.setOnClickListener(v -> tapped.run());
        Ui.pressable(t);
        card.panel.addView(t, new LinearLayout.LayoutParams(-1, -2));
        return t;
    }

    private interface Job {
        String run() throws IOException, JSONException;
    }

    private void work(String doing, Job job) {
        status.setText(doing);
        new Thread(() -> {
            String said;
            try {
                said = job.run();
            } catch (IOException | JSONException | RuntimeException ex) {
                Log.w("Inkleaf", "Drive failed", ex);
                said = ex instanceof java.net.UnknownHostException ? "No internet connection."
                        : String.valueOf(ex.getMessage());
            }
            final String message = said;
            a.runOnUiThread(() -> {
                if (message != null) status.setText(message);
            });
        }).start();
    }

    private void backUp() {
        work("Backing up\u2026", () -> {
            String stamp = new SimpleDateFormat("yyyy-MM-dd_HH-mm", Locale.US).format(new Date());
            String name = "inkleaf-backup-" + stamp + ".zip";
            File zip = new File(a.getCacheDir(), name);
            try {
                try (OutputStream out = new FileOutputStream(zip)) {
                    Backup.write(a.getFilesDir(), out);
                }
                drive.upload(zip, name, "application/zip", null, drive.folder(FOLDER));
                long size = zip.length();
                prefs.edit().putString("last", stamp.replace('_', ' ')).apply();
                return "Backed up: " + name + " (" + (size / 1024 + 1) + " KB), in the Drive folder \u201C"
                        + FOLDER + "\u201D.";
            } finally {
                zip.delete();
            }
        });
    }

    private void restore() {
        work("Looking for the newest backup\u2026", () -> {
            String[] found = drive.newest(drive.folder(FOLDER));
            if (found == null) return "There is no backup in Drive yet.";
            File zip = new File(a.getCacheDir(), "restore.zip");
            try {
                drive.download(found[0], zip);
                int n;
                try (InputStream in = new FileInputStream(zip)) {
                    n = Backup.restore(in, a.getFilesDir());
                }
                a.runOnUiThread(restored);
                return n == 0 ? "Nothing was missing; nothing was changed." : "Brought back " + n + " from " + found[1];
            } finally {
                zip.delete();
            }
        });
    }
}
