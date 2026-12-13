package com.inkleaf.notes;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import com.google.mlkit.common.model.DownloadConditions;
import com.google.mlkit.common.model.RemoteModelManager;
import com.google.mlkit.nl.translate.TranslateLanguage;
import com.google.mlkit.nl.translate.TranslateRemoteModel;
import com.google.mlkit.nl.translate.Translation;
import com.google.mlkit.nl.translate.TranslatorOptions;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

/**
 * Translation. A pair of languages that are both on the tablet (English always is) is translated there by
 * Google's ML Kit; anything else goes to MyMemory's free online service. Nothing is downloaded unless asked.
 */
final class Translator {
    private static final String TAG = "InkleafTranslate";
    static final String ENGLISH = "en";
    private static final String ONLINE = "https://api.mymemory.translated.net/get";
    private static final Handler main = new Handler(Looper.getMainLooper());

    private Translator() {
    }

    /** Every language offered, English first, the rest by name. */
    static List<String> languages() {
        List<String> codes = new ArrayList<>(TranslateLanguage.getAllLanguages());
        codes.remove(ENGLISH);
        Collections.sort(codes, (a, b) -> name(a).compareTo(name(b)));
        codes.add(0, ENGLISH);
        return codes;
    }

    static String name(String code) {
        if (code.equals("tl")) return "Filipino";
        return new Locale(code).getDisplayLanguage(Locale.ENGLISH);
    }

    static void downloaded(Context context, Consumer<Set<String>> done) {
        try {
            Reader.start(context);
            RemoteModelManager.getInstance().getDownloadedModels(TranslateRemoteModel.class)
                    .addOnSuccessListener(models -> {
                        Set<String> codes = new HashSet<>();
                        for (TranslateRemoteModel m : models) codes.add(m.getLanguage());
                        Log.i(TAG, "on the tablet: " + codes);
                        codes.add(ENGLISH);
                        done.accept(codes);
                    })
                    .addOnFailureListener(e -> {
                        Log.e(TAG, "listing", e);
                        done.accept(new HashSet<>(Collections.singleton(ENGLISH)));
                    });
        } catch (Exception | LinkageError ex) {
            Log.e(TAG, "listing", ex);
            done.accept(new HashSet<>(Collections.singleton(ENGLISH)));
        }
    }

    static void download(Context context, String code, Runnable done, Consumer<String> failed) {
        try {
            Reader.start(context);
            RemoteModelManager.getInstance()
                    .download(new TranslateRemoteModel.Builder(code).build(), new DownloadConditions.Builder().build())
                    .addOnSuccessListener(v -> done.run())
                    .addOnFailureListener(e -> fail(failed, name(code) + " did not download", e));
        } catch (Exception | LinkageError ex) {
            fail(failed, name(code) + " did not download", ex);
        }
    }

    static void delete(Context context, String code, Runnable done, Consumer<String> failed) {
        try {
            Reader.start(context);
            RemoteModelManager.getInstance().deleteDownloadedModel(new TranslateRemoteModel.Builder(code).build())
                    .addOnSuccessListener(v -> done.run())
                    .addOnFailureListener(e -> fail(failed, name(code) + " could not be deleted", e));
        } catch (Exception | LinkageError ex) {
            fail(failed, name(code) + " could not be deleted", ex);
        }
    }

    /** {@code done} gets the translation and whether it was made online; both answers come on the main thread. */
    static void translate(Context context, String text, String from, String to, BiConsumer<String, Boolean> done,
                          Consumer<String> failed) {
        downloaded(context, here -> {
            if (here.contains(from) && here.contains(to)) onTablet(text, from, to, done, failed);
            else online(text, from, to, done, failed);
        });
    }

    private static void onTablet(String text, String from, String to, BiConsumer<String, Boolean> done,
                                 Consumer<String> failed) {
        try {
            com.google.mlkit.nl.translate.Translator engine = Translation.getClient(
                    new TranslatorOptions.Builder().setSourceLanguage(from).setTargetLanguage(to).build());
            lines(engine, text.split("\n", -1), new ArrayList<>(), out -> {
                engine.close();
                done.accept(String.join("\n", out), false);
            }, e -> {
                engine.close();
                Log.e(TAG, "on the tablet", e);
                online(text, from, to, done, failed);
            });
        } catch (Exception | LinkageError ex) {
            Log.e(TAG, "the translator did not start", ex);
            online(text, from, to, done, failed);
        }
    }

