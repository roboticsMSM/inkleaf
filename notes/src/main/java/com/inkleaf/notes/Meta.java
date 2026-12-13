package com.inkleaf.notes;

import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;
import java.util.TreeSet;

/**
 * What is remembered about notebooks and PDFs besides their contents: favourites, folders and
 * locks, kept in meta.properties under each one's file name.
 */
final class Meta {
    private static final String[] KINDS = {"fav.", "folder.", "lock.", "tags."};
    private final File file;
    final Properties all = new Properties();

    Meta(File root) {
        file = new File(root, "meta.properties");
        if (!file.exists()) return;
        try (Reader in = new InputStreamReader(Files.newInputStream(file.toPath()), StandardCharsets.UTF_8)) {
            all.load(in);
        } catch (IOException | IllegalArgumentException damaged) {
            // Only the sorting into folders is lost; the notes themselves are elsewhere.
        }
    }

    void save() throws IOException {
        File part = new File(file.getPath() + ".part");
        try (Writer out = new OutputStreamWriter(Files.newOutputStream(part.toPath()), StandardCharsets.UTF_8)) {
            all.store(out, null);
        }
        Files.move(part.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING);
    }

    boolean favourite(String key) {
        return all.containsKey("fav." + key);
    }

    void favourite(String key, boolean on) {
        set("fav." + key, on ? "1" : null);
    }

    boolean locked(String key) {
        return all.containsKey("lock." + key);
    }

    void locked(String key, boolean on) {
        set("lock." + key, on ? "1" : null);
    }

    /** The folder's name, or "" for none. */
    String folder(String key) {
        return all.getProperty("folder." + key, "");
    }

    void folder(String key, String name) {
        set("folder." + key, name.isEmpty() ? null : name);
    }

    private void set(String key, String value) {
        if (value == null) all.remove(key);
        else all.setProperty(key, value);
    }

    /** The item's tags, as typed, in order. */
    List<String> tags(String key) {
        List<String> out = new ArrayList<>();
        for (String t : all.getProperty("tags." + key, "").split(",")) if (!t.trim().isEmpty()) out.add(t.trim());
        return out;
    }

    void tags(String key, List<String> tags) {
        TreeSet<String> clean = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        for (String t : tags) {
            String one = t.replace(',', ' ').trim();
            if (!one.isEmpty()) clean.add(one);
        }
        set("tags." + key, clean.isEmpty() ? null : String.join(",", clean));
    }

    /** Every tag in use, in name order. */
    List<String> allTags() {
        TreeSet<String> out = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        for (String k : all.stringPropertyNames()) {
            if (k.startsWith("tags.") && !k.startsWith("tags.trash/")) out.addAll(tags(k.substring(5)));
        }
        return new ArrayList<>(out);
    }

    /** Folders that were made, or have something in them, in name order. */
    List<String> folders() {
        TreeSet<String> out = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        for (String k : all.stringPropertyNames()) {
            if (k.startsWith("made.")) out.add(k.substring(5));
            else if (k.startsWith("folder.")) out.add(all.getProperty(k));
        }
        return new ArrayList<>(out);
    }

    void makeFolder(String name) {
        all.setProperty("made." + name, "1");
    }

    /** Takes the folder away; what was in it stays, in no folder. */
    void removeFolder(String name) {
        all.remove("made." + name);
        for (String k : all.stringPropertyNames()) {
            if (k.startsWith("folder.") && all.getProperty(k).equals(name)) all.remove(k);
        }
    }

    void renameFolder(String from, String to) {
        for (String k : all.stringPropertyNames()) {
            if (k.startsWith("folder.") && all.getProperty(k).equals(from)) all.setProperty(k, to);
        }
        all.remove("made." + from);
        makeFolder(to);
    }

    /** A file was renamed or moved: what is remembered goes with it. */
    void move(String from, String to) {
        for (String kind : KINDS) {
            Object value = all.remove(kind + from);
            if (value != null) all.put(kind + to, value);
        }
    }

    /** Something is gone for good: drop what was remembered about it. */
    void forget(String key) {
        for (String kind : KINDS) all.remove(kind + key);
    }

    // ---- The lock's number ----

    boolean hasPin() {
        return all.containsKey("pin");
    }

    void pin(String digits) {
        byte[] salt = new byte[16];
        new SecureRandom().nextBytes(salt);
        all.setProperty("pin", hex(salt) + ":" + hash(hex(salt), digits));
    }

    boolean pinIs(String digits) {
        String[] kept = all.getProperty("pin", ":").split(":", 2);
        return kept.length == 2 && !kept[1].isEmpty() && kept[1].equals(hash(kept[0], digits));
    }

    private static String hash(String salt, String digits) {
        try {
            MessageDigest sha = MessageDigest.getInstance("SHA-256");
            byte[] h = (salt + digits).getBytes(StandardCharsets.UTF_8);
            for (int i = 0; i < 2000; i++) h = sha.digest(h);
            return hex(h);
        } catch (NoSuchAlgorithmException never) {
            throw new IllegalStateException(never);
        }
    }

    private static String hex(byte[] bytes) {
        StringBuilder s = new StringBuilder();
        for (byte b : bytes) s.append(String.format("%02x", b & 255));
        return s.toString();
    }
}
