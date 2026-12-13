package com.inkleaf.notes;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.PrintWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Everything the owner keeps, as plain files: notebooks/&lt;id&gt;/ and pdfs/. Deleting moves things to
 * trash/, from where they can be restored; only {@link #erase} removes anything for good.
 */
final class Library {
    /** Format version and the page width the coordinates are measured in. */
    static final String INK_HEADER = "inkleaf 2 1200";
    private static final String FIRST_HEADER = "inkleaf 1 1200";

    static final class Item {
        File file; // a notebook folder or a PDF file
        String name;
        boolean pdf;
        long modified;

        File ink() {
            return new File(file, "ink.txt");
        }
    }

    enum Shelf { ALL, NOTEBOOKS, PDFS, TRASH }

    private final File notebooks, pdfs, trash;

    Library(File root) {
        notebooks = new File(root, "notebooks");
        pdfs = new File(root, "pdfs");
        trash = new File(root, "trash");
        notebooks.mkdirs();
        pdfs.mkdirs();
        trash.mkdirs();
    }

    File pdfFolder() {
        return pdfs;
    }

    List<Item> list(Shelf shelf) {
        List<Item> out = new ArrayList<>();
        if (shelf == Shelf.TRASH) {
            add(out, trash);
        } else {
            if (shelf != Shelf.PDFS) add(out, notebooks);
            if (shelf != Shelf.NOTEBOOKS) add(out, pdfs);
        }
        out.sort(Comparator.comparingLong((Item i) -> i.modified).reversed());
        return out;
    }

    private void add(List<Item> out, File folder) {
        File[] files = folder.listFiles();
        if (files == null) return;
        for (File f : files) {
            boolean pdf = f.isFile() && f.getName().toLowerCase().endsWith(".pdf");
            if (pdf || f.isDirectory()) out.add(item(f));
        }
    }

    Item item(File f) {
        Item i = new Item();
        i.file = f;
        i.pdf = f.isFile();
        if (i.pdf) {
            i.name = f.getName().substring(0, f.getName().length() - 4);
            i.modified = f.lastModified();
        } else {
            i.name = "Notebook";
            try {
                i.name = new String(Files.readAllBytes(new File(f, "name.txt").toPath()), StandardCharsets.UTF_8).trim();
            } catch (IOException missing) {
                // Keep the default name.
            }
            File ink = i.ink();
            i.modified = ink.exists() ? ink.lastModified() : f.lastModified();
        }
        return i;
    }

    Item create(String name) throws IOException {
        long id = System.currentTimeMillis();
        File folder = new File(notebooks, "n" + id);
        while (folder.exists() || new File(trash, folder.getName()).exists()) folder = new File(notebooks, "n" + ++id);
        if (!folder.mkdirs()) throw new IOException("cannot create the notebook");
        Files.write(new File(folder, "name.txt").toPath(), name.getBytes(StandardCharsets.UTF_8));
        return item(folder);
    }

    /** A PDF's name is its file name, so renaming one never overwrites another. */
    File rename(Item item, String name) throws IOException {
        if (item.pdf) {
            File to = free(item.file.getParentFile(), name.replaceAll("[\\\\/]", "_"), ".pdf", item.file);
            if (!to.equals(item.file) && !item.file.renameTo(to)) throw new IOException("cannot rename");
            return to;
        } else {
            Files.write(new File(item.file, "name.txt").toPath(), name.getBytes(StandardCharsets.UTF_8));
            return item.file;
        }
    }

    static File free(File folder, String name, String ending, File self) {
        File f = new File(folder, name + ending);
        for (int i = 2; f.exists() && !f.equals(self); i++) f = new File(folder, name + " (" + i + ")" + ending);
        return f;
    }

    File delete(Item item) throws IOException {
        File to = item.pdf ? free(trash, item.name, ".pdf", null) : new File(trash, item.file.getName());
        if (!item.file.renameTo(to)) throw new IOException("cannot move to Recently deleted");
        return to;
    }

    /** Removes something in Recently deleted for good. Anything elsewhere is refused. */
    void erase(Item item) throws IOException {
        if (!trash.equals(item.file.getParentFile())) throw new IOException("not in Recently deleted");
        remove(item.file);
    }

    private static void remove(File f) throws IOException {
        File[] inside = f.listFiles();
        if (inside != null) for (File child : inside) remove(child);
        if (!f.delete() && f.exists()) throw new IOException("cannot delete " + f.getName());
    }

    File restore(Item item) throws IOException {
        File to = item.pdf ? free(pdfs, item.name, ".pdf", null) : new File(notebooks, item.file.getName());
        if (!item.file.renameTo(to)) throw new IOException("cannot restore");
        return to;
    }

    static List<Stroke> readInk(File file) throws IOException {
        List<Stroke> strokes = new ArrayList<>();
        if (!file.exists()) return strokes;
        try (BufferedReader in = new BufferedReader(
                new InputStreamReader(new FileInputStream(file), StandardCharsets.UTF_8))) {
            String header = in.readLine();
            if (header == null) return strokes;
            int format = header.equals(INK_HEADER) ? 2 : header.equals(FIRST_HEADER) ? 1 : 0;
            if (format == 0) throw new IOException("unknown ink format: " + header);
            for (String line; (line = in.readLine()) != null; ) strokes.add(Stroke.fromLine(line, format));
        }
        return strokes;
    }

    static void writeInk(File file, List<Stroke> strokes) throws IOException {
        // Written beside the file and then put in its place: an app stopped half way keeps the old writing.
        File part = new File(file.getPath() + ".part");
        try (PrintWriter out = new PrintWriter(part, "UTF-8")) {
            out.println(INK_HEADER);
            for (Stroke s : strokes) out.println(s.toLine());
            if (out.checkError()) throw new IOException("write error");
        }
        java.nio.file.Files.move(part.toPath(), file.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING,
                java.nio.file.StandardCopyOption.ATOMIC_MOVE);
    }
}