    /** Line by line, so that the lines stay as they were. */
    private static void lines(com.google.mlkit.nl.translate.Translator engine, String[] all, List<String> out,
                              Consumer<List<String>> done, Consumer<Exception> failed) {
        if (out.size() >= all.length) {
            done.accept(out);
            return;
        }
        String line = all[out.size()];
        if (line.trim().isEmpty()) {
            out.add("");
            lines(engine, all, out, done, failed);
            return;
        }
        engine.translate(line).addOnSuccessListener(t -> {
            out.add(t);
            lines(engine, all, out, done, failed);
        }).addOnFailureListener(failed::accept);
    }

    private static void online(String text, String from, String to, BiConsumer<String, Boolean> done,
                               Consumer<String> failed) {
        new Thread(() -> {
            try {
                List<String> out = new ArrayList<>();
                for (String line : text.split("\n", -1)) {
                    StringBuilder whole = new StringBuilder();
                    for (String piece : Chunks.split(line, 450)) {
                        if (whole.length() > 0) whole.append(' ');
                        whole.append(ask(piece, service(from) + "|" + service(to)));
                    }
                    out.add(whole.toString());
                }
                main.post(() -> done.accept(String.join("\n", out), true));
            } catch (Refused ex) {
                Log.e(TAG, "refused: " + ex.getMessage());
                main.post(() -> failed.accept("The free online service will not take more just now "
                        + "(it has a daily limit). Try later, or download the language."));
            } catch (Exception ex) {
                Log.e(TAG, "online", ex);
                main.post(() -> failed.accept("Could not reach the online translator. Check the internet connection."));
            }
        }, "translate").start();
    }

    private static String service(String code) {
        return code.equals("zh") ? "zh-CN" : code;
    }

    private static final class Refused extends IOException {
        Refused(String why) {
            super(why);
        }
    }

    /** One piece of text. Sent in the body of the request, with nothing to say who is asking. */
    private static String ask(String piece, String pair) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(ONLINE).openConnection();
        try {
            c.setConnectTimeout(10000);
            c.setReadTimeout(20000);
            c.setDoOutput(true);
            c.setRequestProperty("User-Agent", "Inkleaf");
            c.setRequestProperty("Content-Type", "application/x-www-form-urlencoded");
            c.getOutputStream().write(("q=" + URLEncoder.encode(piece, "UTF-8")
                    + "&langpair=" + URLEncoder.encode(pair, "UTF-8")).getBytes("US-ASCII"));
            int status = c.getResponseCode();
            if (status == 429 || status == 403) throw new Refused("http " + status);
            if (status != 200) throw new IOException("http " + status);
            ByteArrayOutputStream body = new ByteArrayOutputStream();
            try (InputStream in = c.getInputStream()) {
                byte[] some = new byte[4096];
                for (int n; (n = in.read(some)) > 0; ) body.write(some, 0, n);
            }
            JSONObject reply = new JSONObject(body.toString("UTF-8"));
            String text = reply.getJSONObject("responseData").optString("translatedText");
            if (reply.optInt("responseStatus") != 200 || text.startsWith("MYMEMORY WARNING")) {
                throw new Refused(reply.optString("responseStatus") + " " + reply.optString("responseDetails"));
            }
            // Its memory of other people's translations can be odd for short phrases: prefer its machine's.
            JSONArray matches = reply.optJSONArray("matches");
            for (int i = 0; matches != null && i < matches.length(); i++) {
                JSONObject m = matches.getJSONObject(i);
                if (m.optString("created-by").startsWith("MT") && m.optString("segment").equalsIgnoreCase(piece)) {
                    text = m.optString("translation", text);
                    break;
                }
            }
            return text.replace("&#39;", "'").replace("&quot;", "\"").replace("&lt;", "<").replace("&gt;", ">")
                    .replace("&amp;", "&");
        } finally {
            c.disconnect();
        }
    }

    private static void fail(Consumer<String> failed, String words, Throwable why) {
        Log.e(TAG, words, why);
        failed.accept(words);
    }
}
