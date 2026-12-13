package com.inkleaf.notes;

import java.io.BufferedInputStream;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.Random;

/** Backups locked with a passphrase. */
public class SealedTest {
    private static int failures;

    private static void check(boolean ok, String what) {
        if (ok) return;
        failures++;
        System.out.println("FAIL " + what);
    }

    private static byte[] seal(byte[] plain, String pass) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (OutputStream s = Sealed.seal(out, pass.toCharArray())) {
            // In uneven bites, as a zip writes.
            for (int at = 0; at < plain.length; ) {
                int n = Math.min(1 + at % 5000, plain.length - at);
                s.write(plain, at, n);
                at += n;
            }
        }
        return out.toByteArray();
    }

    private static byte[] open(byte[] sealed, String pass) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (InputStream in = Sealed.open(new ByteArrayInputStream(sealed), pass.toCharArray())) {
            byte[] b = new byte[7000];
            for (int n; (n = in.read(b)) > 0; ) out.write(b, 0, n);
        }
        return out.toByteArray();
    }

    private static boolean refused(byte[] sealed, String pass) {
        try {
            open(sealed, pass);
            return false;
        } catch (IOException expected) {
            return true;
        }
    }

    public static void main(String[] args) throws Exception {
        String pass = "correct horse \u00e9";
        for (int size : new int[]{0, 1, 65535, 65536, 65537, 200_000}) {
            byte[] plain = new byte[size];
            new Random(size).nextBytes(plain);
            check(Arrays.equals(open(seal(plain, pass), pass), plain), "round trip of " + size);
        }
        byte[] secret = "a locked note about tides ".repeat(6000).getBytes(StandardCharsets.UTF_8);
        byte[] sealed = seal(secret, pass);
        check(!new String(sealed, StandardCharsets.ISO_8859_1).contains("tides"), "the words cannot be read");
        check(!Arrays.equals(sealed, seal(secret, pass)), "the same backup never seals the same way");
        check(refused(sealed, "correct horse e"), "a wrong passphrase");
        byte[] changed = sealed.clone();
        changed[changed.length - 5] ^= 1;
        check(refused(changed, pass), "a changed byte");
        check(refused(Arrays.copyOf(sealed, sealed.length - 1), pass), "a shortened file");
        // Cut exactly after the first piece: still refused, because that piece is not marked as the last.
        check(refused(Arrays.copyOf(sealed, 36 + 4 + 65536 + 16), pass), "a file cut between pieces");
        check(Sealed.is(new BufferedInputStream(new ByteArrayInputStream(sealed)))
                && !Sealed.is(new BufferedInputStream(new ByteArrayInputStream(new byte[]{'P', 'K', 3, 4}))),
                "a sealed file is told from a zip");

        File a = Files.createTempDirectory("sealed").toFile(), b = Files.createTempDirectory("sealed").toFile();
        File note = new File(a, "notebooks/n1");
        note.mkdirs();
        Files.write(new File(note, "name.txt").toPath(), "Tides".getBytes(StandardCharsets.UTF_8));
        Files.write(new File(note, "ink.txt").toPath(), secret);
        ByteArrayOutputStream zip = new ByteArrayOutputStream();
        Backup.write(a, Sealed.seal(zip, pass.toCharArray()));
        byte[] made = zip.toByteArray();
        boolean failed = false;
        try {
            Backup.restore(Sealed.open(new ByteArrayInputStream(Arrays.copyOf(made, made.length - 3)),
                    pass.toCharArray()), b);
        } catch (IOException expected) {
            failed = true;
        }
        check(failed && !new File(b, "notebooks/n1").exists(), "a cut backup brings nothing back");
        int n = Backup.restore(Sealed.open(new ByteArrayInputStream(made), pass.toCharArray()), b);
        check(n == 1 && Arrays.equals(Files.readAllBytes(new File(b, "notebooks/n1/ink.txt").toPath()), secret),
                "a sealed backup restores");
        System.out.println(failures == 0 ? "ALL PASSED" : failures + " FAILED");
        if (failures != 0) System.exit(1);
    }
}
