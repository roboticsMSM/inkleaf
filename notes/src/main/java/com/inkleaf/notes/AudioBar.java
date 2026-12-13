package com.inkleaf.notes;

import android.app.Activity;
import android.graphics.drawable.GradientDrawable;
import android.media.MediaPlayer;
import android.media.MediaRecorder;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * The bar for one recording being made or played. A recording is rec(time).m4a in the notebook's folder, with
 * rec(time).marks beside it saying when each stroke was written.
 */
final class AudioBar {
    private static final String TAG = "InkleafAudio";

    private final Activity activity;
    private final InkView ink;
    private final LinearLayout bar;
    private final Handler clock = new Handler(Looper.getMainLooper());
    private MediaRecorder recorder;
    private MediaPlayer player;
    private Marks marks;
    private File sound;
    private long began;
    private Runnable tick;

    private AudioBar(Activity activity, FrameLayout over, InkView ink) {
        this.activity = activity;
        this.ink = ink;
        bar = new LinearLayout(activity);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        GradientDrawable pill = Ui.round(0xF2222326, dp(28));
        pill.setStroke(dp(1), 0x26FFFFFF);
        bar.setBackground(pill);
        bar.setElevation(dp(12));
        bar.setPadding(dp(20), dp(4), dp(8), dp(4));
        bar.setClickable(true);
        FrameLayout.LayoutParams p = new FrameLayout.LayoutParams(-2, dp(52), Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        p.bottomMargin = dp(60);
        over.addView(bar, p);
    }

    private int dp(int v) {
        return Math.round(v * activity.getResources().getDisplayMetrics().density);
    }

    private TextView button(String label, int colour, Runnable action) {
        TextView t = Ui.text(activity, label, 15, colour, true);
        t.setGravity(Gravity.CENTER);
        t.setPadding(dp(14), dp(10), dp(14), dp(10));
        Ui.pressable(t);
        t.setOnClickListener(v -> action.run());
        bar.addView(t);
        return t;
    }

    /** The recordings of a notebook, newest first. */
    static List<File> recordings(File folder) {
        File[] found = folder.listFiles((dir, name) -> name.startsWith("rec") && name.endsWith(".m4a"));
        if (found == null) return new ArrayList<>();
        Arrays.sort(found, Collections.reverseOrder());
        return new ArrayList<>(Arrays.asList(found));
    }

    private static File nameOf(File sound) {
        return new File(sound.getPath().replaceAll("\\.m4a$", ".name"));
    }

    /** When a recording was made, from its file name. */
    static long made(File sound) {
        try {
            return Long.parseLong(sound.getName().substring(3, sound.getName().length() - 4));
        } catch (NumberFormatException odd) {
            return sound.lastModified();
        }
    }

    /** The name the owner gave it, or else when it was made. The file itself is never renamed. */
    static String name(File sound) {
        try {
            String given = new String(java.nio.file.Files.readAllBytes(nameOf(sound).toPath()),
                    java.nio.charset.StandardCharsets.UTF_8).trim();
            if (!given.isEmpty()) return given;
        } catch (IOException none) {
            // No name has been given.
        }
        return java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.MEDIUM, java.text.DateFormat.SHORT)
                .format(new java.util.Date(made(sound)));
    }

    static void rename(File sound, String name) throws IOException {
        java.nio.file.Files.write(nameOf(sound).toPath(), name.trim().getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }

    /** How long it lasts, or nothing if the file cannot say. */
    static String length(File sound) {
        android.media.MediaMetadataRetriever r = new android.media.MediaMetadataRetriever();
        try {
            r.setDataSource(sound.getPath());
            return Marks.time(Integer.parseInt(
                    r.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_DURATION)));
        } catch (RuntimeException odd) {
            return "";
        } finally {
            try {
                r.release();
            } catch (Exception ignored) {
                // Nothing to do about a reader that will not close.
            }
        }
    }

    /** Removes a recording and what goes with it; false if the sound would not go. */
    static boolean delete(File sound) {
        marksOf(sound).delete();
        nameOf(sound).delete();
        return sound.delete();
    }

    boolean playing(File one) {
        return player != null && one.equals(sound);
    }

    private static File marksOf(File sound) {
        return new File(sound.getPath().replaceAll("\\.m4a$", ".marks"));
    }

