package com.inkleaf.notes;

import java.io.BufferedInputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.EOFException;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Arrays;

import javax.crypto.Cipher;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.PBEKeySpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * A file locked with a passphrase: AES-256-GCM, the key made from the passphrase with PBKDF2 (SHA-256).
 * It is sealed in pieces, so a large backup never has to fit in memory. Changing, dropping or reordering
 * a piece, or cutting the end off, makes reading fail.
 *
 * <p>Layout: "INKLEAF-SEALED-1", 16 bytes of salt, the number of PBKDF2 rounds (4 bytes), then pieces of
 * [4 bytes: length, top bit set on the last] [that many bytes of ciphertext and tag]. A piece's nonce is
 * its number; what it authenticates besides is the header and whether it is the last.
 *
 * <p>Without the app: {@code java Sealed.java backup.inkbackup backup.zip}
 */
final class Sealed {
    private static final byte[] MAGIC = "INKLEAF-SEALED-1".getBytes(StandardCharsets.US_ASCII);
    private static final int PIECE = 64 * 1024, TAG = 16, ROUNDS = 300_000, LAST = 0x80000000;
    private static final int HEADER = 16 + 16 + 4;

    /** The passphrase does not open it, or the file has been damaged: the two look the same. */
    static final class Wrong extends IOException {
        Wrong() {
            super("Wrong passphrase, or the file is damaged");
        }
    }

    private Sealed() {
    }

    /** Whether the stream starts like a sealed file. Nothing is used up. */
    static boolean is(BufferedInputStream in) throws IOException {
        in.mark(MAGIC.length);
        byte[] head = new byte[MAGIC.length];
        int n = 0;
        for (int got; n < head.length && (got = in.read(head, n, head.length - n)) > 0; ) n += got;
        in.reset();
        return n == head.length && Arrays.equals(head, MAGIC);
    }

    private static SecretKeySpec key(char[] pass, byte[] salt, int rounds) throws GeneralSecurityException {
        PBEKeySpec spec = new PBEKeySpec(pass, salt, rounds, 256);
        return new SecretKeySpec(SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec)
                .getEncoded(), "AES");
    }

    private static Cipher cipher(int mode, SecretKeySpec key, byte[] header, long number, boolean last)
            throws GeneralSecurityException {
        Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
        c.init(mode, key, new GCMParameterSpec(TAG * 8, ByteBuffer.allocate(12).putInt(0).putLong(number).array()));
        c.updateAAD(header);
        c.updateAAD(new byte[]{(byte) (last ? 1 : 0)});
        return c;
    }

    /** What is written to the result is sealed into {@code to}. It must be closed, which ends the file. */
    static OutputStream seal(OutputStream to, char[] pass) throws IOException {
        byte[] salt = new byte[16];
        new SecureRandom().nextBytes(salt);
        byte[] header = ByteBuffer.allocate(HEADER).put(MAGIC).put(salt).putInt(ROUNDS).array();
        SecretKeySpec key;
        try {
            key = key(pass, salt, ROUNDS);
        } catch (GeneralSecurityException ex) {
            throw new IOException("cannot encrypt on this device", ex);
        }
        DataOutputStream out = new DataOutputStream(to);
        out.write(header);
        return new OutputStream() {
            private final byte[] piece = new byte[PIECE];
            private int held;
            private long number;
            private boolean closed;

            @Override
            public void write(int b) throws IOException {
                write(new byte[]{(byte) b}, 0, 1);
            }

            @Override
            public void write(byte[] b, int off, int len) throws IOException {
                while (len > 0) {
                    // A full piece is only sent once more follows, so that the last one can be marked.
                    if (held == PIECE) send(false);
                    int n = Math.min(len, PIECE - held);
                    System.arraycopy(b, off, piece, held, n);
                    held += n;
                    off += n;
                    len -= n;
                }
            }

            private void send(boolean last) throws IOException {
                try {
                    byte[] sealed = cipher(Cipher.ENCRYPT_MODE, key, header, number++, last).doFinal(piece, 0, held);
                    out.writeInt(sealed.length | (last ? LAST : 0));
                    out.write(sealed);
                } catch (GeneralSecurityException ex) {
                    throw new IOException("cannot encrypt", ex);
                }
                held = 0;
            }

            @Override
            public void close() throws IOException {
                if (closed) return;
                closed = true;
                try {
                    send(true);
                } finally {
                    out.close();
                }
            }
        };
    }

    /** The plain contents of a sealed stream. Reading throws {@link Wrong} if it cannot be opened. */
    static InputStream open(InputStream from, char[] pass) throws IOException {
        DataInputStream in = new DataInputStream(from);
        byte[] header = new byte[HEADER];
        in.readFully(header);
        ByteBuffer h = ByteBuffer.wrap(header);
        byte[] magic = new byte[MAGIC.length], salt = new byte[16];
        h.get(magic).get(salt);
        int rounds = h.getInt();
        if (!Arrays.equals(magic, MAGIC) || rounds < 1 || rounds > 5_000_000) throw new Wrong();
        SecretKeySpec key;
        try {
            key = key(pass, salt, rounds);
        } catch (GeneralSecurityException ex) {
            throw new IOException("cannot decrypt on this device", ex);
        }
        return new InputStream() {
            private byte[] piece = new byte[0];
            private int at;
            private long number;
            private boolean ended;

            private boolean more() throws IOException {
                while (at == piece.length) {
                    if (ended) return false;
                    try {
                        int word = in.readInt(), length = word & ~LAST;
                        if (length < TAG || length > PIECE + TAG) throw new Wrong();
                        byte[] sealed = new byte[length];
                        in.readFully(sealed);
                        ended = (word & LAST) != 0;
                        piece = cipher(Cipher.DECRYPT_MODE, key, header, number++, ended).doFinal(sealed);
                        at = 0;
                    } catch (EOFException | GeneralSecurityException ex) {
                        throw new Wrong();
                    }
                }
                return true;
            }

            @Override
            public int read() throws IOException {
                return more() ? piece[at++] & 255 : -1;
            }

            @Override
            public int read(byte[] b, int off, int len) throws IOException {
                if (len == 0) return 0;
                if (!more()) return -1;
                int n = Math.min(len, piece.length - at);
                System.arraycopy(piece, at, b, off, n);
                at += n;
                return n;
            }

            @Override
            public void close() throws IOException {
                in.close();
            }
        };
    }

    /** Opens a sealed backup on a computer: {@code java Sealed.java <backup> <plain zip>}. */
    public static void main(String[] args) throws IOException {
        if (args.length != 2) {
            System.out.println("usage: java Sealed.java <backup.inkbackup> <out.zip>");
            return;
        }
        char[] pass;
        if (System.console() != null) {
            pass = String.valueOf(System.console().readPassword("Passphrase: ")).trim().toCharArray();
        } else {
            System.out.print("Passphrase: ");
            pass = new java.util.Scanner(System.in, "UTF-8").nextLine().trim().toCharArray();
        }
        try (InputStream in = open(new BufferedInputStream(new FileInputStream(args[0])), pass);
             OutputStream out = new FileOutputStream(args[1])) {
            byte[] buffer = new byte[PIECE];
            for (int n; (n = in.read(buffer)) > 0; ) out.write(buffer, 0, n);
        }
        System.out.println("Opened into " + args[1]);
    }
}
