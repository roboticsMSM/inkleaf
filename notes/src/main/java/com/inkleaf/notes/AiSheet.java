package com.inkleaf.notes;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.text.InputType;
import android.util.Base64;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * Questions about the page in view, sent to the Claude API with the owner's own key. Nothing is sent
 * until the owner has seen the price and said so.
 */
final class AiSheet {
    private static final String URL_ = "https://api.anthropic.com/v1/messages";
    private static final int WIDTH = 1060, HEIGHT = 1573;
    /** The last answer, so that closing its card by accident does not waste what was paid for it. */
    private static String last, lastFooter;
    private static boolean busy;

    private final Activity a;
    private final InkView ink;
    private final File folder;
    private final SharedPreferences prefs;
    private final Vault key;

    private AiSheet(Activity a, InkView ink, File folder) {
        this.a = a;
        this.ink = ink;
        this.folder = folder;
        prefs = a.getSharedPreferences("ai", Context.MODE_PRIVATE);
        key = new Vault(a, "claude");
    }

    static void open(Activity a, InkView ink, File folder) {
        AiSheet s = new AiSheet(a, ink, folder);
        if (s.key.load() == null) s.askForKey();
        else s.menu();
    }

    private Claude.Model model() {
        return Claude.model(prefs.getString("model", null));
    }

    private static String month() {
        return new SimpleDateFormat("yyyy-MM", Locale.US).format(new Date());
    }

    private double spent() {
        return Claude.spent(prefs.getString("month", ""), prefs.getFloat("spent", 0), month());
    }

    private Popover card(String heading, int width) {
        Popover p = Popover.show(a, null, width);
        p.panel.setPadding(Ui.dp(a, 20), Ui.dp(a, 16), Ui.dp(a, 20), Ui.dp(a, 10));
        p.panel.addView(Ui.text(a, heading, 19, Ui.TEXT, true));
        return p;
    }

    private void note(Popover p, String words, int color) {
        TextView t = Ui.text(a, words, 14, color, false);
        t.setPadding(0, Ui.dp(a, 8), 0, Ui.dp(a, 4));
        p.panel.addView(t);
    }

    private void line(Popover p, String words, int color, Runnable tapped) {
        TextView t = Ui.text(a, words, 15, color, false);
        t.setPadding(Ui.dp(a, 4), Ui.dp(a, 9), Ui.dp(a, 4), Ui.dp(a, 9));
        t.setOnClickListener(v -> {
            p.close();
            tapped.run();
        });
        Ui.pressable(t);
        p.panel.addView(t, new LinearLayout.LayoutParams(-1, -2));
    }

    private LinearLayout buttons(Popover p) {
        LinearLayout row = new LinearLayout(a);
        row.setGravity(Gravity.END);
        p.panel.addView(row);
        return row;
    }

    private void askForKey() {
        Popover p = card("Claude inside Inkleaf", 620);
        note(p, "This is paid. It uses the Claude API, which charges your Claude Console account for every "
                + "question (about 1 to 3 US cents a page with Sonnet). A Claude Pro plan does not pay for it; "
                + "for that, use \u201CSend to Claude\u201D instead.", Ui.DANGER);
        note(p, "Make a key at console.anthropic.com, under API keys, and paste it here. It stays on this tablet, "
                + "encrypted, and is left out of backups.", Ui.DIM);
        EditText field = Dialogs.field(a, "");
        field.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        field.setHint("sk-ant-\u2026");
        p.panel.addView(field, new LinearLayout.LayoutParams(-1, -2));
        Runnable save = () -> {
            String typed = field.getText().toString().trim();
            p.close();
            if (typed.isEmpty()) return;
            try {
                key.save(typed);
                menu();
            } catch (IllegalStateException ex) {
                say("The key could not be stored");
            }
        };
        LinearLayout row = buttons(p);
        row.addView(Dialogs.button(a, "Cancel", Ui.DIM, p::close));
        row.addView(Dialogs.button(a, "Save key", Ui.BLUE, save));
        // The keyboard takes the lower half of the screen: the card goes to the top, and its tick saves.
        ((android.widget.FrameLayout.LayoutParams) p.panel.getLayoutParams()).topMargin = Ui.dp(a, 6);
        field.setImeOptions(android.view.inputmethod.EditorInfo.IME_FLAG_NO_EXTRACT_UI
                | android.view.inputmethod.EditorInfo.IME_ACTION_DONE);
        field.setOnEditorActionListener((v, id, event) -> {
            if (id != android.view.inputmethod.EditorInfo.IME_ACTION_DONE) return false;
            save.run();
            return true;
        });
        Dialogs.focus(a, field);
    }

