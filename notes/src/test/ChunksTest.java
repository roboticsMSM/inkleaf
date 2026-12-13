package com.inkleaf.notes;

import java.util.List;

public final class ChunksTest {
    private static void check(boolean ok, String what) {
        if (!ok) throw new AssertionError(what);
    }

    public static void main(String[] args) {
        check(Chunks.split("  ", 10).isEmpty(), "nothing");
        check(Chunks.split("short", 10).equals(List.of("short")), "short");
        check(Chunks.split("One two. Three four five.", 16).equals(List.of("One two.", "Three four five.")), "sentences");
        check(Chunks.split("alpha beta gamma", 11).equals(List.of("alpha beta", "gamma")), "words");
        check(Chunks.split("abcdefghij", 4).equals(List.of("abcd", "efgh", "ij")), "no spaces");
        List<String> wide = Chunks.split("早上好早上好", 9);
        check(wide.equals(List.of("早上好", "早上好")), "bytes, not letters");
        System.out.println("ALL PASSED");
    }
}
