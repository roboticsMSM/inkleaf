package com.inkleaf.notes;

import android.content.Context;
import android.graphics.Bitmap;
import android.net.Uri;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;

/** Puts pictures and stickers on the page in view. */
final class Inserts {
    /** A copy of a picture, small enough to draw quickly, saved where asked; returns width over height. */
    static File copy(Context c, Uri source, File folder, String stem, int most) throws IOException {
        Bitmap b = Imports.decode(c, source, most);
        boolean clear = b.hasAlpha();
        File to = new File(folder, stem + (clear ? ".png" : ".jpg"));
        try (OutputStream out = new FileOutputStream(to)) {
            if (!b.compress(clear ? Bitmap.CompressFormat.PNG : Bitmap.CompressFormat.JPEG, 90, out)) {
                throw new IOException("cannot save the picture");
            }
        } finally {
            b.recycle();
        }
        return to;
    }

    /** Width over height, read without decoding the picture. */
    static float shape(File picture) {
        android.graphics.BitmapFactory.Options o = new android.graphics.BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        android.graphics.BitmapFactory.decodeFile(picture.getPath(), o);
        return o.outHeight > 0 ? o.outWidth / (float) o.outHeight : 1;
    }

    /** The thing as it will lie on the page: centred across, a little way down what is in view. */
    static Stroke placed(InkView ink, String payload, float shape, float width) {
        float height = width / shape, most = ink.viewHeight() * 0.7f;
        if (height > most) {
            height = most;
            width = height * shape;
        }
        float left = Math.max(0, Math.min(Book.PAGE_W - width, ink.viewMiddle() - width / 2)), top = ink.viewTop() + (ink.viewHeight() - height) / 2;
        Stroke s = new Stroke();
        s.tool = Stroke.IMAGE;
        s.color = 0xFF000000;
        s.payload = payload;
        s.add(left, top, 0);
        s.add(left + width, top + height, 0);
        return s;
    }
}