    private void menu() {
        Popover p = card("Ask Claude about this page", 360);
        note(p, "Paid. Spent this month: " + Claude.money(spent()), Ui.DIM);
        line(p, "Model: " + model().name + "  (tap to change)", Ui.BLUE, () -> {
            int i = 0;
            while (Claude.MODELS[i] != model()) i++;
            prefs.edit().putString("model", Claude.MODELS[(i + 1) % Claude.MODELS.length].id).apply();
            menu();
        });
        for (int i = 0; i < Claude.TASKS.length; i++) {
            final int task = i;
            line(p, Claude.TASKS[i], Ui.TEXT, () -> confirm(Claude.TASKS[task], Claude.prompt(task)));
        }
        line(p, "Ask my own question", Ui.TEXT, () -> Dialogs.ask(a, "Your question about this page", "",
                "Next", typed -> confirm("Your question", typed)));
        if (last != null) line(p, "Show the last answer", Ui.TEXT, () -> answer(last, lastFooter));
        line(p, "Remove my key", Ui.DANGER, () -> {
            key.clear();
            say("Key removed from this tablet");
        });
    }

    private void confirm(String heading, String question) {
        Claude.Model m = model();
        Popover p = card(heading, 380);
        note(p, "A picture of this page goes to Anthropic. With " + m.name + " it should cost about "
                + Claude.money(Claude.guess(m, WIDTH, HEIGHT)) + ". The real cost is shown with the answer.", Ui.DIM);
        LinearLayout row = buttons(p);
        row.addView(Dialogs.button(a, "Cancel", Ui.DIM, p::close));
        row.addView(Dialogs.button(a, "Send", Ui.BLUE, () -> {
            p.close();
            send(question, m);
        }));
    }

    private void send(String question, Claude.Model m) {
        if (busy) {
            say("Still waiting for the last answer");
            return;
        }
        busy = true;
        say("Asking Claude\u2026 this can take a minute");
        final int page = ink.currentPage();
        final String secret = key.load();
        // The ink on disk is brought up to date first; the wait itself must not hold up saving.
        ink.afterSaved(() -> new Thread(() -> {
            String said = null, trouble = null, footer = "";
            try {
                JSONObject reply = post(secret, body(question, m, Export.png(folder, page, WIDTH)), m);
                JSONObject usage = reply.getJSONObject("usage");
                Claude.Model used = Claude.model(reply.optString("model", m.id));
                double cost = Claude.dollars(used, usage.optLong("input_tokens")
                        + usage.optLong("cache_read_input_tokens") + usage.optLong("cache_creation_input_tokens"),
                        usage.optLong("output_tokens"));
                double total = spent() + cost;
                prefs.edit().putString("month", month()).putFloat("spent", (float) total).apply();
                footer = "This one: " + Claude.money(cost) + " (" + used.name + "). This month: "
                        + Claude.money(total) + ".";
                said = words(reply);
            } catch (IOException | JSONException | RuntimeException | OutOfMemoryError ex) {
                // The message never holds the key: it travels only in a request header.
                Log.w("Inkleaf", "Claude question failed: " + ex.getClass().getSimpleName());
                trouble = ex instanceof java.net.UnknownHostException ? "No internet connection."
                        : ex.getMessage() != null ? ex.getMessage() : "That did not work.";
            }
            final String answer = said, problem = trouble, under = footer;
            a.runOnUiThread(() -> {
                busy = false;
                if (answer != null) {
                    last = answer;
                    lastFooter = under;
                }
                if (a.isFinishing() || a.isDestroyed()) return;
                if (answer != null) answer(answer, under);
                else message(problem);
            });
        }).start());
    }

    private static JSONObject body(String question, Claude.Model m, byte[] png) throws JSONException {
        JSONObject image = new JSONObject().put("type", "image").put("source", new JSONObject()
                .put("type", "base64").put("media_type", "image/png")
                .put("data", Base64.encodeToString(png, Base64.NO_WRAP)));
        JSONObject text = new JSONObject().put("type", "text").put("text", question);
        JSONObject body = new JSONObject().put("model", m.id).put("max_tokens", 8000).put("system", Claude.SYSTEM)
                .put("output_config", new JSONObject().put("effort", "medium"))
                .put("messages", new JSONArray().put(new JSONObject().put("role", "user")
                        .put("content", new JSONArray().put(image).put(text))));
        // If a safety check turns a question down, another model is asked (drug notes can trip it).
        if (fallsBack(m)) body.put("fallbacks", "default");
        return body;
    }

