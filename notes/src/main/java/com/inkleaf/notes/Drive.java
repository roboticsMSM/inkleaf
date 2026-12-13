package com.inkleaf.notes;

import android.accounts.Account;
import android.accounts.AccountManager;
import android.accounts.AuthenticatorException;
import android.accounts.OperationCanceledException;
import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Bundle;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.concurrent.TimeUnit;

/**
 * One-tap sign-in with a Google account already on the tablet, and the few Drive calls the app needs.
 * There is no secret in the app: Google (through Google services or microG) only hands out a token when
 * the package name and signing key are registered as an Android client in the Cloud project.
 * Everything here blocks, so call it from a background thread.
 */
final class Drive {
    private static final String SCOPE = "https://www.googleapis.com/auth/drive.file";
    private static final String TYPE = "com.google";
    private static final String FILES = "https://www.googleapis.com/drive/v3/files";
    private static final String UPLOAD = "https://www.googleapis.com/upload/drive/v3/files";
    private static final String FOLDER_TYPE = "application/vnd.google-apps.folder";

    /** The saved sign-in no longer works; the owner has to sign in again. */
    static final class SignedOut extends IOException {
        SignedOut() {
            super("Signed out. Please sign in to Google Drive again.");
        }
    }

    private final Context context;
    private final SharedPreferences prefs;
    private String access;
    private long accessExpiry;

    Drive(Context context) {
        this.context = context;
        prefs = context.getSharedPreferences("account", Context.MODE_PRIVATE);
    }

    boolean signedIn() {
        return prefs.getString("name", null) != null;
    }

    void signOut() {
        access = null;
        prefs.edit().clear().apply();
    }

    // Sign-in

    /** The system's own "choose an account" pop-up. */
    static Intent chooser() {
        return AccountManager.newChooseAccountIntent(null, null, new String[]{TYPE}, null, null, null, null);
    }

    /** Asks for permission for this account, and remembers it only if it is given. */
    void signIn(String name) throws IOException {
        access = token(name);
        accessExpiry = System.currentTimeMillis() + 30 * 60_000;
        prefs.edit().putString("name", name).apply();
    }

    private String accessToken() throws IOException {
        if (access != null && System.currentTimeMillis() < accessExpiry) return access;
        String name = prefs.getString("name", null);
        if (name == null) throw new SignedOut();
        access = token(name);
        accessExpiry = System.currentTimeMillis() + 30 * 60_000;
        return access;
    }

    private String token(String name) throws IOException {
        AccountManager manager = AccountManager.get(context);
        Account account = new Account(name, TYPE);
        String first = ask(manager, account);
        // The system may hand back an old token, so throw it away and ask once more.
        manager.invalidateAuthToken(TYPE, first);
        return ask(manager, account);
    }

    private String ask(AccountManager manager, Account account) throws IOException {
        String scope = "oauth2:" + SCOPE;
        try {
            // With an activity, Google's permission pop-up appears by itself when it is needed.
            Bundle result = context instanceof Activity
                    ? manager.getAuthToken(account, scope, null, (Activity) context, null, null)
                            .getResult(3, TimeUnit.MINUTES)
                    : manager.getAuthToken(account, scope, null, false, null, null).getResult(1, TimeUnit.MINUTES);
            String token = result.getString(AccountManager.KEY_AUTHTOKEN);
            if (token == null) throw new SignedOut();
            return token;
        } catch (OperationCanceledException ex) {
            throw new IOException("Sign-in was cancelled.", ex);
        } catch (AuthenticatorException ex) {
            throw new IOException("Google would not sign in: " + ex.getMessage(), ex);
        }
    }

    // Files

    /** The id of the app's folder, creating it the first time. The app only ever sees its own files. */
    String folder(String name) throws IOException, JSONException {
        String q = "name='" + name + "' and mimeType='" + FOLDER_TYPE + "' and trashed=false";
        JSONArray found = json(send("GET", FILES + "?fields=files(id)&q=" + encode(q), null, null))
                .getJSONArray("files");
        if (found.length() > 0) return found.getJSONObject(0).getString("id");
        JSONObject meta = new JSONObject().put("name", name).put("mimeType", FOLDER_TYPE);
        return json(send("POST", FILES + "?fields=id", "application/json; charset=UTF-8",
                meta.toString().getBytes(StandardCharsets.UTF_8))).getString("id");
    }

