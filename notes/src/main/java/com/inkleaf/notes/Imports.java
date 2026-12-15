package com.inkleaf.notes;

import android.content.Context;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.ImageDecoder;
import android.graphics.RectF;
import android.graphics.pdf.PdfDocument;
import android.net.Uri;
import android.provider.OpenableColumns;
import android.text.Layout;
import android.text.StaticLayout;
import android.text.TextPaint;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;

/**
 * Turns whatever arrives into pages of a notebook: PDFs as they are, pictures and text made into
 * PDFs. Everything is copied into the notebook's folder, so deleting the source breaks nothing.
 */
final class Imports {
    /** A kind of file that cannot be made into pages on the tablet. */
    static final class Unsupported extends IOException {
        Unsupported(String what) {
            super(what);
        }
    }

    /** The widths the tablet's own letters take, for laying out a .inkleaf file's text. */
    static NoteFile.Measure screen() {
        return new NoteFile.Measure() {
            private final TextPaint paint = new TextPaint(android.graphics.Paint.ANTI_ALIAS_FLAG
                    | android.graphics.Paint.SUBPIXEL_TEXT_FLAG);

            @Override
            public float width(String text, float size, boolean bold) {
                paint.setTextSize(size);
                paint.setTypeface(android.graphics.Typeface.create("sans-serif",
                        bold ? android.graphics.Typeface.BOLD : android.graphics.Typeface.NORMAL));
                return paint.measureText(text);
            }

            @Override
            public float line(float size) {
                TextBox one = new TextBox();
                one.size = size;
                one.text = "Ag";
                return Brush.height(one) - 24;
            }
        };
    }

    /** Whether a file is one of Inkleaf's own, which becomes a notebook rather than pages. */
    static boolean own(Context c, Uri uri) {
        return fullName(c, uri).toLowerCase().endsWith(".inkleaf");
    }

    static String nameOf(Context c, Uri uri) {
        String name = fullName(c, uri);
        int dot = name.lastIndexOf('.');
        return dot > 0 ? name.substring(0, dot) : name;
    }

    /** The file's name with its ending. */
    static String fullName(Context c, Uri uri) {
        String name = null;
        if ("content".equals(uri.getScheme())) {
            try (Cursor q = c.getContentResolver().query(uri, new String[]{OpenableColumns.DISPLAY_NAME},
                    null, null, null)) {
                if (q != null && q.moveToFirst()) name = q.getString(0);
            } catch (RuntimeException ignored) {
                // Some apps do not answer; the address will do.
            }
        }
        if (name == null) name = uri.getLastPathSegment();
        if (name == null) return "Document";
        return name.substring(name.lastIndexOf('/') + 1);
    }

    /** Adds one file's pages to the end of a notebook. Call away from the screen's thread. */
    static void add(Context c, Uri uri, String type, File folder, Book book) throws IOException {
        if (type == null) type = c.getContentResolver().getType(uri);
        String path = String.valueOf(uri.getPath()).toLowerCase();
        File to = next(folder);
        File part = new File(folder, to.getName() + ".part");
        try {
            if ("application/pdf".equals(type) || path.endsWith(".pdf")) {
                try (InputStream in = c.getContentResolver().openInputStream(uri);
                     OutputStream out = new FileOutputStream(part)) {
                    copy(in, out);
                }
            } else if (type != null && type.startsWith("image/")) {
                picture(c, uri, part);
            } else if (type != null && type.startsWith("text/")) {
                try (InputStream in = c.getContentResolver().openInputStream(uri)) {
                    text(read(in), part);
                }
            } else if (Office.of(fullName(c, uri)) != null) {
                convert(c, uri, fullName(c, uri), part);
            } else {
                throw new Unsupported(String.valueOf(type));
            }
            keep(part, to, book);
        } finally {
            part.delete();
        }
    }

    /** A Word, PowerPoint or Excel file, made into a PDF by Google Drive; nothing is left there. */
    private static void convert(Context c, Uri uri, String name, File to) throws IOException {
        Drive drive = CloudSheet.drive(c);
        if (!drive.signedIn()) throw new NeedsDrive();
        Office kind = Office.of(name);
        File original = new File(c.getCacheDir(), "office-" + name.replaceAll("[\\\\/]", "_"));
        try {
            try (InputStream in = c.getContentResolver().openInputStream(uri);
                 OutputStream out = new FileOutputStream(original)) {
                copy(in, out);
            }
            String id = drive.upload(original, name, kind.type, kind.google, drive.folder("Inkleaf backups"));
            try {
                drive.exportPdf(id, to);
            } finally {
                drive.delete(id);
            }
        } catch (org.json.JSONException ex) {
            throw new IOException("Google's answer could not be read", ex);
        } finally {
            original.delete();
        }
    }

    /** An Office file can only be turned into pages with Drive signed in. */
    static final class NeedsDrive extends IOException {
        NeedsDrive() {
            super("not signed in to Drive");
        }
    }