    private static boolean fallsBack(Claude.Model m) {
        return !m.id.startsWith("claude-haiku");
    }

    private static JSONObject post(String secret, JSONObject body, Claude.Model m) throws IOException, JSONException {
        HttpURLConnection c = (HttpURLConnection) new URL(URL_).openConnection();
        c.setRequestMethod("POST");
        c.setConnectTimeout(20_000);
        c.setReadTimeout(300_000);
        c.setRequestProperty("x-api-key", secret);
        c.setRequestProperty("anthropic-version", "2026-10-21");
        if (fallsBack(m)) c.setRequestProperty("anthropic-beta", "server-side-fallback-2026-07-01");
        c.setRequestProperty("content-type", "application/json");
        c.setDoOutput(true);
        try (OutputStream out = c.getOutputStream()) {
            out.write(body.toString().getBytes(StandardCharsets.UTF_8));
        }
        int status = c.getResponseCode();
        ByteArrayOutputStream got = new ByteArrayOutputStream();
        try (InputStream in = status < 400 ? c.getInputStream() : c.getErrorStream()) {
            byte[] buffer = new byte[16 * 1024];
            if (in != null) for (int n; (n = in.read(buffer)) > 0; ) got.write(buffer, 0, n);
        }
        String text = new String(got.toByteArray(), StandardCharsets.UTF_8);
        if (status == 200) return new JSONObject(text);
        if (status == 401) throw new IOException("Anthropic did not accept the key. Remove it and paste it again.");
        String why = "";
        try {
            why = new JSONObject(text).getJSONObject("error").getString("message");
        } catch (JSONException notJson) {
            // The status alone will have to do.
        }
        throw new IOException("Claude said no (" + status + "). " + why);
    }

    private static String words(JSONObject reply) throws JSONException {
        StringBuilder out = new StringBuilder();
        JSONArray content = reply.getJSONArray("content");
        for (int i = 0; i < content.length(); i++) {
            JSONObject block = content.getJSONObject(i);
            if (block.optString("type").equals("text")) out.append(block.optString("text"));
        }
        String stop = reply.optString("stop_reason");
        if (stop.equals("refusal")) out.append("\n\n(Claude declined to answer this.)");
        if (stop.equals("max_tokens")) out.append("\n\n(The answer was cut off for length.)");
        return out.length() == 0 ? "(No answer came back.)" : out.toString().trim();
    }

    private void message(String words) {
        Popover p = card("Claude could not answer", 420);
        note(p, words, Ui.TEXT);
        buttons(p).addView(Dialogs.button(a, "Close", Ui.BLUE, p::close));
    }

    private void answer(String words, String footer) {
        Popover p = card("Claude", 560);
        ScrollView scroll = new ScrollView(a);
        TextView text = Ui.text(a, words, 15, Ui.TEXT, false);
        text.setTextIsSelectable(true);
        scroll.addView(text);
        LinearLayout.LayoutParams at = new LinearLayout.LayoutParams(-1, Ui.dp(a, 320));
        at.setMargins(0, Ui.dp(a, 10), 0, Ui.dp(a, 4));
        p.panel.addView(scroll, at);
        note(p, footer, Ui.DIM);
        LinearLayout row = buttons(p);
        row.addView(Dialogs.button(a, "Copy", Ui.TEXT, () -> {
            ((ClipboardManager) a.getSystemService(Context.CLIPBOARD_SERVICE))
                    .setPrimaryClip(ClipData.newPlainText("Claude", words));
            say("Copied");
        }));
        row.addView(Dialogs.button(a, "Put on the page", Ui.TEXT, () -> {
            p.close();
            put(words);
        }));
        row.addView(Dialogs.button(a, "Close", Ui.BLUE, p::close));
    }

    /** The answer as a text box, which can then be moved, edited or undone like any other. */
    private void put(String words) {
        TextBox t = new TextBox();
        t.width = 1000;
        t.size = 28;
        t.text = words;
        Stroke s = new Stroke();
        s.tool = Stroke.TEXT;
        s.color = 0xFF111111;
        s.payload = t.pack();
        float top = ink.viewTop() + 40;
        s.add(100, top, 0);
        s.add(100 + t.width, top + Brush.height(t), 0);
        ink.change(null, s);
    }

    private void say(String words) {
        Toast.makeText(a, words, Toast.LENGTH_SHORT).show();
    }
}
