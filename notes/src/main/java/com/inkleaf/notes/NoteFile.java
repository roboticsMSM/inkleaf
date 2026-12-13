package com.inkleaf.notes;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

/**
 * Inkleaf's own file, {@code .inkleaf}: a zip of {@code notebook.json} and the pictures and PDFs it
 * names under {@code files/}. FORMAT.md describes it for anyone (or any AI) writing one by hand.
 */
final class NoteFile {
    static final int VERSION = 1;
    /** How wide a piece of text is, and how tall a line of it; the screen's fonts on the tablet. */
    interface Measure {
        float width(String text, float size, boolean bold);

        float line(float size);
    }

    static final float LEFT = 90, RIGHT = Book.PAGE_W - 60, TOP = 90, BOTTOM = Book.PAGE_H - 70;
    private static final int INK = 0xFF16181D, HIGHLIGHT = 0x66F4C84A, TAPE = 0xFF5B8DEF;
    private static final Pattern PLAIN = Pattern.compile("[^/\\\\]{1,120}");
    private static final long MOST = 400L * 1024 * 1024;

    // ---- Writing ----

    static void write(File folder, List<String> tags, OutputStream out) throws IOException {
        Book book = Book.read(folder);
        List<Stroke> ink = Library.readInk(new File(folder, "ink.txt"));
        Map<String, Object> top = new LinkedHashMap<>();
        top.put("format", "inkleaf");
        top.put("version", VERSION);
        File name = new File(folder, "name.txt");
        top.put("name", name.exists() ? text(name).trim() : "Notebook");
        top.put("template", book.template);
        top.put("paper", String.format("#%06X", book.paper & 0xFFFFFF));
        top.put("cover", book.cover);
        if (!tags.isEmpty()) top.put("tags", new ArrayList<>(tags));
        List<Object> pages = new ArrayList<>();
        for (Book.Page p : book.pages) {
            Map<String, Object> m = new LinkedHashMap<>();
            if (!p.template.isEmpty()) m.put("template", p.template);
            if (p.mark) m.put("bookmark", true);
            if (!p.outline.isEmpty()) m.put("outline", p.outline);
            if (!p.pdf.isEmpty()) {
                m.put("pdf", "files/" + p.pdf);
                m.put("pdfPage", p.pdfPage);
            }
            pages.add(m);
        }
        top.put("pages", pages);
        List<Card> cards = Card.read(folder);
        if (!cards.isEmpty()) {
            List<Object> list = new ArrayList<>();
            for (Card c : cards) {
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("front", c.front);
                m.put("back", c.back);
                list.add(m);
            }
            top.put("cards", list);
        }
        // The typed words again, in the open, so that a reader need not unpack the ink.
        List<Object> typed = new ArrayList<>();
        for (Stroke s : ink) {
            if (s.tool != Stroke.TEXT) continue;
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("page", Book.pageOf(s) + 1);
            m.put("text", TextBox.unpack(s.payload).text);
            typed.add(m);
        }
        if (!typed.isEmpty()) top.put("typed", typed);
        List<Object> lines = new ArrayList<>();
        for (Stroke s : ink) lines.add(s.toLine());
        top.put("ink", lines);
        try (ZipOutputStream zip = new ZipOutputStream(out)) {
            zip.putNextEntry(new ZipEntry("notebook.json"));
            zip.write(Json.write(top).getBytes(StandardCharsets.UTF_8));
            zip.closeEntry();
            File[] inside = folder.listFiles();
            if (inside == null) return;
            for (File f : inside) {
                if (!f.isFile() || !carried(f.getName())) continue;
                zip.putNextEntry(new ZipEntry("files/" + f.getName()));
                try (InputStream in = new FileInputStream(f)) {
                    copy(in, zip, MOST);
                }
                zip.closeEntry();
            }
        }
    }

