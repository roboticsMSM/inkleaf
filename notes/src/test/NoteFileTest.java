package com.inkleaf.notes;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

public class NoteFileTest {
    private static int failed;

    private static void check(boolean ok, String what) {
        if (!ok) {
            failed++;
            System.out.println("FAIL: " + what);
        }
    }

    private static final NoteFile.Measure M = new NoteFile.Measure() {
        public float width(String text, float size, boolean bold) {
            return text.length() * size * 0.5f;
        }

        public float line(float size) {
            return size * 1.2f;
        }
    };

    private static byte[] zip(String... entries) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (ZipOutputStream z = new ZipOutputStream(out)) {
            for (int i = 0; i < entries.length; i += 2) {
                z.putNextEntry(new ZipEntry(entries[i]));
                z.write(entries[i + 1].getBytes(StandardCharsets.UTF_8));
                z.closeEntry();
            }
        }
        return out.toByteArray();
    }

    private static List<Stroke> of(List<Stroke> ink, int tool) {
        List<Stroke> out = new ArrayList<>();
        for (Stroke s : ink) if (s.tool == tool) out.add(s);
        return out;
    }

    public static void main(String[] args) throws Exception {
        File room = Files.createTempDirectory("notefile").toFile();
        File a = new File(room, "a"), b = new File(room, "b"), c = new File(room, "c");
        a.mkdirs();
        b.mkdirs();
        c.mkdirs();

        check(Json.parse("{\"a\":[1,true,null,\"x\\n\\u0041\"]}").toString().equals("{a=[1.0, true, null, x\nA]}"),
                "json");
        String odd = "tab\t quote\" slash\\ line\n";
        check(Json.parse(Json.write(Arrays.asList(odd))).equals(Arrays.asList(odd)), "json round trip");

        String words = "word ".repeat(40).trim();
        String json = "{\"format\":\"inkleaf\",\"version\":1,\"name\":\"Rain\",\"tags\":[\"weather\"],"
                + "\"paper\":\"#FFF8E7\",\"pages\":[{\"content\":["
                + "{\"type\":\"heading\",\"text\":\"Water cycle\"},"
                + "{\"type\":\"text\",\"text\":\"Quartz sand is {{silica}} and ==important== here\"},"
                + "{\"type\":\"question\",\"q\":\"Name one\",\"a\":\"moisture\"},"
                + "{\"type\":\"text\",\"text\":\"" + words + " {{" + words + "}}\"}],"
                + "\"items\":[{\"type\":\"link\",\"page\":2,\"x\":100,\"y\":1500},"
                + "{\"type\":\"sticker\",\"name\":\"revise\",\"x\":700,\"y\":200}]},"
                + "{\"content\":[{\"type\":\"bullet\",\"text\":\"second page\"}]}],"
                + "\"cards\":[{\"front\":\"a\\tb\",\"back\":\"c\\nd\"}]}";
        List<String> tags = NoteFile.read(new ByteArrayInputStream(zip("notebook.json", json,
                "files/../../evil.pdf", "x", "files/ink.txt", "x")), a, M);
        List<Stroke> ink = Library.readInk(new File(a, "ink.txt"));
        Book book = Book.read(a);
        check(tags.equals(Arrays.asList("weather")), "tags");
        check(!new File(room, "evil.pdf").exists(), "no writing outside the notebook");
        check(book.paper == 0xFFFFF8E7, "paper");
        List<Stroke> tape = of(ink, Stroke.TAPE), mark = of(ink, Stroke.HIGHLIGHTER);
        check(mark.size() == 1, "one highlight, got " + mark.size());
        check(tape.size() > 3, "blanks, long one split by line: " + tape.size());
        // The first blank lies where "silica" is: after "Quartz sand is " in the second block.
        float[] first = tape.get(0).bounds();
        float expected = NoteFile.LEFT + 12 + "Quartz sand is ".length() * 34 * 0.5f - 6;
        check(Math.abs(first[0] - expected) < 0.5f, "blank starts at its word: " + first[0] + " " + expected);
        check(Math.abs(first[2] - (expected + 12 + 6 * 17)) < 0.5f, "blank ends at its word");
        check(book.pages.size() == 2, "two pages: " + book.pages.size());
        for (Stroke s : of(ink, Stroke.TEXT)) {
            float[] r = s.bounds();
            check(r[2] <= Book.PAGE_W && r[1] >= 0, "text on the page: " + Arrays.toString(r));
        }
        check(of(ink, Stroke.LINK).size() == 1 && Link.of(of(ink, Stroke.LINK).get(0).payload).page == 1, "link");
        List<Card> cards = Card.read(a);
        check(cards.size() == 1 && cards.get(0).front.equals("a\tb") && cards.get(0).back.equals("c\nd"), "cards");

        // Out and in again: the same ink and pages.
        Files.write(new File(a, "pic.png").toPath(), new byte[]{1, 2, 3});
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        NoteFile.write(a, tags, out);
        check(NoteFile.read(new ByteArrayInputStream(out.toByteArray()), b, M).equals(tags), "tags come back");
        check(Arrays.equals(Files.readAllBytes(new File(a, "ink.txt").toPath()),
                Files.readAllBytes(new File(b, "ink.txt").toPath())), "same ink");
        check(Book.read(b).pages.size() == 2 && new File(b, "pic.png").length() == 3, "same pages and files");
        check(Card.read(b).size() == 1, "cards come back");

        // Long writing runs on to new pages.
        StringBuilder many = new StringBuilder("{\"format\":\"inkleaf\",\"pages\":[{\"content\":[");
        for (int i = 0; i < 80; i++) many.append(i > 0 ? "," : "").append("{\"text\":\"line ").append(i).append("\"}");
        many.append("]},{\"content\":[{\"text\":\"after\"}]}]}");
        NoteFile.read(new ByteArrayInputStream(zip("notebook.json", many.toString())), c, M);
        List<Stroke> long_ = Library.readInk(new File(c, "ink.txt"));
        int pages = Book.read(c).pages.size();
        check(pages >= 3, "runs on: " + pages);
        check(Book.pageOf(long_.get(long_.size() - 1)) == pages - 1, "the next page comes after");

        for (String broken : new String[]{"{", "{\"format\":\"other\"}",
                "{\"format\":\"inkleaf\",\"pages\":[{\"content\":[{\"type\":\"song\"}]}]}"}) {
            try {
                NoteFile.read(new ByteArrayInputStream(zip("notebook.json", broken)), c, M);
                check(false, "refused: " + broken);
            } catch (java.io.IOException expectedToo) {
                // Right.
            }
        }
        System.out.println(failed == 0 ? "ALL PASSED" : failed + " FAILED");
    }
}
