package com.inkleaf.notes;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;

import java.io.File;
import java.io.FileNotFoundException;

/**
 * Lets the app a notebook is shared to read the exported copy, and nothing else: only files in
 * cache/share/, and only for apps that were handed the address.
 */
public final class ShareProvider extends ContentProvider {
    static Uri address(File file) {
        return new Uri.Builder().scheme("content").authority("com.inkleaf.notes.share")
                .appendPath(file.getName()).build();
    }

    private File file(Uri uri) throws FileNotFoundException {
        String name = uri.getLastPathSegment();
        File f = name == null ? null : new File(new File(getContext().getCacheDir(), "share"), name);
        if (f == null || name.contains("/") || name.equals("..") || !f.isFile()) throw new FileNotFoundException();
        return f;
    }

    @Override public boolean onCreate() { return true; }
    @Override public String getType(Uri uri) {
        return String.valueOf(uri.getLastPathSegment()).endsWith(".png") ? "image/png" : "application/pdf";
    }

    @Override
    public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        // The camera is handed one address to write its photo to, and nothing else can be written.
        if (mode.contains("w")) {
            if (!"photo.jpg".equals(uri.getLastPathSegment())) throw new FileNotFoundException();
            File room = new File(getContext().getCacheDir(), "share");
            room.mkdirs();
            return ParcelFileDescriptor.open(new File(room, "photo.jpg"), ParcelFileDescriptor.MODE_WRITE_ONLY
                    | ParcelFileDescriptor.MODE_CREATE | ParcelFileDescriptor.MODE_TRUNCATE);
        }
        return ParcelFileDescriptor.open(file(uri), ParcelFileDescriptor.MODE_READ_ONLY);
    }

    @Override
    public Cursor query(Uri uri, String[] wanted, String selection, String[] args, String order) {
        if (wanted == null) wanted = new String[]{OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE};
        MatrixCursor out = new MatrixCursor(wanted);
        try {
            File f = file(uri);
            Object[] row = new Object[wanted.length];
            for (int i = 0; i < wanted.length; i++) {
                if (OpenableColumns.DISPLAY_NAME.equals(wanted[i])) row[i] = f.getName();
                else if (OpenableColumns.SIZE.equals(wanted[i])) row[i] = f.length();
            }
            out.addRow(row);
        } catch (FileNotFoundException gone) {
            // An empty answer.
        }
        return out;
    }

    @Override public Uri insert(Uri uri, ContentValues values) { return null; }
    @Override public int delete(Uri uri, String selection, String[] args) { return 0; }
    @Override public int update(Uri uri, ContentValues values, String selection, String[] args) { return 0; }
}