    /** Pictures, PDFs and recordings travel; the app's own bookkeeping does not. */
    private static boolean carried(String name) {
        String n = name.toLowerCase();
        return n.endsWith(".pdf") || n.endsWith(".png") || n.endsWith(".jpg") || n.endsWith(".jpeg")
                || n.endsWith(".webp") || n.endsWith(".m4a") || n.startsWith("audio") && n.endsWith(".txt");
    }

    // ---- Reading ----

    /** Fills the empty notebook {@code folder} from a file, and returns the tags it asks for. */
    static List<String> read(InputStream from, File folder, Measure measure) throws IOException {
        String json = null;
        long room = MOST;
        try (ZipInputStream zip = new ZipInputStream(from)) {
            for (ZipEntry e; (e = zip.getNextEntry()) != null; ) {
                String name = e.getName();
                if (e.isDirectory()) continue;
                if (name.equals("notebook.json")) {
                    ByteArrayOutputStream all = new ByteArrayOutputStream();
                    copy(zip, all, Math.min(room, 40L * 1024 * 1024));
                    json = new String(all.toByteArray(), StandardCharsets.UTF_8);
                } else if (name.startsWith("files/")) {
                    String plain = name.substring(6);
                    // Nothing may be written outside the notebook, nor over its own bookkeeping.
                    if (!PLAIN.matcher(plain).matches() || !carried(plain)) continue;
                    try (OutputStream out = new FileOutputStream(new File(folder, plain))) {
                        room -= copy(zip, out, room);
                    }
                }
            }
        }
        if (json == null) throw new IOException("not an Inkleaf file: it has no notebook.json");
        try {
            return build(Json.parse(json), folder, measure);
        } catch (IllegalArgumentException | ClassCastException | IndexOutOfBoundsException
                 | NullPointerException ex) {
            throw new IOException("notebook.json is not right: " + ex.getMessage(), ex);
        }
    }

    private static List<String> build(Object parsed, File folder, Measure measure) throws IOException {
        Map<?, ?> top = (Map<?, ?>) parsed;
        if (!"inkleaf".equals(top.get("format"))) throw new IllegalArgumentException("format is not \"inkleaf\"");
        if (number(top, "version", 1) > VERSION) throw new IllegalArgumentException("made by a newer Inkleaf");
        Files.write(new File(folder, "name.txt").toPath(),
                string(top, "name", "Imported").getBytes(StandardCharsets.UTF_8));
        Book book = new Book();
        book.folder = folder;
        book.template = plain(string(top, "template", "ruled"));
        book.cover = plain(string(top, "cover", ""));
        book.paper = 0xFF000000 | colour(string(top, "paper", "#FFFFFF"), 0xFFFFFFFF) & 0xFFFFFF;
        List<Stroke> ink = new ArrayList<>();
        for (Object line : list(top, "ink")) ink.add(Stroke.fromLine((String) line, 2));
        for (Object o : list(top, "pages")) {
            Map<?, ?> m = (Map<?, ?>) o;
            Book.Page p = new Book.Page();
            p.template = plain(string(m, "template", ""));
            p.mark = Boolean.TRUE.equals(m.get("bookmark"));
            p.outline = plain(string(m, "outline", ""));
            String pdf = string(m, "pdf", "");
            if (pdf.startsWith("files/") && new File(folder, pdf.substring(6)).isFile()) {
                p.pdf = pdf.substring(6);
                p.pdfPage = (int) number(m, "pdfPage", 0);
            }
            book.pages.add(p);
            new Flow(book, ink, measure, folder).page(m);
        }
        if (book.pages.isEmpty()) book.pages.add(new Book.Page());
        int last = 0;
        for (Stroke s : ink) last = Math.max(last, Book.pageOf(s));
        while (book.pages.size() <= last) book.pages.add(new Book.Page());
        Library.writeInk(new File(folder, "ink.txt"), ink);
        book.write(folder);
        List<Card> cards = new ArrayList<>();
        for (Object o : list(top, "cards")) {
            Map<?, ?> m = (Map<?, ?>) o;
            cards.add(new Card(string(m, "front", ""), string(m, "back", "")));
        }
        if (!cards.isEmpty()) Card.write(folder, cards);
        List<String> tags = new ArrayList<>();
        for (Object o : list(top, "tags")) tags.add(String.valueOf(o));
        return tags;
    }

