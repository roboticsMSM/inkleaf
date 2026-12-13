package com.inkleaf.notes;

public class SumsTest {
    private static int failed;

    private static void is(String sum, String wanted) {
        String got = Sums.answer(sum);
        if (wanted == null ? got != null : !wanted.equals(got)) {
            failed++;
            System.out.println("FAIL: " + sum + " gave " + got + ", not " + wanted);
        }
    }

    public static void main(String[] args) {
        is("2+3*4", "14");
        is("12.5 x 4 =", "50");
        is("(3 + 4) × 2 = ?", "14");
        is("10 ÷ 4", "2.5");
        is("2^3^2", "512");
        is("200 + 10%", "220");
        is("50% * 80", "40");
        is("√16 + 1", "5");
        is("2(3+1)", "8");
        is("1,200 - 200", "1000");
        is("y = 7 - 9 =", "-2");
        is("1/3", "0.3333333333");
        is("0.1+0.2", "0.3");
        is("1/0", null);
        is("42", null);
        is("rain fall", null);
        is("3 +", null);
        is("(2+3", null);
        System.out.println(failed == 0 ? "ALL PASSED" : failed + " FAILED");
    }
}
