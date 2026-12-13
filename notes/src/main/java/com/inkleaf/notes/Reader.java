package com.inkleaf.notes;

import android.content.Context;
import android.util.Log;

import androidx.work.Configuration;
import androidx.work.WorkManager;

import com.google.mlkit.common.MlKit;
import com.google.mlkit.common.model.DownloadConditions;
import com.google.mlkit.common.model.RemoteModelManager;
import com.google.mlkit.vision.digitalink.recognition.DigitalInkRecognition;
import com.google.mlkit.vision.digitalink.recognition.DigitalInkRecognitionModel;
import com.google.mlkit.vision.digitalink.recognition.DigitalInkRecognitionModelIdentifier;
import com.google.mlkit.vision.digitalink.recognition.DigitalInkRecognizer;
import com.google.mlkit.vision.digitalink.recognition.DigitalInkRecognizerOptions;
import com.google.mlkit.vision.digitalink.recognition.Ink;
import com.google.mlkit.vision.digitalink.recognition.RecognitionContext;
import com.google.mlkit.vision.digitalink.recognition.WritingArea;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * Reads handwriting on the tablet itself (Google's ML Kit digital ink, through microG's presence or
 * without it). The English model is fetched once; no writing is sent anywhere.
 */
final class Reader {
    private static final String TAG = "InkleafRead";
    private static DigitalInkRecognizer reader;

    private static boolean started;

    private Reader() {
    }

    /** Sets the library up, which its own start-up providers would otherwise do at every launch. */
    static void start(Context context) {
        if (started) return;
        Context app = context.getApplicationContext();
        WorkManager.initialize(app, new Configuration.Builder().build());
        MlKit.initialize(app);
        started = true;
    }

    /**
     * Reads each line of writing; {@code done} gets one text per line, on the main thread. {@code fetching}
     * runs first if the model has to be downloaded.
     */
    static void read(Context context, List<List<Stroke>> lines, Runnable fetching, Consumer<List<String>> done,
                     Consumer<String> failed) {
        try {
            start(context);
            if (reader != null) {
                next(lines, new ArrayList<>(), done, failed);
                return;
            }
            DigitalInkRecognitionModel model = DigitalInkRecognitionModel.builder(
                    DigitalInkRecognitionModelIdentifier.fromLanguageTag("en-US")).build();
            RemoteModelManager models = RemoteModelManager.getInstance();
            models.isModelDownloaded(model).addOnSuccessListener(here -> {
                Runnable ready = () -> {
                    reader = DigitalInkRecognition.getClient(DigitalInkRecognizerOptions.builder(model).build());
                    next(lines, new ArrayList<>(), done, failed);
                };
                if (here) {
                    ready.run();
                    return;
                }
                fetching.run();
                models.download(model, new DownloadConditions.Builder().build())
                        .addOnSuccessListener(v -> ready.run())
                        .addOnFailureListener(e -> fail(failed, "The handwriting model did not download", e));
            }).addOnFailureListener(e -> fail(failed, "The handwriting reader did not start", e));
        } catch (Exception | LinkageError ex) {
            fail(failed, "The handwriting reader did not start", ex);
        }
    }

    /** Lets the model out of memory; the next reading loads it again. */
    static void close() {
        if (reader != null) reader.close();
        reader = null;
    }

    private static void fail(Consumer<String> failed, String words, Throwable why) {
        Log.e(TAG, words, why);
        failed.accept(words);
    }

    /** One line after another, so that a whole notebook does not flood the reader. */
    private static void next(List<List<Stroke>> lines, List<String> read, Consumer<List<String>> done,
                             Consumer<String> failed) {
        if (read.size() >= lines.size()) {
            done.accept(read);
            return;
        }
        float left = Float.MAX_VALUE, top = Float.MAX_VALUE, right = 0, bottom = 0;
        for (Stroke s : lines.get(read.size())) {
            float[] b = s.bounds();
            left = Math.min(left, b[0]);
            top = Math.min(top, b[1]);
            right = Math.max(right, b[2]);
            bottom = Math.max(bottom, b[3]);
        }
        Ink.Builder ink = Ink.builder();
        for (Stroke s : lines.get(read.size())) {
            Ink.Stroke.Builder stroke = Ink.Stroke.builder();
            for (int i = 0; i < s.size(); i++) stroke.addPoint(Ink.Point.create(s.x(i) - left, s.y(i) - top));
            ink.addStroke(stroke.build());
        }
        RecognitionContext about = RecognitionContext.builder()
                .setWritingArea(new WritingArea(Math.max(1, right - left), Math.max(1, bottom - top)))
                .setPreContext("")
                .build();
        reader.recognize(ink.build(), about).addOnSuccessListener(result -> {
            read.add(result.getCandidates().isEmpty() ? "" : result.getCandidates().get(0).getText());
            next(lines, read, done, failed);
        }).addOnFailureListener(e -> fail(failed, "The writing could not be read", e));
    }
}
