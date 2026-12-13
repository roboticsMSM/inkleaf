package com.inkleaf.notes;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.pdf.PdfDocument;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.util.List;

/** A notebook written out as a PDF: paper, imported pages and ink. */
final class Export {
    /** Call away from the screen's thread. Blank pages after the last used one are left out. */
    static void pdf(File folder, OutputStream out) throws IOException {
        Book book = Book.read(folder);
        List<Stroke> ink = Library.readInk(new File(folder, "ink.txt"));
        int last = 0;
        for (Stroke s : ink) last = Math.max(last, Book.pageOf(s));
        for (int i = 0; i < book.pages.size(); i++) if (!book.pages.get(i).pdf.isEmpty()) last = Math.max(last, i);
        last = Math.min(last, book.pages.size() - 1);
        PdfPages sheets = new PdfPages(folder, 1440, () -> { });
        PageArt art = new PageArt();
        PdfDocument pdf = new PdfDocument();
        try {
            for (int i = 0; i <= last; i++) {
                Book.Page p = book.pages.get(i);
                PdfDocument.Page page = pdf.startPage(new PdfDocument.PageInfo.Builder(600, 890, i + 1).create());
                page.getCanvas().scale(0.5f, 0.5f);
                Bitmap under = p.pdf.isEmpty() ? null : sheets.make(p.pdf, p.pdfPage, 1440);
                art.draw(page.getCanvas(), book, i, ink, under);
                pdf.finishPage(page);
            }
            pdf.writeTo(out);
        } finally {
            pdf.close();
            sheets.close();
        }
    }

    /** Every used page as a picture, zipped. Call away from the screen's thread. */
    static void pictures(File folder, OutputStream out) throws IOException {
        Book book = Book.read(folder);
        List<Stroke> ink = Library.readInk(new File(folder, "ink.txt"));
        int last = 0;
        for (Stroke s : ink) last = Math.max(last, Book.pageOf(s));
        for (int i = 0; i < book.pages.size(); i++) if (!book.pages.get(i).pdf.isEmpty()) last = Math.max(last, i);
        last = Math.min(last, book.pages.size() - 1);
        try (java.util.zip.ZipOutputStream zip = new java.util.zip.ZipOutputStream(out)) {
            for (int i = 0; i <= last; i++) {
                zip.putNextEntry(new java.util.zip.ZipEntry("page " + (i + 1) + ".png"));
                zip.write(png(folder, i, (int) Book.PAGE_W));
                zip.closeEntry();
            }
        }
    }

    /** One page as it looks, ink, paper and imported page together, {@code width} pixels across. */
    static byte[] png(File folder, int page, int width) throws IOException {
        Book book = Book.read(folder);
        List<Stroke> ink = Library.readInk(new File(folder, "ink.txt"));
        int n = Math.max(0, Math.min(page, book.pages.size() - 1));
        Book.Page p = book.pages.get(n);
        PdfPages sheets = new PdfPages(folder, 1440, () -> { });
        try {
            Bitmap under = p.pdf.isEmpty() ? null : sheets.make(p.pdf, p.pdfPage, 1440);
            Bitmap whole = Bitmap.createBitmap(width, width * 89 / 60, Bitmap.Config.ARGB_8888);
            Canvas c = new Canvas(whole);
            c.scale(width / (float) Book.PAGE_W, width / (float) Book.PAGE_W);
            new PageArt().draw(c, book, n, ink, under);
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            whole.compress(Bitmap.CompressFormat.PNG, 100, out);
            whole.recycle();
            return out.toByteArray();
        } finally {
            sheets.close();
        }
    }
}
