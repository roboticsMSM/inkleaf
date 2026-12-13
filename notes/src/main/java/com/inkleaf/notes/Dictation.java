package com.inkleaf.notes;

import android.app.Activity;
import android.content.ComponentName;
import android.content.Intent;
import android.media.AudioManager;
import android.os.Handler;
import android.os.Looper;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import android.text.TextUtils;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.function.Consumer;

/**
 * Words written down as they are spoken, by Google's recogniser on the tablet. It hears the microphone only:
 * Android 10 gives no way to hand it a saved recording. It stops after each pause, so it is started again.
 */
final class Dictation implements RecognitionListener {
    private static final String TAG = "InkleafSpeech";
    private static final ComponentName GOOGLE = new ComponentName("com.google.android.googlequicksearchbox",
            "com.google.android.voicesearch.serviceapi.GoogleRecognitionService");

    private final Activity activity;
    private final LinearLayout bar;
    private final TextView heard;
    private final StringBuilder all = new StringBuilder();
    private final Consumer<String> done;
    private SpeechRecognizer recognizer;
    private String partial = "";
    /** Failures with no words between them: after a few, give up rather than go round for ever. */
    private int failures;
    /*
     * The recogniser beeps as it starts and as it ends, and it is started again after every pause. The first beep
     * is left to be heard; after that the sound the beeps play on is muted for the moments around each restart.
     */
    private final Handler clock = new Handler(Looper.getMainLooper());
    private final Runnable unmute = this::unmute;
    private final Runnable again = this::listen;
    private boolean muted;

    private void mute() {
        clock.removeCallbacks(unmute);
        // Never left muted, whatever the recogniser does next.
        clock.postDelayed(unmute, 2500);
        AudioManager audio = activity.getSystemService(AudioManager.class);
        // Only what was not muted already is ours to unmute.
        if (muted || audio.isStreamMute(AudioManager.STREAM_MUSIC)) return;
        try {
            audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_MUTE, 0);
            muted = true;
        } catch (SecurityException ex) {
            Log.w(TAG, "cannot quieten the beep", ex);
        }
    }

    private void unmute() {
        clock.removeCallbacks(unmute);
        if (!muted) return;
        muted = false;
        try {
            activity.getSystemService(AudioManager.class)
                    .adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_UNMUTE, 0);
        } catch (SecurityException ex) {
            Log.w(TAG, "cannot bring the sound back", ex);
        }
    }

    private Dictation(Activity activity, FrameLayout over, Consumer<String> done) {
        this.activity = activity;
        this.done = done;
        float dp = activity.getResources().getDisplayMetrics().density;
        bar = new LinearLayout(activity);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        GradientDrawable pill = Ui.round(0xF2222326, Math.round(28 * dp));
        pill.setStroke(Math.round(dp), 0x26FFFFFF);
        bar.setBackground(pill);
        bar.setElevation(12 * dp);
        bar.setPadding(Math.round(20 * dp), Math.round(6 * dp), Math.round(8 * dp), Math.round(6 * dp));
        bar.setClickable(true);
        heard = Ui.text(activity, "Listening\u2026", 15, Ui.TEXT, false);
        heard.setMaxLines(2);
        // The newest words are the ones to keep in sight.
        heard.setEllipsize(TextUtils.TruncateAt.START);
        bar.addView(heard, new LinearLayout.LayoutParams(Math.round(420 * dp), -2));
        TextView stop = Ui.text(activity, "Stop", 15, Ui.BLUE, true);
        stop.setPadding(Math.round(14 * dp), Math.round(10 * dp), Math.round(14 * dp), Math.round(10 * dp));
        Ui.pressable(stop);
        stop.setOnClickListener(v -> stop());
        bar.addView(stop);
        FrameLayout.LayoutParams p = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        p.bottomMargin = Math.round(60 * dp);
        over.addView(bar, p);
    }

    /** Starts listening, or gives null if the tablet has no such recogniser. The permission must be given. */
    static Dictation start(Activity activity, FrameLayout over, Consumer<String> done) {
        try {
            if (!SpeechRecognizer.isRecognitionAvailable(activity)) return null;
            Dictation d = new Dictation(activity, over, done);
            d.recognizer = SpeechRecognizer.createSpeechRecognizer(activity, GOOGLE);
            d.recognizer.setRecognitionListener(d);
            activity.getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            d.listen();
            return d;
        } catch (RuntimeException ex) {
            Log.e(TAG, "cannot listen", ex);
            return null;
        }
    }

    private void listen() {
        recognizer.startListening(new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                // Asks it to listen on through pauses; not all versions do.
                .putExtra("android.speech.extra.DICTATION_MODE", true)
                .putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 10_000)
                .putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 10_000));
    }

    private void show() {
        String words = (all + " " + partial).trim();
        heard.setText(words.isEmpty() ? "Listening\u2026" : words);
    }

    private static String first(Bundle results) {
        ArrayList<String> found = results.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
        return found == null || found.isEmpty() ? "" : found.get(0);
    }

    /** Ends the listening and hands over what was heard. Safe to call again. */
    void stop() {
        if (recognizer == null) return;
        clock.removeCallbacks(again);
        recognizer.destroy();
        // A moment later, so that a closing beep is not heard either.
        clock.removeCallbacks(unmute);
        clock.postDelayed(unmute, 500);
        recognizer = null;
        activity.getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        View parent = (View) bar.getParent();
        if (parent != null) ((FrameLayout) parent).removeView(bar);
        String words = (all + " " + partial).trim();
        if (!words.isEmpty()) done.accept(words);
    }

    @Override
    public void onResults(Bundle results) {
        if (recognizer == null) return;
        mute();
        String words = first(results);
        if (!words.isEmpty()) {
            all.append(all.length() == 0 ? "" : " ").append(words);
            failures = 0;
        } else if (++failures >= 8) {
            stop();
            return;
        }
        partial = "";
        show();
        clock.postDelayed(again, 300);
    }

    @Override
    public void onPartialResults(Bundle results) {
        partial = first(results);
        show();
    }

    @Override
    public void onError(int error) {
        if (recognizer == null) return;
        Log.i(TAG, "error " + error);
        boolean quiet = error == SpeechRecognizer.ERROR_NO_MATCH || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT;
        if (quiet && ++failures < 8) {
            partial = "";
            mute();
            recognizer.cancel();
            clock.postDelayed(again, 300);
            return;
        }
        String why = error == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS
                ? "The Google app has not been allowed to use the microphone"
                : error == SpeechRecognizer.ERROR_NETWORK || error == SpeechRecognizer.ERROR_NETWORK_TIMEOUT
                ? "Google's recogniser needs the internet" : quiet ? "Nothing was heard" : "Google's recogniser stopped (error "
                + error + ")";
        android.widget.Toast.makeText(activity, why, android.widget.Toast.LENGTH_LONG).show();
        stop();
    }

    @Override
    public void onReadyForSpeech(Bundle params) {
        if (muted) {
            clock.removeCallbacks(unmute);
            clock.postDelayed(unmute, 600);
        }
    }

    @Override
    public void onBeginningOfSpeech() {
    }

    @Override
    public void onRmsChanged(float rms) {
    }

    @Override
    public void onBufferReceived(byte[] buffer) {
    }

    @Override
    public void onEndOfSpeech() {
        mute();
    }

    @Override
    public void onEvent(int type, Bundle params) {
    }
}