    /** Lays one page's written content out from the top, going on to new pages as it fills. */
    private static final class Flow {
        private final Book book;
        private final List<Stroke> ink;
        private final Measure measure;
        private final File folder;
        private float y = TOP;
        private int page, number;

        Flow(Book book, List<Stroke> ink, Measure measure, File folder) {
            this.book = book;
            this.ink = ink;
            this.measure = measure;
            this.folder = folder;
            page = book.pages.size() - 1;
        }

        void page(Map<?, ?> m) {
            int first = page;
            for (Object o : list(m, "content")) block((Map<?, ?>) o);
            for (Object o : list(m, "items")) item((Map<?, ?>) o, first);
        }

        private void block(Map<?, ?> b) {
            String type = string(b, "type", "text");
            float size = 34, indent = 0, after = 14;
            boolean bold = Boolean.TRUE.equals(b.get("bold"));
            String lead = "";
            int colour = colour(string(b, "color", ""), INK);
            if (!type.equals("number")) number = 0;
            switch (type) {
                case "heading": size = 52; bold = true; after = 24; break;
                case "subheading": size = 40; bold = true; after = 18; break;
                case "bullet": lead = "•  "; indent = 20; after = 6; break;
                case "number": lead = ++number + ".  "; indent = 20; after = 6; break;
                case "gap": y += number(b, "height", 40); return;
                case "question":
                    words(string(b, "q", ""), size, bold, colour, "Q.  ", 0, 4);
                    words("{{" + string(b, "a", "").replace("{{", "").replace("}}", "") + "}}", size, false,
                            colour, "Ans.  ", 40, 24);
                    return;
                case "text": break;
                default: throw new IllegalArgumentException("unknown content type: " + type);
            }
            size = (float) number(b, "size", size);
            size = Math.max(12, Math.min(120, size));
            words(string(b, "text", ""), size, bold, colour, lead, indent, after);
        }

        /** One character of a paragraph: whether it is under tape or highlight. */
        private void words(String raw, float size, boolean bold, int colour, String lead, float indent, float after) {
            StringBuilder plain = new StringBuilder();
            List<int[]> blanks = new ArrayList<>(), marks = new ArrayList<>();
            int blank = -1, mark = -1;
            for (int i = 0; i < raw.length(); i++) {
                if (raw.startsWith("{{", i) && blank < 0) {
                    blank = plain.length();
                    i++;
                } else if (raw.startsWith("}}", i) && blank >= 0) {
                    blanks.add(new int[]{blank, plain.length()});
                    blank = -1;
                    i++;
                } else if (raw.startsWith("==", i) && (mark >= 0 || raw.indexOf("==", i + 2) >= 0)) {
                    if (mark < 0) mark = plain.length();
                    else {
                        marks.add(new int[]{mark, plain.length()});
                        mark = -1;
                    }
                    i++;
                } else {
                    plain.append(raw.charAt(i));
                }
            }
            String text = plain.toString();
            float x = LEFT + indent, hang = measure.width(lead, size, bold), most = RIGHT - x - hang;
            boolean firstLine = true;
            for (int[] line : wrap(text, size, bold, most)) {
                float height = measure.line(size);
                if (y + height + 24 > BOTTOM) {
                    book.pages.add(++page, new Book.Page());
                    y = TOP;
                }
                String words = text.substring(line[0], line[1]);
                String shown = firstLine ? lead + words : words;
                float left = firstLine ? x : x + hang, top = y + page * Book.PAGE_H;
                if (!shown.isEmpty()) ink.add(box(shown, left, top, size, bold, colour, height));
                float textLeft = left + 12 + (firstLine ? hang : 0);
                for (int[] m : marks) strip(Stroke.HIGHLIGHTER, HIGHLIGHT, m, line, words, textLeft, top, height, size, bold);
                for (int[] m : blanks) strip(Stroke.TAPE, TAPE, m, line, words, textLeft, top, height, size, bold);
                y += height;
                firstLine = false;
            }
            y += after;
        }

