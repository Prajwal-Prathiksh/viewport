package com.viewport.tv;

/** Cleans app labels before Home draws them: some apps put bidi overrides, newlines or very long text in theirs. */
final class AppLabels {
    private AppLabels() {}

    /**
     * An app's label as Home shows it: control, format (bidi overrides, zero width joiners),
     * line and paragraph separator characters become spaces, runs of spaces collapse, at most 40
     * characters (never cutting a surrogate pair), the fallback (package name) when nothing is left.
     */
    static String clean(String s, String fallback) {
        if (s == null) return fallback;
        StringBuilder b = new StringBuilder(Math.min(s.length(), 48));
        boolean space = true; // leading spaces are dropped too
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            int type = Character.getType(c);
            boolean blank = c == ' '
                    || Character.isISOControl(c)
                    || Character.isWhitespace(c)
                    || type == Character.FORMAT
                    || type == Character.LINE_SEPARATOR
                    || type == Character.PARAGRAPH_SEPARATOR
                    || type == Character.SPACE_SEPARATOR;
            if (blank) {
                if (!space) b.append(' ');
                space = true;
                continue;
            }
            boolean pair =
                    Character.isHighSurrogate(c) && i + 1 < s.length() && Character.isLowSurrogate(s.charAt(i + 1));
            if (b.length() + (pair ? 2 : 1) > 40) break;
            b.append(c);
            if (pair) b.append(s.charAt(++i));
            space = false;
        }
        String out = b.toString().trim();
        return out.isEmpty() ? fallback : out;
    }
}
