package com.inkleaf.notes;

import android.graphics.Canvas;
import android.graphics.DashPathEffect;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Typeface;

/** The printed lines of a page. All drawn here, on the page's own 1200 x 1780. */
final class Templates {
    static final String[] GROUPS = {"Basic", "Writing", "Plans", "Work"};
    static final String[][] IDS = {
            {"blank", "ruled", "wide", "narrow", "dotted", "graph-small", "graph-medium"},
            {"handwriting", "graph", "grid", "letter", "chinese", "music"},
            {"todo", "meeting", "weekly", "monthly", "timeplan"},
            {"tasks", "mistakes", "reading", "cornell", "points", "swot"}};
    static final String[][] NAMES = {
            {"Blank", "Ruled", "Wide ruled", "Narrow ruled", "Dotted", "Small graph", "Medium graph"},
            {"Handwriting", "Graph", "Grid", "Letter", "Chinese", "Music staves"},
            {"To-do list", "Meeting minutes", "Weekly plan", "Monthly plan", "Time management"},
            {"Task list", "Mistake review", "Reading notes", "Cornell notes", "Point sheet", "SWOT"}};
    static final int WHITE = 0xFFFFFFFF, CREAM = 0xFFFBF5E2, BEIGE = 0xFFEFE4CF, NIGHT = 0xFF202124;

