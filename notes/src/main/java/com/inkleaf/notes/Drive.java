package com.inkleaf.notes;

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

/**
 * Google sign-in (OAuth device flow) and the few Drive calls the app needs, over plain HTTPS.
 * Everything here blocks, so call it from a background thread.
 */
final class Drive {
    private static final String SCOPE = "https://www.googleapis.com/auth/drive.file";
    private static final String TOKEN_URL = "https://oauth2.googleapis.com/token";
    private static final String FILES = "https://www.googleapis.com/drive/v3/files";
    private static final String UPLOAD = "https://www.googleapis.com/upload/drive/v3/files";
    private static final String FOLDER_TYPE = "application/vnd.google-apps.folder";

    /** The saved sign-in no longer works; the owner has to sign in again. */
    static final class SignedOut extends IOException {
        SignedOut() {
            super("Signed out. Please sign in again (Google asks for this every 7 days).");
        }
    }

    static final class Code {
        String deviceCode, userCode, url;
        int interval, expiresIn;
    }

    private final Vault tokens;
    private String access;
    private long accessExpiry;

    Drive(Vault tokens) {
        this.tokens = tokens;
    }

    boolean signedIn() {
        return tokens.load() != null;
    }

    void signOut() {
        access = null;
        tokens.clear();
    }

    // Sign-in

    Code requestCode() throws IOException, JSONException {
        JSONObject r = json(form("https://oauth2.googleapis.com/device/code",
                "client_id", Secrets.CLIENT_ID, "scope", SCOPE));
        Code c = new Code();
        c.deviceCode = r.getString("device_code");
        c.userCode = r.getString("user_code");
        c.url = r.getString("verification_url");
        c.interval = r.optInt("interval", 5);
        c.expiresIn = r.optInt("expires_in", 1800);
        return c;
    }

    interface Stop { boolean now(); }

    /** Waits until the code has been entered on another device. Returns false if stopped. */
    boolean awaitSignIn(Code code, Stop stop) throws IOException, JSONException, InterruptedException {
        long end = System.currentTimeMillis() + code.expiresIn * 1000L;
        int interval = code.interval;
        while (System.currentTimeMillis() < end) {
            for (int i = 0; i < interval * 4; i++) {
                if (stop.now()) return false;
                Thread.sleep(250);
            }
            Reply reply;
            try {
                reply = form(TOKEN_URL, "client_id", Secrets.CLIENT_ID, "client_secret", Secrets.CLIENT_SECRET,
                        "device_code", code.deviceCode, "grant_type", "urn:ietf:params:oauth:grant-type:device_code");
            } catch (IOException ex) {
                continue; // The network dropped for a moment; keep waiting.
            }
            JSONObject r = new JSONObject(reply.text());
            String error = r.optString("error");
            if (error.equals("authorization_pending")) continue;
            if (error.equals("slow_down")) {
                interval += 5;
                continue;
            }
            if (error.equals("access_denied")) throw new IOException("Access was declined on the sign-in page.");
            if (!error.isEmpty()) throw new IOException("Sign-in failed: " + error + " " + r.optString("error_description"));
            // Google lets the person untick a permission; without Drive nothing else would work.
            if (!r.optString("scope").contains(SCOPE)) {
                throw new IOException("Drive access wasn't allowed. Sign in again and tick the Drive box.");
            }
            tokens.save(r.getString("refresh_token"));
            remember(r);
            return true;
        }
        throw new IOException("The code expired. Press Sign in to get a new one.");
    }

    private void remember(JSONObject r) throws JSONException {
        access = r.getString("access_token");
        accessExpiry = System.currentTimeMillis() + r.optInt("expires_in", 3600) * 1000L;
    }

    private String accessToken() throws IOException, JSONException {
        if (access != null && System.currentTimeMillis() < accessExpiry - 60_000) return access;
        String refresh = tokens.load();
        if (refresh == null) throw new SignedOut();
        Reply reply = form(TOKEN_URL, "client_id", Secrets.CLIENT_ID, "client_secret", Secrets.CLIENT_SECRET,
                "refresh_token", refresh, "grant_type", "refresh_token");
        JSONObject r = new JSONObject(reply.text());
        if (r.optString("error").equals("invalid_grant")) {
            signOut();
            throw new SignedOut();
        }
        if (!r.has("access_token")) throw new IOException(describe(reply));
        remember(r);
        return access;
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
        String q = "'" + parent + "' in parents and trashed=false and mimeType='application/zip'";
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

    private static Reply form(String url, String... pairs) throws IOException {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < pairs.length; i += 2) {
            if (i > 0) b.append('&');
            b.append(encode(pairs[i])).append('=').append(encode(pairs[i + 1]));
        }
        HttpURLConnection c = open("POST", url);
        write(c, "application/x-www-form-urlencoded", b.toString().getBytes(StandardCharsets.UTF_8));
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