        /** Highlight or tape over the part of the range that lies on this line. */
        private void strip(int tool, int colour, int[] range, int[] line, String words, float left, float top,
                           float height, float size, boolean bold) {
            int from = Math.max(range[0], line[0]) - line[0], to = Math.min(range[1], line[1]) - line[0];
            if (to <= from) return;
            float a = left + measure.width(words.substring(0, from), size, bold);
            float b = left + measure.width(words.substring(0, to), size, bold);
            Stroke s = new Stroke();
            s.tool = tool;
            s.color = colour;
            // Tape is 34 units thick at weight 1 and highlighter 30.
            s.weight = height * (tool == Stroke.TAPE ? 1.02f / 34 : 0.9f / 30);
            float middle = top + 12 + height / 2;
            float pad = tool == Stroke.TAPE ? 6 : 0;
            s.add(a - pad, middle, 0.5f);
            s.add(b + pad, middle, 0.5f);
            // A blank that wrapped onto this line is one question with the strip before it.
            if (tool == Stroke.TAPE && range[0] < line[0]) s.round = -1;
            ink.add(s);
        }

        /** Where each line of the paragraph starts and ends. */
        private List<int[]> wrap(String text, float size, boolean bold, float most) {
            List<int[]> out = new ArrayList<>();
            int start = 0;
            while (start <= text.length()) {
                int hard = text.indexOf('\n', start);
                int end = hard < 0 ? text.length() : hard;
                int from = start;
                while (measure.width(text.substring(from, end), size, bold) > most) {
                    int cut = from + 1;
                    for (int i = from + 1; i < end; i++) {
                        if (measure.width(text.substring(from, i), size, bold) > most) break;
                        cut = i;
                    }
                    int space = text.lastIndexOf(' ', cut);
                    int stop = space > from ? space : cut;
                    out.add(new int[]{from, stop});
                    from = space > from ? space + 1 : stop;
                }
                out.add(new int[]{from, end});
                if (hard < 0) break;
                start = hard + 1;
            }
            return out;
        }

        private Stroke box(String words, float left, float top, float size, boolean bold, int colour, float height) {
            TextBox t = new TextBox();
            t.size = size;
            t.bold = bold;
            t.text = words;
            // Room to spare, so the screen never wraps a line the layout did not.
            t.width = measure.width(words, size, bold) + 24 + size;
            Stroke s = new Stroke();
            s.tool = Stroke.TEXT;
            s.color = colour;
            s.payload = t.pack();
            s.add(left, top, 0);
            s.add(left + t.width, top + height + 24, 0);
            return s;
        }

