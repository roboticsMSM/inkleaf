package com.inkleaf.notes;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;

/** Stickers drawn here, so none have to be shipped as pictures. A page names one "sticker:star". */
final class Stickers {
    static final String PREFIX = "sticker:";
    static final String[] ALL = {"star", "heart", "tick", "cross", "question", "alert", "arrow", "pin", "flag",
            "bulb", "smile", "circle", "important", "revise", "exam", "done", "doubt", "learn"};

    /** Width divided by height. */
    static float shape(String name) {
        return name.equals("important") || name.equals("revise") || name.equals("exam") || name.equals("done")
                || name.equals("doubt") || name.equals("learn") ? 2.8f : 1;
    }

    static void draw(Canvas c, String name, RectF box) {
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeJoin(Paint.Join.ROUND);
        c.save();
        c.translate(box.left, box.top);
        float aspect = shape(name);
        c.scale(box.width() / (100 * aspect), box.height() / 100);
        if (aspect > 1) {
            label(c, p, name);
        } else {
            icon(c, p, name);
        }
        c.restore();
    }

    private static void label(Canvas c, Paint p, String name) {
        String words = name.equals("revise") ? "REVISE" : name.equals("exam") ? "EXAM" : name.equals("done") ? "DONE"
                : name.equals("doubt") ? "DOUBT" : name.equals("learn") ? "LEARN" : "IMPORTANT";
        int colour = name.equals("revise") ? 0xFFEF8A17 : name.equals("exam") ? 0xFF7B3FD0
                : name.equals("done") ? 0xFF2E9E54 : name.equals("doubt") ? 0xFF1E78D0
                : name.equals("learn") ? 0xFF0F8F8F : 0xFFD8383F;
        RectF r = new RectF(4, 12, 276, 88);
        p.setColor(colour & 0x00FFFFFF | 0x26000000);
        c.drawRoundRect(r, 20, 20, p);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(6);
        p.setColor(colour);
        c.drawRoundRect(r, 20, 20, p);
        p.setStyle(Paint.Style.FILL);
        p.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        p.setTextAlign(Paint.Align.CENTER);
        p.setTextSize(words.length() > 7 ? 40 : 46);
        c.drawText(words, 140, 66, p);
    }

    private static void icon(Canvas c, Paint p, String name) {
        Path path = new Path();
        switch (name) {
            case "star":
                for (int i = 0; i < 10; i++) {
                    double a = Math.PI * i / 5 - Math.PI / 2;
                    float d = i % 2 == 0 ? 48 : 21;
                    float x = 50 + (float) Math.cos(a) * d, y = 53 + (float) Math.sin(a) * d;
                    if (i == 0) path.moveTo(x, y);
                    else path.lineTo(x, y);
                }
                path.close();
                fill(c, p, path, 0xFFFFC928);
                break;
            case "heart":
                path.moveTo(50, 90);
                path.cubicTo(-22, 42, 18, -8, 50, 28);
                path.cubicTo(82, -8, 122, 42, 50, 90);
                fill(c, p, path, 0xFFE5484D);
                break;
            case "tick":
                disc(c, p, 0xFF2E9E54);
                path.moveTo(26, 52);
                path.lineTo(43, 68);
                path.lineTo(75, 34);
                line(c, p, path, 0xFFFFFFFF, 11);
                break;
            case "cross":
                disc(c, p, 0xFFD8383F);
                path.moveTo(32, 32);
                path.lineTo(68, 68);
                path.moveTo(68, 32);
                path.lineTo(32, 68);
                line(c, p, path, 0xFFFFFFFF, 11);
                break;
            case "question":
                disc(c, p, 0xFF1E78D0);
                mark(c, p, "?");
                break;
            case "alert":
                path.moveTo(50, 6);
                path.lineTo(96, 90);
                path.lineTo(4, 90);
                path.close();
                fill(c, p, path, 0xFFF5A524);
                p.setColor(0xFFFFFFFF);
                c.drawRoundRect(45, 34, 55, 64, 5, 5, p);
                c.drawCircle(50, 76, 6, p);
                break;
            case "arrow":
                path.moveTo(8, 38);
                path.lineTo(52, 38);
                path.lineTo(52, 16);
                path.lineTo(94, 50);
                path.lineTo(52, 84);
                path.lineTo(52, 62);
                path.lineTo(8, 62);
                path.close();
                fill(c, p, path, 0xFFD8383F);
                break;
            case "pin":
                path.moveTo(50, 96);
                path.cubicTo(30, 68, 18, 54, 18, 36);
                path.cubicTo(18, -8, 82, -8, 82, 36);
                path.cubicTo(82, 54, 70, 68, 50, 96);
                fill(c, p, path, 0xFFE5484D);
                p.setColor(0xFFFFFFFF);
                c.drawCircle(50, 35, 13, p);
                break;
            case "flag":
                p.setColor(0xFF6B6F7B);
                c.drawRoundRect(18, 6, 26, 96, 4, 4, p);
                path.moveTo(26, 10);
                path.cubicTo(48, 0, 62, 24, 88, 12);
                path.lineTo(88, 52);
                path.cubicTo(62, 64, 48, 40, 26, 50);
                path.close();
                fill(c, p, path, 0xFF2E9E54);
                break;
            case "bulb":
                p.setColor(0xFFFFD23F);
                c.drawCircle(50, 40, 32, p);
                path.moveTo(34, 62);
                path.lineTo(66, 62);
                path.lineTo(62, 76);
                path.lineTo(38, 76);
                path.close();
                fill(c, p, path, 0xFFFFD23F);
                p.setColor(0xFF6B6F7B);
                c.drawRoundRect(38, 78, 62, 85, 3, 3, p);
                c.drawRoundRect(42, 88, 58, 95, 3, 3, p);
                break;
            case "smile":
                disc(c, p, 0xFFFFC928);
                p.setColor(0xFF4A3B12);
                c.drawCircle(35, 40, 6, p);
                c.drawCircle(65, 40, 6, p);
                path.moveTo(30, 62);
                path.quadTo(50, 82, 70, 62);
                line(c, p, path, 0xFF4A3B12, 7);
                break;
            default: // A hand-drawn-looking ring to put round things.
                path.moveTo(62, 8);
                path.cubicTo(12, -2, -4, 66, 26, 86);
                path.cubicTo(60, 108, 104, 76, 94, 42);
                path.cubicTo(88, 18, 70, 8, 42, 12);
                line(c, p, path, 0xFFD8383F, 5);
                break;
        }
    }

    private static void disc(Canvas c, Paint p, int colour) {
        p.setStyle(Paint.Style.FILL);
        p.setColor(colour);
        c.drawCircle(50, 50, 46, p);
    }

    private static void mark(Canvas c, Paint p, String s) {
        p.setColor(0xFFFFFFFF);
        p.setTypeface(Typeface.DEFAULT_BOLD);
        p.setTextSize(68);
        p.setTextAlign(Paint.Align.CENTER);
        c.drawText(s, 50, 74, p);
    }

    private static void fill(Canvas c, Paint p, Path path, int colour) {
        p.setStyle(Paint.Style.FILL);
        p.setColor(colour);
        c.drawPath(path, p);
    }

    private static void line(Canvas c, Paint p, Path path, int colour, float width) {
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(width);
        p.setColor(colour);
        c.drawPath(path, p);
        p.setStyle(Paint.Style.FILL);
    }
}
