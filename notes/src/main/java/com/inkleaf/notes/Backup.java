package com.inkleaf.notes;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

/**
 * Everything in one zip file the owner can keep anywhere. Restoring only adds what is missing:
 * nothing already on the tablet is changed.
 */
final class Backup {
    /** The only places a restore may write. */
    private static final Pattern ALLOWED =
            Pattern.compile("notebooks/n[0-9]+/[^/\\\\]+|pdfs/[^/\\\\]+|stickers/[^/\\\\]+|meta\\.properties");

    private static final long WEEK = 7L * 24 * 60 * 60 * 1000;
    private static final int COPIES = 4;

    /** The safety copies kept inside the app, oldest first. They are not part of a backup themselves. */
    static File[] copies(File root) {
        File[] found = new File(root, "weekly").listFiles((dir, name) -> name.matches("copy-[0-9]{13}\\.zip"));
        if (found == null) return new File[0];
        Arrays.sort(found);
        return found;
    }

    static long madeAt(File copy) {
        return Long.parseLong(copy.getName().substring(5, 18));
    }

    /** Makes this week's safety copy if it is due, and keeps the newest four. */
    static void keep(File root, long now) throws IOException {
        File[] have = copies(root);
        if (have.length > 0 && now - madeAt(have[have.length - 1]) < WEEK) return;
        // An emptied shelf must not push out the copies that still hold something.
        if (!holds(new File(root, "notebooks")) && !holds(new File(root, "pdfs"))) return;
        File dir = new File(root, "weekly"), part = new File(dir, "copy.part");
        dir.mkdirs();
        try (OutputStream out = new FileOutputStream(part)) {
            write(root, out);
        }
        if (!part.renameTo(new File(dir, "copy-" + now + ".zip"))) throw new IOException("cannot keep the copy");
        have = copies(root);
        for (int i = 0; i < have.length - COPIES; i++) have[i].delete();
    }

    private static boolean holds(File shelf) {
        String[] inside = shelf.list();
        return inside != null && inside.length > 0;
    }

    static void write(File root, OutputStream out) throws IOException {
        try (ZipOutputStream zip = new ZipOutputStream(out)) {
            for (String name : new String[]{"notebooks", "pdfs", "stickers", "meta.properties"}) {
                add(zip, new File(root, name), name);
            }
        }
    }

    private static void add(ZipOutputStream zip, File f, String name) throws IOException {
        if (f.isDirectory()) {
            File[] inside = f.listFiles();
            if (inside != null) for (File child : inside) add(zip, child, name + "/" + child.getName());
        } else if (f.isFile() && ALLOWED.matcher(name).matches() && !name.endsWith(".part")) {
            zip.putNextEntry(new ZipEntry(name));
            try (InputStream in = new FileInputStream(f)) {
                copy(in, zip);
            }
            zip.closeEntry();
        }
    }

    /** Returns how many notebooks and PDFs were brought back. */
    static int restore(InputStream from, File root) throws IOException {
        File room = new File(root, "restoring");
        clear(room);
        try {
            try (ZipInputStream zip = new ZipInputStream(from)) {
                for (ZipEntry e; (e = zip.getNextEntry()) != null; ) {
                    String name = e.getName();
                    if (e.isDirectory() || !ALLOWED.matcher(name).matches() || name.endsWith("/..")
                            || name.endsWith("/.") || name.contains("/../")) continue;
                    File to = new File(room, name);
                    to.getParentFile().mkdirs();
                    try (OutputStream out = new FileOutputStream(to)) {
                        copy(zip, out);
                    }
                }
                // Read to the very end, so that a sealed file is checked all the way through.
                byte[] rest = new byte[4096];
                while (from.read(rest) > 0) { }
            }
            Set<String> brought = new LinkedHashSet<>();
            int count = 0;
            for (String shelf : new String[]{"notebooks", "pdfs", "stickers"}) {
                File[] items = new File(room, shelf).listFiles();
                if (items == null) continue;
                new File(root, shelf).mkdirs();
                for (File item : items) {
                    File to = new File(new File(root, shelf), item.getName());
                    // A notebook waiting in Recently deleted is still here.
                    if (to.exists() || new File(new File(root, "trash"), item.getName()).isDirectory()) continue;
                    if (!item.renameTo(to)) throw new IOException("cannot restore " + item.getName());
                    if (!shelf.equals("stickers")) {
                        brought.add(item.getName());
                        count++;
                    }
                }
            }
            Meta theirs = new Meta(room), mine = new Meta(root);
            for (String key : theirs.all.stringPropertyNames()) {
                int dot = key.indexOf('.');
                boolean wanted = key.startsWith("made.") || key.equals("pin") && !mine.hasPin()
                        || dot > 0 && brought.contains(key.substring(dot + 1));
                if (wanted) mine.all.setProperty(key, theirs.all.getProperty(key));
            }
            mine.save();
            return count;
        } finally {
            clear(room);
        }
    }

    private static void clear(File f) {
        File[] inside = f.listFiles();
        if (inside != null) for (File child : inside) clear(child);
        f.delete();
    }

    private static void copy(InputStream in, OutputStream out) throws IOException {
        byte[] buffer = new byte[64 * 1024];
        for (int n; (n = in.read(buffer)) > 0; ) out.write(buffer, 0, n);
    }
}
