package com.inkleaf.notes;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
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

/** Google Drive: signing in with a code, backing up, and bringing a backup back. */
final class CloudSheet {
    private static final String FOLDER = "Inkleaf backups";

    private final Activity a;
    private final Drive drive;
    private final SharedPreferences prefs;
    private final Runnable restored;
    private Popover card;
    private TextView status;
    private volatile boolean stop;

    private CloudSheet(Activity a, Runnable restored) {
        this.a = a;
        this.restored = restored;
        drive = drive(a);
        prefs = a.getSharedPreferences("cloud", Context.MODE_PRIVATE);
    }

    static Drive drive(Context c) {
        return new Drive(new Vault(c, "drive"));
    }

    static void open(Activity a, Runnable restored) {
        new CloudSheet(a, restored).show();
    }

    private void show() {
        stop = false;
        card = Popover.show(a, null, 440);
        card.panel.setPadding(Ui.dp(a, 20), Ui.dp(a, 16), Ui.dp(a, 20), Ui.dp(a, 10));
        card.panel.addView(Ui.text(a, "Google Drive", 19, Ui.TEXT, true));
        status = Ui.text(a, "", 14, Ui.DIM, false);
        status.setPadding(0, Ui.dp(a, 8), 0, Ui.dp(a, 6));
        status.setTextIsSelectable(true);
        card.panel.addView(status);
        card.onClose = () -> stop = true;
        if (Secrets.CLIENT_ID.isEmpty() || Secrets.CLIENT_SECRET.isEmpty()) {
            status.setText("The downloaded app has no Google sign-in. To use Drive, build Inkleaf with your own Google "
                    + "client: the project page explains how.");
            return;
        }
        if (!drive.signedIn()) {
            status.setText("Sign in so Inkleaf can back up your notes, and turn Word, PowerPoint and Excel files "
                    + "into pages. It only sees the files it puts there itself.");
            TextView[] in = new TextView[1];
            in[0] = row("Sign in with Google", Ui.BLUE, () -> {
                in[0].setVisibility(android.view.View.GONE);
                signIn();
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
        String run() throws IOException, JSONException, InterruptedException;
    }

    private void work(String doing, Job job) {
        status.setText(doing);
        new Thread(() -> {
            String said;
            try {
                said = job.run();
            } catch (IOException | JSONException | InterruptedException | RuntimeException ex) {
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

    private void signIn() {
        work("Asking Google for a code\u2026", () -> {
            Drive.Code code = drive.requestCode();
            a.runOnUiThread(() -> {
                status.setText("Open " + code.url + " (on your phone, or with the button below) and type:\n\n"
                        + code.userCode + "\n\nAllow Inkleaf, then come back. Keep this card open.");
                row("Open the page here", Ui.BLUE, () -> {
                    try {
                        a.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(code.url)));
                    } catch (android.content.ActivityNotFoundException none) {
                        status.setText("No browser found. Use your phone: " + code.url + "  code " + code.userCode);
                    }
                });
            });
            if (!drive.awaitSignIn(code, () -> stop)) return null;
            return "Signed in. Close this and open it again to back up.";
        });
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
