package com.inkleaf.notes;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

public final class ShelfTest {
    private static int failures;

    private static void check(boolean ok, String what) {
        System.out.println((ok ? "pass  " : "FAIL  ") + what);
        if (!ok) failures++;
    }

    private static void put(File f, String s) throws Exception {
        f.getParentFile().mkdirs();
        Files.write(f.toPath(), s.getBytes(StandardCharsets.UTF_8));
    }

    private static String get(File f) throws Exception {
        return new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
    }

    public static void main(String[] args) throws Exception {
        File a = Files.createTempDirectory("shelf").toFile(), b = Files.createTempDirectory("shelf").toFile();
        Meta m = new Meta(a);
        m.favourite("n1", true);
        m.folder("n1", "Science = unit 3");
        m.locked("n1", true);
        m.pin("1234");
        m.save();
        m = new Meta(a);
        check(m.favourite("n1") && m.locked("n1") && m.folder("n1").equals("Science = unit 3"), "remembered");
        check(m.pinIs("1234") && !m.pinIs("1235") && !m.pinIs(""), "the right number only");
        m.move("n1", "n2");
        check(!m.favourite("n1") && m.favourite("n2") && m.folder("n2").startsWith("Science"), "moves with a rename");
        m.renameFolder("Science = unit 3", "Science");
        check(m.folder("n2").equals("Science") && m.folders().size() == 1, "folder renamed");
        m.removeFolder("Science");
        check(m.folder("n2").isEmpty() && m.folders().isEmpty(), "folder removed, item kept");

        put(new File(a, "notebooks/n1/name.txt"), "one");
        put(new File(a, "notebooks/n1/ink.txt"), "inkleaf 2 1200\n");
        put(new File(a, "pdfs/x y.pdf"), "pdf");
        m = new Meta(a);
        m.folder("n1", "Kept");
        m.save();
        ByteArrayOutputStream zip = new ByteArrayOutputStream();
        Backup.write(a, zip);
        put(new File(b, "notebooks/n9/name.txt"), "mine");
        int n = Backup.restore(new ByteArrayInputStream(zip.toByteArray()), b);
        check(n == 2 && get(new File(b, "notebooks/n1/name.txt")).equals("one")
                && get(new File(b, "pdfs/x y.pdf")).equals("pdf"), "a backup comes back");
        check(new Meta(b).folder("n1").equals("Kept") && get(new File(b, "notebooks/n9/name.txt")).equals("mine"),
                "with its folder, leaving what was there");
        put(new File(b, "notebooks/n1/name.txt"), "changed since");
        check(Backup.restore(new ByteArrayInputStream(zip.toByteArray()), b) == 0
                && get(new File(b, "notebooks/n1/name.txt")).equals("changed since"), "never overwrites");

        ByteArrayOutputStream bad = new ByteArrayOutputStream();
        try (ZipOutputStream z = new ZipOutputStream(bad)) {
            for (String name : new String[]{"../evil", "pdfs/../../evil", "shared_prefs/pen.xml", "pdfs/.."}) {
                z.putNextEntry(new ZipEntry(name));
                z.write(1);
                z.closeEntry();
            }
        }
        check(Backup.restore(new ByteArrayInputStream(bad.toByteArray()), b) == 0
                && !new File(b.getParentFile(), "evil").exists() && !new File(b, "shared_prefs").exists(),
                "a hostile zip writes nothing outside");
        File c = Files.createTempDirectory("shelf").toFile();
        Library shelf = new Library(c);
        Library.Item gone = shelf.create("Old"), kept = shelf.create("Kept");
        boolean refused = false;
        try {
            shelf.erase(gone);
        } catch (java.io.IOException expected) {
            refused = true;
        }
        check(refused && gone.file.isDirectory(), "only what is in Recently deleted can be erased");
        Files.write(new File(gone.file, "ink.txt").toPath(), new byte[]{1});
        shelf.delete(gone);
        shelf.erase(shelf.list(Library.Shelf.TRASH).get(0));
        check(shelf.list(Library.Shelf.TRASH).isEmpty() && kept.file.isDirectory(), "erasing removes only that one");
        Meta gm = new Meta(c);
        gm.locked("trash/n1", true);
        gm.favourite("n2", true);
        gm.forget("trash/n1");
        check(!gm.locked("trash/n1") && gm.favourite("n2"), "forgetting drops only that item's marks");
        System.out.println(failures == 0 ? "ALL PASSED" : failures + " FAILED");
        if (failures != 0) System.exit(1);
    }
}