        /** Things placed by hand, at x and y on the page they are listed under. */
        private void item(Map<?, ?> m, int on) {
            String type = string(m, "type", "");
            float down = on * Book.PAGE_H;
            float x = (float) number(m, "x", LEFT), yy = (float) number(m, "y", TOP) + down;
            float w = (float) number(m, "width", 300);
            Stroke s = new Stroke();
            if (type.equals("stroke")) {
                String tool = string(m, "tool", "ball");
                int t = java.util.Arrays.asList("ball", "fountain", "felt", "brush", "hb", "2b", "highlighter",
                        "marker", "shape").indexOf(tool);
                if (tool.equals("tape")) t = Stroke.TAPE;
                if (t < 0) throw new IllegalArgumentException("unknown pen: " + tool);
                s.tool = t;
                s.color = colour(string(m, "color", ""), t == Stroke.TAPE ? TAPE : t == Stroke.HIGHLIGHTER ? HIGHLIGHT : INK);
                s.weight = (float) number(m, "weight", 1);
                List<?> points = list(m, "points");
                for (int i = 0; i + 1 < points.size(); i += 2) {
                    s.add((float) (double) (Double) points.get(i), (float) (double) (Double) points.get(i + 1) + down, 0.5f);
                }
                if (s.size() < 2) return;
            } else if (type.equals("text")) {
                TextBox t = new TextBox();
                t.text = string(m, "text", "");
                t.size = (float) number(m, "size", 34);
                t.width = (float) number(m, "width", 600);
                t.bold = Boolean.TRUE.equals(m.get("bold"));
                t.italic = Boolean.TRUE.equals(m.get("italic"));
                t.back = m.containsKey("back") ? colour(string(m, "back", ""), 0) : 0;
                s.tool = Stroke.TEXT;
                s.color = colour(string(m, "color", ""), INK);
                s.payload = t.pack();
                int rows = wrap(t.text, t.size, t.bold, t.width - 24).size();
                s.add(x, yy, 0);
                s.add(x + t.width, yy + rows * measure.line(t.size) + 24, 0);
            } else if (type.equals("image") || type.equals("sticker")) {
                String payload;
                float h = (float) number(m, "height", w * 0.75);
                if (type.equals("sticker")) {
                    String name = plain(string(m, "name", "star"));
                    payload = "sticker:" + name;
                    boolean label = java.util.Arrays.asList("important", "revise", "exam", "done", "doubt", "learn")
                            .contains(name);
                    w = (float) number(m, "width", label ? 280 : 100);
                    h = label ? w / 2.8f : w;
                } else {
                    String file = string(m, "file", "");
                    if (!file.startsWith("files/") || !new File(folder, file.substring(6)).isFile()) {
                        throw new IllegalArgumentException("picture not in the file: " + file);
                    }
                    payload = file.substring(6);
                }
                s.tool = Stroke.IMAGE;
                s.color = 0xFF000000;
                s.payload = payload;
                s.add(x, yy, 0);
                s.add(x + w, yy + h, 0);
            } else if (type.equals("link")) {
                int to = Math.max(1, (int) number(m, "page", 1));
                s = Link.stroke("", to - 1, string(m, "label", "Page " + to), x, yy);
            } else {
                throw new IllegalArgumentException("unknown item type: " + type);
            }
            ink.add(s);
        }
    }

    // ---- Small things ----

    static int colour(String hex, int otherwise) {
        if (hex.matches("#[0-9a-fA-F]{6}")) return 0xFF000000 | Integer.parseInt(hex.substring(1), 16);
        if (hex.matches("#[0-9a-fA-F]{8}")) return (int) Long.parseLong(hex.substring(1), 16);
        return otherwise;
    }

    private static String plain(String s) {
        return s.replace('\t', ' ').replace('\n', ' ').replace('\r', ' ');
    }

    private static String string(Map<?, ?> m, String key, String otherwise) {
        Object v = m.get(key);
        return v instanceof String ? (String) v : otherwise;
    }

    private static double number(Map<?, ?> m, String key, double otherwise) {
        Object v = m.get(key);
        return v instanceof Double ? (Double) v : otherwise;
    }

    private static List<?> list(Map<?, ?> m, String key) {
        Object v = m.get(key);
        return v instanceof List ? (List<?>) v : new ArrayList<>();
    }

    private static String text(File f) throws IOException {
        return new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
    }

    private static long copy(InputStream in, OutputStream out, long most) throws IOException {
        byte[] buffer = new byte[64 * 1024];
        long all = 0;
        for (int n; (n = in.read(buffer)) > 0; ) {
            all += n;
            if (all > most) throw new IOException("the file is too large");
            out.write(buffer, 0, n);
        }
        return all;
    }
}
