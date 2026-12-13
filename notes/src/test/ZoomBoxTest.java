package com.inkleaf.notes;

public class ZoomBoxTest {
    private static int failed;

    private static void check(boolean ok, String what) {
        if (!ok) {
            failed++;
            System.out.println("FAIL: " + what);
        }
    }

    public static void main(String[] args) {
        ZoomBox b = new ZoomBox(300, 500);
        check(b.x == 60 && b.y == 460, "centred");
        check(!b.nearEnd(300) && b.nearEnd(430), "end zone");
        b.advance(60);
        check(b.x == 372 && b.y == 460, "on along the line: " + b.x);
        b.advance(60);
        b.advance(60);
        check(b.x == Book.PAGE_W - ZoomBox.WIDE && b.y == 460, "stops at the edge: " + b.x);
        b.advance(60);
        check(b.x == 60 && b.y == 520, "then the next line");
        b.back();
        check(b.x == 0, "back");
        ZoomBox edge = new ZoomBox(5000, 0);
        check(edge.x == Book.PAGE_W - ZoomBox.WIDE && edge.y == 0, "kept on the paper");
        System.out.println(failed == 0 ? "ALL PASSED" : failed + " FAILED");
    }
}
