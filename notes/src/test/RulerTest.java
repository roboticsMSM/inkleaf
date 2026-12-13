package com.inkleaf.notes;

public class RulerTest {
    private static int failed;

    private static void check(boolean ok, String what) {
        if (!ok) {
            failed++;
            System.out.println("FAIL: " + what);
        }
    }

    public static void main(String[] args) {
        Ruler r = new Ruler(500, 500, 50);
        check(r.on(100, 540) && !r.on(100, 560), "body");
        check(r.edge(100, 560, 20) == 1 && r.edge(100, 432, 20) == -1 && r.edge(100, 600, 20) == 0, "edges");
        float[] p = r.along(120, 570, 1);
        check(Math.abs(p[0] - 120) < 0.01f && Math.abs(p[1] - 550) < 0.01f, "onto the edge");
        r.turn((float) Math.toRadians(-30.8));
        check(r.degrees() == 30, "caught at thirty: " + r.degrees());
        float[] q = r.along(700, 300, -1);
        check(Math.abs(r.off(q[0], q[1]) + 50) < 0.01f, "on the turned edge");
        r.turn((float) Math.toRadians(40));
        check(r.degrees() == 140, "the other way: " + r.degrees());
        System.out.println(failed == 0 ? "ALL PASSED" : failed + " FAILED");
    }
}