    /** Shared text becomes pages too. */
    static void addText(CharSequence words, File folder, Book book) throws IOException {
        File to = next(folder), part = new File(folder, to.getName() + ".part");
        try {
            text(words.toString(), part);
            keep(part, to, book);
        } finally {
            part.delete();
        }
    }

    /** One picture as a page of its own: a one-page PDF kept in the notebook's folder. */
    static Book.Page pictureSheet(Context c, Uri uri, File folder) throws IOException {
        File to = next(folder), part = new File(folder, to.getName() + ".part");
        try {
            picture(c, uri, part);
            if (PdfPages.count(part) < 1) throw new IOException("the picture made no page");
            if (!part.renameTo(to)) throw new IOException("cannot save the copy");
        } finally {
            part.delete();
        }
        Book.Page page = new Book.Page();
        page.pdf = to.getName();
        page.pdfPage = 0;
        return page;
    }

    private static void keep(File part, File to, Book book) throws IOException {
        int pages = PdfPages.count(part); // Also proves it can be opened.
        if (!part.renameTo(to)) throw new IOException("cannot save the copy");
        for (int i = 0; i < pages; i++) {
            Book.Page p = new Book.Page();
            p.pdf = to.getName();
            p.pdfPage = i;
            book.pages.add(p);
        }
    }

    private static File next(File folder) {
        File f;
        int i = 1;
        do {
            f = new File(folder, "doc" + i++ + ".pdf");
        } while (f.exists());
        return f;
    }

    static void copy(InputStream in, OutputStream out) throws IOException {
        if (in == null) throw new IOException("cannot read the file");
        byte[] buffer = new byte[64 * 1024];
        for (int n; (n = in.read(buffer)) > 0; ) out.write(buffer, 0, n);
    }

    private static String read(InputStream in) throws IOException {
        ByteArrayOutputStream all = new ByteArrayOutputStream();
        byte[] buffer = new byte[16 * 1024];
        // Plenty for notes; a larger file is cut rather than filling memory.
        for (int n; all.size() < 2_000_000 && (n = in.read(buffer)) > 0; ) all.write(buffer, 0, n);
        return new String(all.toByteArray(), StandardCharsets.UTF_8);
    }

    /** A picture, upright and no larger than needed. */
    static Bitmap decode(Context c, Uri uri, int most) throws IOException {
        return ImageDecoder.decodeBitmap(ImageDecoder.createSource(c.getContentResolver(), uri),
                (decoder, info, source) -> {
                    int longer = Math.max(info.getSize().getWidth(), info.getSize().getHeight());
                    decoder.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
                    if (longer > most) {
                        float k = most / (float) longer;
                        decoder.setTargetSize(Math.max(1, Math.round(info.getSize().getWidth() * k)),
                                Math.max(1, Math.round(info.getSize().getHeight() * k)));
                    }
                });
    }

    private static void picture(Context c, Uri uri, File to) throws IOException {
        Bitmap b = decode(c, uri, 2200);
        // A page as wide as ours; a tall picture is shrunk to fit it whole.
        float k = Math.min(600f / b.getWidth(), 890f / b.getHeight());
        PdfDocument pdf = new PdfDocument();
        try {
            PdfDocument.Page page = pdf.startPage(new PdfDocument.PageInfo.Builder(600,
                    Math.max(1, Math.round(b.getHeight() * k)), 1).create());
            float w = b.getWidth() * k;
            page.getCanvas().drawBitmap(b, null, new RectF((600 - w) / 2, 0, (600 + w) / 2, b.getHeight() * k), null);
            pdf.finishPage(page);
            try (OutputStream out = new FileOutputStream(to)) {
                pdf.writeTo(out);
            }
        } finally {
            pdf.close();
            b.recycle();
        }
    }

    private static void text(String words, File to) throws IOException {
        TextPaint paint = new TextPaint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        paint.setTextSize(12);
        StaticLayout all = StaticLayout.Builder.obtain(words, 0, words.length(), paint, 520)
                .setAlignment(Layout.Alignment.ALIGN_NORMAL).build();
        PdfDocument pdf = new PdfDocument();
        try {
            int line = 0, number = 1;
            do {
                PdfDocument.Page page = pdf.startPage(new PdfDocument.PageInfo.Builder(600, 848, number++).create());
                int top = all.getLineTop(line), end = line;
                while (end < all.getLineCount() && all.getLineBottom(end) - top <= 768) end++;
                if (end == line) end++;
                Canvas c = page.getCanvas();
                c.translate(40, 40);
                c.clipRect(0, 0, 520, all.getLineBottom(end - 1) - top);
                c.translate(0, -top);
                all.draw(c);
                pdf.finishPage(page);
                line = end;
            } while (line < all.getLineCount() && number <= 500);
            try (OutputStream out = new FileOutputStream(to)) {
                pdf.writeTo(out);
            }
        } finally {
            pdf.close();
        }
    }
}