    private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG), strong = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint label = new Paint(Paint.ANTI_ALIAS_FLAG), margin = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint dashed;
    private Canvas c;

    Templates() {
        line.setStrokeWidth(1.6f);
        strong.setStrokeWidth(2.6f);
        margin.setStrokeWidth(2);
        dashed = new Paint(line);
        dashed.setStyle(Paint.Style.STROKE);
        dashed.setPathEffect(new DashPathEffect(new float[]{9, 7}, 0));
        label.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
    }

    static boolean dark(int paper) {
        return ((paper >> 16 & 255) * 30 + (paper >> 8 & 255) * 59 + (paper & 255) * 11) / 100 < 110;
    }

    /** The space between lines, which Tidy puts writing on. */
    static float spacing(String id) {
        return id.equals("wide") ? 80 : id.equals("narrow") ? 48 : id.equals("letter") ? 72
                : id.equals("todo") ? 86 : 64;
    }

    /** Where on its page a template's writing lines start. */
    static float firstLine(String id) {
        switch (id) {
            case "wide": return 160;
            case "narrow": return 96;
            case "letter": return 340;
            case "todo": return 264;
            case "cornell": return 194;
            default: return 0;
        }
    }

    /**
     * Draws one page with its top left corner at (0, 0). {@code top} is where that corner lies in the
     * whole notebook: plain ruled lines run on from page to page, as they always have.
     */
    void draw(Canvas canvas, String id, int paper, float top) {
        c = canvas;
        boolean dark = dark(paper);
        line.setColor(dark ? 0x33FFFFFF : 0xFFCDD7E6);
        strong.setColor(dark ? 0x70FFFFFF : 0xFF9AAAC4);
        dashed.setColor(line.getColor());
        label.setColor(dark ? 0xCCFFFFFF : 0xFF6B7A94);
        margin.setColor(dark ? 0x66FF8A8A : 0xFFF0A8A8);
        switch (id) {
            case "blank":
                break;
            case "ruled":
                for (float y = 64 * (float) Math.ceil(top / 64); y < top + Book.PAGE_H; y += 64) {
                    if (y >= 128) across(y - top, 0, 1200, line);
                }
                break;
            case "wide":
                rows(160, 1760, 80, 0, 1200);
                break;
            case "narrow":
                rows(96, 1760, 48, 0, 1200);
                break;
            case "dotted": {
                strong.setStrokeCap(Paint.Cap.ROUND);
                strong.setStrokeWidth(4.5f);
                float[] dots = new float[26 * 38 * 2];
                int n = 0;
                for (float y = 48; y < 1780; y += 48) {
                    for (float x = 24; x < 1200; x += 48) {
                        dots[n++] = x;
                        dots[n++] = y;
                    }
                }
                c.drawPoints(dots, 0, n, strong);
                strong.setStrokeWidth(2.6f);
                strong.setStrokeCap(Paint.Cap.BUTT);
                break;
            }
            case "graph-small":
                squares(40, 0);
                break;
            case "graph-medium":
                squares(60, 0);
                break;
            case "graph":
                squares(30, 5);
                break;
            case "grid":
                squares(100, 0);
                break;
            case "handwriting":
                for (float y = 120; y < 1700; y += 140) {
                    across(y, 60, 1140, strong);
                    broken(y + 40, 60, 1140);
                    across(y + 80, 60, 1140, strong);
                }
                break;
            case "letter":
                box(70, 90, 1130, 1700);
                across(260, 70, 1130, margin);
                rows(340, 1660, 72, 110, 1090);
                break;
            case "chinese":
                for (float y = 74; y + 150 < 1780; y += 166) {
                    for (float x = 75; x + 150 <= 1125; x += 150) {
                        box(x, y, x + 150, y + 150);
                        broken(y + 75, x, x + 150);
                        brokenDown(x + 75, y, y + 150);
                    }
                }
                break;
            case "music":
                for (float y = 130; y < 1650; y += 190) {
                    for (int i = 0; i < 5; i++) across(y + i * 20, 80, 1120, strong);
                    c.drawLine(80, y, 80, y + 80, strong);
                    c.drawLine(1120, y, 1120, y + 80, strong);
                }
                break;
            case "todo":
                heading("To-do list");
                text("Date", 800, 130, 30);
                across(140, 880, 1130, strong);
                for (float y = 250; y < 1720; y += 86) {
                    box(70, y - 34, 110, y + 6);
                    across(y + 14, 140, 1130, line);
                }
                break;
            case "meeting": {
                heading("Meeting minutes");
                String[] fields = {"Topic", "Date and time", "Place", "Present"};
                for (int i = 0; i < fields.length; i++) {
                    text(fields[i], 70, 240 + i * 80, 30);
                    across(250 + i * 80, 320, 1130, line);
                }
                section("Discussion", 580, 1240);
                section("Actions", 1280, 1720);
                break;
            }
            case "weekly": {
                heading("Weekly plan");
                String[] days = {"Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday", "Sunday", "Notes"};
                for (int i = 0; i < 8; i++) {
                    float x = 60 + (i % 2) * 545, y = 190 + (i / 2) * 390;
                    box(x, y, x + 535, y + 375);
                    text(days[i], x + 20, y + 46, 32);
                    across(y + 66, x, x + 535, line);
                }
                break;
            }
            case "monthly": {
                heading("Monthly plan");
                String[] days = {"Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun"};
                float w = 1100 / 7f;
                for (int i = 0; i < 7; i++) text(days[i], 62 + i * w, 222, 28);
                for (int i = 0; i <= 6; i++) across(240 + i * 200, 50, 1150, i == 0 ? strong : line);
                for (int i = 0; i <= 7; i++) c.drawLine(50 + i * w, 240, 50 + i * w, 1440, line);
                section("Goals and notes", 1480, 1720);
                break;
            }
            case "timeplan":
                heading("Time management");
                quadrants(new String[]{"Important and urgent", "Important, not urgent",
                        "Urgent, not important", "Neither"});
                break;
            case "swot":
                heading("SWOT");
                quadrants(new String[]{"Strengths", "Weaknesses", "Opportunities", "Threats"});
                break;
            case "tasks": {
                heading("Task list");
                String[] columns = {"Task", "Who", "Due", "Done"};
                float[] x = {50, 650, 850, 1030, 1150};
                for (int i = 0; i < 4; i++) text(columns[i], x[i] + 16, 222, 30);
                across(180, 50, 1150, strong);
                for (float y = 240; y <= 1720; y += 74) across(y, 50, 1150, line);
                for (float v : x) c.drawLine(v, 180, v, 1720, line);
                break;
            }
            case "mistakes":
                heading("Mistake review");
                section("Question", 190, 530);
                section("My answer", 560, 900);
                section("Correct answer", 930, 1270);
                section("Why, and how to avoid it", 1300, 1720);
                break;
            case "reading":
                heading("Reading notes");
                text("Title", 70, 230, 30);
                across(240, 180, 1130, line);
                text("Author", 70, 310, 30);
                across(320, 180, 760, line);
                text("Date", 800, 310, 30);
                across(320, 890, 1130, line);
                section("Key ideas", 380, 950);
                section("Quotes", 980, 1320);
                section("My thoughts", 1350, 1720);
                break;
            case "cornell":
                text("Cues", 40, 100, 30);
                text("Notes", 360, 100, 30);
                across(130, 0, 1200, strong);
                rows(194, 1380, 64, 320, 1200);
                c.drawLine(320, 0, 320, 1400, margin);
                across(1400, 0, 1200, margin);
                text("Summary", 40, 1460, 30);
                rows(1520, 1760, 64, 0, 1200);
                break;
            case "points": {
                heading("Point sheet");
                text("Point", 150, 222, 30);
                text("Marks", 1010, 222, 30);
                across(180, 50, 1150, strong);
                for (int i = 0; i < 20; i++) {
                    float y = 240 + i * 74;
                    across(y, 50, 1150, line);
                    if (i < 20) text(String.valueOf(i + 1), 70, y + 50, 28);
                }
                across(240 + 20 * 74, 50, 1150, strong);
                c.drawLine(130, 180, 130, 1720, line);
                c.drawLine(990, 180, 990, 1720, line);
                break;
            }
            default:
                break;
        }
    }

    private void across(float y, float from, float to, Paint p) {
        c.drawLine(from, y, to, y, p);
    }

    private void rows(float first, float last, float gap, float from, float to) {
        for (float y = first; y <= last; y += gap) across(y, from, to, line);
    }

    private void squares(float size, int bold) {
        int i = 0;
        for (float x = 0; x <= 1200; x += size, i++) c.drawLine(x, 0, x, 1780, bold > 0 && i % bold == 0 ? strong : line);
        i = 0;
        for (float y = 0; y <= 1780; y += size, i++) across(y, 0, 1200, bold > 0 && i % bold == 0 ? strong : line);
    }

    private void broken(float y, float from, float to) {
        Path p = new Path();
        p.moveTo(from, y);
        p.lineTo(to, y);
        c.drawPath(p, dashed);
    }

    private void brokenDown(float x, float from, float to) {
        Path p = new Path();
        p.moveTo(x, from);
        p.lineTo(x, to);
        c.drawPath(p, dashed);
    }

    private void box(float left, float top, float right, float bottom) {
        c.drawLine(left, top, right, top, strong);
        c.drawLine(right, top, right, bottom, strong);
        c.drawLine(right, bottom, left, bottom, strong);
        c.drawLine(left, bottom, left, top, strong);
    }

    private void text(String s, float x, float y, float size) {
        label.setTextSize(size);
        c.drawText(s, x, y, label);
    }

    private void heading(String s) {
        text(s, 60, 130, 56);
    }

    private void section(String name, float top, float bottom) {
        box(60, top, 1140, bottom);
        text(name, 80, top + 46, 30);
        rows(top + 130, bottom - 40, 68, 80, 1120);
    }

    private void quadrants(String[] names) {
        for (int i = 0; i < 4; i++) {
            float x = 50 + (i % 2) * 555, y = 190 + (i / 2) * 775;
            box(x, y, x + 545, y + 765);
            text(names[i], x + 20, y + 48, 32);
            across(y + 70, x, x + 545, line);
        }
    }

    // ---- Covers ----

    static final String[] COVERS = {"plain", "hearts", "triangles", "raindrops", "diamonds", "circles", "squares",
            "checks", "lines", "waves", "dots", "stars"};
    static final int[][] COVER_COLORS = {
            {0xFF8C9EFF, 0xFF5F6FD8}, {0xFF6FE0C6, 0xFF2F9E8F}, {0xFFFFB27A, 0xFFE0705A},
            {0xFFD59BFF, 0xFF8E62D9}, {0xFF7CCBFF, 0xFF3F7FD0}, {0xFFFF9EB8, 0xFFD9527A},
            {0xFF4A4E5A, 0xFF23252C}, {0xFFF4E2B8, 0xFFD8B978}};

    /** A cover is "pattern:colour", both by number or name, filling w by h. */
    static void cover(Canvas c, String cover, float w, float h) {
        String[] parts = cover.split(":");
        String pattern = parts[0];
        int colour = 0;
        try {
            colour = parts.length > 1 ? Integer.parseInt(parts[1]) : 0;
        } catch (NumberFormatException ignored) {
            // The first colour.
        }
        int[] pair = COVER_COLORS[Math.floorMod(colour, COVER_COLORS.length)];
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setShader(new android.graphics.LinearGradient(0, 0, w * 0.4f, h, pair[0], pair[1],
                android.graphics.Shader.TileMode.CLAMP));
        c.drawRect(0, 0, w, h, p);
        p.setShader(null);
        p.setColor(0x55FFFFFF);
        float step = w / 5, r = step * 0.24f;
        p.setStrokeWidth(step * 0.09f);
        if (pattern.equals("lines")) {
            for (float x = -h; x < w; x += step * 0.7f) c.drawLine(x, h, x + h, 0, p);
            return;
        }
        if (pattern.equals("checks")) {
            float s = step / 2;
            for (int i = 0; i * s < w; i++) {
                for (int j = 0; j * s < h; j++) {
                    if ((i + j) % 2 == 0) c.drawRect(i * s, j * s, (i + 1) * s, (j + 1) * s, p);
                }
            }
            return;
        }
        int row = 0;
        for (float y = step / 2; y < h + r; y += step * 0.85f, row++) {
            for (float x = step / 2 + (row % 2) * step / 2; x < w + r; x += step) {
                motif(c, p, pattern, x - step / 4, y, r);
            }
        }
    }

    private static void motif(Canvas c, Paint p, String pattern, float x, float y, float r) {
        Path path = new Path();
        p.setStyle(Paint.Style.FILL);
        switch (pattern) {
            case "hearts":
                path.moveTo(x, y + r);
                path.cubicTo(x - r * 1.8f, y - r * 0.2f, x - r * 0.7f, y - r * 1.3f, x, y - r * 0.3f);
                path.cubicTo(x + r * 0.7f, y - r * 1.3f, x + r * 1.8f, y - r * 0.2f, x, y + r);
                break;
            case "triangles":
                path.moveTo(x, y - r);
                path.lineTo(x + r, y + r * 0.8f);
                path.lineTo(x - r, y + r * 0.8f);
                break;
            case "raindrops":
                path.moveTo(x, y - r * 1.3f);
                path.cubicTo(x + r * 0.3f, y - r * 0.6f, x + r * 0.8f, y - r * 0.1f, x + r * 0.8f, y + r * 0.3f);
                path.cubicTo(x + r * 0.8f, y + r * 1.4f, x - r * 0.8f, y + r * 1.4f, x - r * 0.8f, y + r * 0.3f);
                path.cubicTo(x - r * 0.8f, y - r * 0.1f, x - r * 0.3f, y - r * 0.6f, x, y - r * 1.3f);
                break;
            case "diamonds":
                path.moveTo(x, y - r * 1.2f);
                path.lineTo(x + r * 0.8f, y);
                path.lineTo(x, y + r * 1.2f);
                path.lineTo(x - r * 0.8f, y);
                break;
            case "circles":
                p.setStyle(Paint.Style.STROKE);
                path.addCircle(x, y, r, Path.Direction.CW);
                break;
            case "squares":
                path.addRect(x - r * 0.8f, y - r * 0.8f, x + r * 0.8f, y + r * 0.8f, Path.Direction.CW);
                break;
            case "waves":
                p.setStyle(Paint.Style.STROKE);
                path.moveTo(x - r * 1.6f, y);
                path.quadTo(x - r * 0.8f, y - r, x, y);
                path.quadTo(x + r * 0.8f, y + r, x + r * 1.6f, y);
                break;
            case "dots":
                path.addCircle(x, y, r * 0.45f, Path.Direction.CW);
                break;
            case "stars":
                for (int i = 0; i < 10; i++) {
                    double a = Math.PI * i / 5 - Math.PI / 2;
                    float d = i % 2 == 0 ? r * 1.2f : r * 0.5f;
                    float px = x + (float) Math.cos(a) * d, py = y + (float) Math.sin(a) * d;
                    if (i == 0) path.moveTo(px, py);
                    else path.lineTo(px, py);
                }
                break;
            default:
                return;
        }
        if (p.getStyle() == Paint.Style.FILL) path.close();
        c.drawPath(path, p);
    }
}