    /**
     * Uploads a file and returns its id. When {@code convertTo} is given, Drive converts the upload
     * into that Google format.
     */
    String upload(File file, String name, String type, String convertTo, String parent)
            throws IOException, JSONException {
        JSONObject meta = new JSONObject().put("name", name).put("parents", new JSONArray().put(parent));
        if (convertTo != null) meta.put("mimeType", convertTo);
        HttpURLConnection c = open("POST", UPLOAD + "?uploadType=resumable&fields=id");
        c.setRequestProperty("Authorization", "Bearer " + accessToken());
        c.setRequestProperty("X-Upload-Content-Type", type);
        c.setRequestProperty("X-Upload-Content-Length", String.valueOf(file.length()));
        write(c, "application/json; charset=UTF-8", meta.toString().getBytes(StandardCharsets.UTF_8));
        Reply start = reply(c);
        String session = c.getHeaderField("Location");
        if (start.status != 200 || session == null) throw new IOException(describe(start));

        HttpURLConnection put = open("PUT", session);
        put.setRequestProperty("Content-Type", type);
        put.setDoOutput(true);
        put.setFixedLengthStreamingMode(file.length());
        try (OutputStream out = put.getOutputStream()) {
            Files.copy(file.toPath(), out);
        }
        return json(reply(put)).getString("id");
    }

    void download(String id, File to) throws IOException, JSONException {
        fetch(FILES + "/" + id + "?alt=media", to);
    }

    /** Saves a converted Google document as a PDF. Google limits these exports to 10 MB. */
    void exportPdf(String id, File to) throws IOException, JSONException {
        fetch(FILES + "/" + id + "/export?mimeType=application%2Fpdf", to);
    }

    /** Permanently removes a file the app made itself (used for temporary conversions). */
    void delete(String id) throws IOException, JSONException {
        Reply r = send("DELETE", FILES + "/" + id, null, null);
        if (r.status >= 300) throw new IOException(describe(r));
    }

    /** The newest backup in the app's folder as {id, name}, or null when there is none. */
    String[] newest(String parent) throws IOException, JSONException {
        // Encrypted backups, and the plain zips that older versions made.
        String q = "'" + parent + "' in parents and trashed=false and name contains 'inkleaf-backup-'";
        JSONArray found = json(send("GET", FILES + "?fields=files(id,name)&orderBy=createdTime%20desc&pageSize=1&q="
                + encode(q), null, null)).getJSONArray("files");
        if (found.length() == 0) return null;
        JSONObject f = found.getJSONObject(0);
        return new String[]{f.getString("id"), f.getString("name")};
    }

    // HTTP

    private static final class Reply {
        int status;
        byte[] body;

        String text() {
            return new String(body, StandardCharsets.UTF_8);
        }
    }

    private void fetch(String url, File to) throws IOException, JSONException {
        HttpURLConnection c = open("GET", url);
        c.setRequestProperty("Authorization", "Bearer " + accessToken());
        if (c.getResponseCode() != 200) throw new IOException(describe(reply(c)));
        try (InputStream in = c.getInputStream(); FileOutputStream out = new FileOutputStream(to)) {
            copy(in, out);
        }
    }

    private Reply send(String method, String url, String type, byte[] body) throws IOException, JSONException {
        HttpURLConnection c = open(method, url);
        c.setRequestProperty("Authorization", "Bearer " + accessToken());
        if (body != null) write(c, type, body);
        return reply(c);
    }

    private static HttpURLConnection open(String method, String url) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setRequestMethod(method);
        c.setConnectTimeout(20_000);
        c.setReadTimeout(120_000);
        return c;
    }

    private static void write(HttpURLConnection c, String type, byte[] body) throws IOException {
        c.setRequestProperty("Content-Type", type);
        c.setDoOutput(true);
        try (OutputStream out = c.getOutputStream()) {
            out.write(body);
        }
    }

    private static Reply reply(HttpURLConnection c) throws IOException {
        Reply r = new Reply();
        r.status = c.getResponseCode();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (InputStream in = r.status < 400 ? c.getInputStream() : c.getErrorStream()) {
            if (in != null) copy(in, out);
        }
        r.body = out.toByteArray();
        return r;
    }

    private static void copy(InputStream in, OutputStream out) throws IOException {
        byte[] buffer = new byte[16 * 1024];
        for (int n; (n = in.read(buffer)) > 0; ) out.write(buffer, 0, n);
    }

    private static JSONObject json(Reply r) throws IOException, JSONException {
        if (r.status >= 300) throw new IOException(describe(r));
        return new JSONObject(r.text());
    }

    /** Google's own explanation of a failure, when it sends one. */
    private static String describe(Reply r) {
        try {
            JSONObject o = new JSONObject(r.text());
            JSONObject error = o.optJSONObject("error");
            String message = error != null ? error.optString("message")
                    : (o.optString("error") + " " + o.optString("error_description")).trim();
            if (!message.isEmpty()) return "Google says (" + r.status + "): " + message;
        } catch (JSONException notJson) {
            // Fall through to the status code.
        }
        return "Google returned error " + r.status;
    }

    private static String encode(String s) throws IOException {
        return URLEncoder.encode(s, "UTF-8");
    }
}
