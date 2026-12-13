package com.inkleaf.notes;

import android.app.Activity;
import android.content.Context;
import android.util.Log;
import android.widget.Toast;

import java.io.BufferedInputStream;
import java.io.IOException;
import java.io.InputStream;

/**
 * The passphrase that locks backups. It is kept on the tablet (encrypted, see {@link Vault}) so it is
 * not asked for every time; it is never part of a backup, and nobody can recover it.
 */
final class BackupKey {
    static final int SHORTEST = 8;

    interface Source { InputStream open() throws IOException; }

    /** How a restore ended: the number of things brought back, or -1 when it failed. */
    interface Restored { void done(int count); }

    private BackupKey() {
    }

    static String kept(Context c) {
        return new Vault(c, "backup").load();
    }

    /** Runs {@code then} once there is a passphrase, asking for a new one first if need be. */
    static void need(Activity a, Dialogs.Text then) {
        String kept = kept(a);
        if (kept != null) then.with(kept);
        else choose(a, then);
    }

    /** Asks for a new passphrase twice, and keeps it. */
    static void choose(Activity a, Dialogs.Text then) {
        Dialogs.secret(a, "Choose a backup passphrase", "Backups are locked with it. At least " + SHORTEST
                + " characters. If you forget it, nobody can open them.", "Next", first -> {
            if (first.length() < SHORTEST) {
                say(a, "Use at least " + SHORTEST + " characters");
                choose(a, then);
                return;
            }
            Dialogs.secret(a, "Type it again", "Write it down somewhere safe.", "Save", second -> {
                if (!second.equals(first)) {
                    say(a, "The two did not match");
                    choose(a, then);
                    return;
                }
                try {
                    new Vault(a, "backup").save(first);
                } catch (IllegalStateException ex) {
                    Log.e("Inkleaf", "passphrase not kept", ex);
                    say(a, "The passphrase could not be saved");
                    return;
                }
                then.with(first);
            });
        });
    }

    /** Restores a backup, sealed or not, asking for its passphrase if the kept one does not open it. */
    static void restore(Activity a, Source from, Restored then) {
        attempt(a, from, kept(a), false, then);
    }

    private static void attempt(Activity a, Source from, String pass, boolean typed, Restored then) {
        new Thread(() -> {
            int count = -1;
            boolean locked = false;
            try (BufferedInputStream in = new BufferedInputStream(from.open())) {
                if (!Sealed.is(in)) {
                    count = Backup.restore(in, a.getFilesDir());
                } else if (pass == null) {
                    locked = true;
                } else {
                    count = Backup.restore(Sealed.open(in, pass.toCharArray()), a.getFilesDir());
                    if (kept(a) == null) new Vault(a, "backup").save(pass);
                }
            } catch (Sealed.Wrong wrong) {
                locked = true;
            } catch (IOException | RuntimeException ex) {
                Log.e("Inkleaf", "restore failed", ex);
            }
            final int brought = count;
            final boolean ask = locked;
            a.runOnUiThread(() -> {
                if (!ask) {
                    then.done(brought);
                    return;
                }
                if (typed) say(a, "That passphrase does not open this backup");
                Dialogs.secret(a, "Passphrase for this backup", "The one that was set when it was made.", "Open",
                        again -> attempt(a, from, again, true, then));
            });
        }).start();
    }

    private static void say(Activity a, String words) {
        Toast.makeText(a, words, Toast.LENGTH_LONG).show();
    }
}
