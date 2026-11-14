package com.nothing.dumb.launcher;

/** T9 digit <-> letter mapping and matching. */
public final class T9 {

    /** Index = digit 0..9, value = letters on that key. */
    private static final String[] MAP = {
            "0", "1", "ABC", "DEF", "GHI", "JKL", "MNO", "PQRS", "TUV", "WXYZ"
    };

    private T9() {
    }

    /** Which digit a letter belongs to; -1 if unknown (e.g. non-latin letters). */
    public static int digitFor(char ch) {
        ch = Character.toUpperCase(ch);
        for (int d = 2; d <= 9; d++) {
            if (MAP[d].indexOf(ch) >= 0) return d;
        }
        return -1;
    }

    /**
     * True if the app label matches the typed digit sequence as a prefix
     * (letters only, word starts of the concatenated name).
     * Digits 0 and 1 act as wildcards.
     */
    public static boolean matches(String label, String pattern) {
        if (pattern.isEmpty()) return true;
        int pi = 0;
        for (int i = 0; i < label.length(); i++) {
            char ch = label.charAt(i);
            if (!Character.isLetter(ch)) continue; // skip spaces, punctuation, digits
            int pd = pattern.charAt(pi) - '0';
            int d = digitFor(ch);
            boolean ok = (pd == 0 || pd == 1 || d == -1) || (pd == d);
            if (!ok) return false;
            pi++;
            if (pi == pattern.length()) return true;
        }
        return false;
    }
}