    /** Starts recording; null if the microphone could not be had. The permission must already be given. */
    static AudioBar record(Activity activity, FrameLayout over, InkView ink, File folder) {
        File to = new File(folder, "rec" + System.currentTimeMillis() + ".m4a");
        MediaRecorder r = new MediaRecorder();
        try {
            r.setAudioSource(MediaRecorder.AudioSource.MIC);
            r.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4);
            r.setAudioEncoder(MediaRecorder.AudioEncoder.AAC);
            r.setAudioChannels(1);
            r.setAudioSamplingRate(44100);
            r.setAudioEncodingBitRate(64000);
            r.setOutputFile(to.getPath());
            r.prepare();
            r.start();
        } catch (IOException | RuntimeException ex) {
            Log.e(TAG, "cannot record", ex);
            r.release();
            to.delete();
            return null;
        }
        AudioBar b = new AudioBar(activity, over, ink);
        // A lecture should not end because the screen timed out, or another app was looked at.
        activity.getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        activity.startForegroundService(new android.content.Intent(activity, AudioService.class));
        b.recorder = r;
        b.sound = to;
        b.marks = new Marks();
        b.began = SystemClock.elapsedRealtime();
        TextView time = Ui.text(activity, "", 15, Ui.TEXT, false);
        b.bar.addView(time);
        b.button("Stop", Ui.BLUE, b::stop);
        ink.written = s -> {
            int end = (int) (SystemClock.elapsedRealtime() - b.began);
            b.marks.add(s, end - (int) (SystemClock.uptimeMillis() - ink.strokeBegan), end);
        };
        b.tick = () -> {
            time.setText("\u25cf  Recording  " + Marks.time((int) (SystemClock.elapsedRealtime() - b.began)) + "   ");
            b.clock.postDelayed(b.tick, 500);
        };
        b.tick.run();
        return b;
    }

    /** Plays one recording, showing what was being written as it goes; null if the file will not play. */
    static AudioBar play(Activity activity, FrameLayout over, InkView ink, File from) {
        MediaPlayer m = new MediaPlayer();
        try {
            m.setDataSource(from.getPath());
            m.prepare();
        } catch (IOException | RuntimeException ex) {
            Log.e(TAG, "cannot play", ex);
            m.release();
            return null;
        }
        AudioBar b = new AudioBar(activity, over, ink);
        b.player = m;
        b.sound = from;
        b.marks = Marks.read(marksOf(from));
        TextView toggle = b.button("Pause", Ui.BLUE, () -> {
        });
        SeekBar seek = new SeekBar(activity);
        seek.setMax(Math.max(1, m.getDuration()));
        b.bar.addView(seek, new LinearLayout.LayoutParams(b.dp(260), -2));
        TextView time = Ui.text(activity, "", 14, Ui.DIM, false);
        b.bar.addView(time);
        TextView delete = b.button("Delete", Ui.DIM, () -> {
        });
        b.button("Close", Ui.TEXT, b::stop);
        toggle.setOnClickListener(v -> {
            if (m.isPlaying()) m.pause();
            else m.start();
            toggle.setText(m.isPlaying() ? "Pause" : "Play");
        });
        delete.setOnClickListener(v -> {
            // Twice, so that one stray tap loses nothing.
            if (!delete.getText().toString().startsWith("Delete?")) {
                delete.setText("Delete? Tap again");
                return;
            }
            b.stop();
            if (!delete(from)) Toast.makeText(activity, "Could not delete it", Toast.LENGTH_SHORT).show();
        });
        m.setOnCompletionListener(done -> toggle.setText("Play"));
        seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar s, int at, boolean byHand) {
                if (!byHand) return;
                m.seekTo(at);
                ink.replayFollowAgain();
            }

            public void onStartTrackingTouch(SeekBar s) {
            }

            public void onStopTrackingTouch(SeekBar s) {
            }
        });
        // A finger on something written while this played goes to that moment.
        ink.touched = s -> {
            int at = b.marks.startFor(s);
            if (at < 0) return false;
            m.seekTo(at);
            ink.replayFollowAgain();
            if (!m.isPlaying()) m.start();
            toggle.setText("Pause");
            return true;
        };
        // The writing done during the recording is taken back to faint, and comes again in step with the sound.
        final List<Marks.Timed> line = b.marks.timeline(ink.strokes());
        final int[] next = {0}, before = {Integer.MAX_VALUE};
        b.tick = () -> {
            int at = m.getCurrentPosition();
            seek.setProgress(at);
            time.setText(Marks.time(at) + " / " + Marks.time(m.getDuration()) + "  ");
            // A player's clock can step back a little on its own; only a real jump takes writing back.
            if (at < before[0] - 300) {
                // The start, or gone back: everything after this moment is faint again.
                next[0] = 0;
                while (next[0] < line.size() && line.get(next[0]).end <= at) next[0]++;
                List<Stroke> pending = new ArrayList<>();
                for (Marks.Timed t : line.subList(next[0], line.size())) pending.add(t.stroke);
                ink.replayStart(pending);
            }
            before[0] = before[0] == Integer.MAX_VALUE || at > before[0] || at < before[0] - 300 ? at : before[0];
            while (next[0] < line.size() && line.get(next[0]).end <= at) {
                Marks.Timed t = line.get(next[0]++);
                ink.replaySaid(t.stroke);
                ink.replayFollow(t.stroke);
            }
            Marks.Timed now = next[0] < line.size() && line.get(next[0]).start <= at ? line.get(next[0]) : null;
            if (now == null) {
                ink.replayTrace(null, 0);
            } else {
                ink.replayTrace(now.stroke, (at - now.start) / (float) Math.max(1, now.end - now.start));
                ink.replayFollow(now.stroke);
            }
            b.clock.postDelayed(b.tick, 33);
        };
        m.start();
        b.tick.run();
        return b;
    }

    boolean recording() {
        return recorder != null;
    }

    /** Ends the recording or the playing and takes the bar away. Safe to call again. */
    void stop() {
        clock.removeCallbacksAndMessages(null);
        if (recorder != null) {
            ink.written = null;
            try {
                recorder.stop();
                marks.write(marksOf(sound));
            } catch (RuntimeException ex) {
                // Stopped before any sound arrived: there is nothing to keep.
                Log.w(TAG, "empty recording", ex);
                sound.delete();
            } catch (IOException ex) {
                Log.e(TAG, "marks not saved", ex);
            }
            recorder.release();
            recorder = null;
            activity.getWindow().clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            activity.stopService(new android.content.Intent(activity, AudioService.class));
        }
        if (player != null) {
            ink.touched = null;
            ink.replayEnd();
            player.release();
            player = null;
        }
        View parent = (View) bar.getParent();
        if (parent != null) ((FrameLayout) parent).removeView(bar);
    }
}
