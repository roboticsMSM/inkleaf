package com.inkleaf.notes;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;

import java.util.List;

/** One whole page as a picture: for thumbnails, covers and export. */
final class PageArt {
    private final Templates templates = new Templates();
    private final Brush brush = new Brush();
    private final Paint sheet = new Paint(Paint.FILTER_BITMAP_FLAG), fill = new Paint();

    /** The canvas is already scaled so that a page is 1200 by 1780. {@code pdf} may be null. */
    void draw(Canvas c, Book book, int page, List<Stroke> ink, Bitmap pdf) {
        c.save();
        c.clipRect(0, 0, Book.PAGE_W, Book.PAGE_H);
        fill.setColor(book.paper);
        c.drawRect(0, 0, Book.PAGE_W, Book.PAGE_H, fill);
        if (book.pages.get(page).pdf.isEmpty()) {
            templates.draw(c, book.templateOf(page), book.paper, page * Book.PAGE_H);
        } else if (pdf != null) {
            c.drawBitmap(pdf, null, InkView.sheetBox(pdf), sheet);
        }
        brush.night = Templates.dark(book.paper);
        brush.folder = book.folder;
        c.translate(0, -page * Book.PAGE_H);
        for (Stroke s : ink) if (Book.pageOf(s) == page) brush.stroke(c, s);
        c.restore();
    }
}
