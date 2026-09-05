package com.embeddedt.mcdevmcp.utils;

/**
 * Cleans up text captured from external processes (e.g. subprocess stdout/stderr) before it is
 * embedded in a JSON-RPC response.
 * <p>
 * External tools routinely emit ANSI escape codes (colors, progress bars) and other control
 * characters. Our JSON serializer encodes those as {@code \xNN} escapes, which is valid JSON5 but
 * not valid JSON — this breaks MCP clients that parse each line as strict JSON-RPC, effectively
 * dropping the response and making the tool call look like it hung. Strip that noise so responses
 * always round-trip as clean, human-readable JSON.
 */
public final class TextSanitizer {
    private static final char ESC = (char) 0x1B;
    private static final char BEL = (char) 0x07;

    private TextSanitizer() {}

    /** Strips ANSI escape sequences and other control characters, keeping {@code \n}, {@code \r}, {@code \t}. */
    public static String stripAnsiAndControlChars(String text) {
        if (text == null || text.isEmpty()) {
            return text;
        }

        StringBuilder result = new StringBuilder(text.length());
        int i = 0;
        while (i < text.length()) {
            char c = text.charAt(i);
            if (c == ESC) {
                i = skipEscapeSequence(text, i);
                continue;
            }
            if (isStrippedControlChar(c)) {
                i++;
                continue;
            }
            result.append(c);
            i++;
        }
        return result.toString();
    }

    /** Returns the index just past the escape sequence starting at {@code start} (which points at ESC). */
    private static int skipEscapeSequence(String text, int start) {
        int i = start + 1;
        if (i >= text.length()) {
            return i;
        }
        char next = text.charAt(i);
        if (next == '[') {
            // CSI sequence: ESC '[' then parameter/intermediate bytes, then one final byte.
            i++;
            while (i < text.length() && (text.charAt(i) >= 0x20 && text.charAt(i) <= 0x3F)) {
                i++;
            }
            if (i < text.length()) {
                i++; // final byte
            }
            return i;
        }
        if (next == ']') {
            // OSC sequence: ESC ']' ... terminated by BEL or ESC '\'.
            i++;
            while (i < text.length() && text.charAt(i) != BEL
                    && !(text.charAt(i) == ESC && i + 1 < text.length() && text.charAt(i + 1) == '\\')) {
                i++;
            }
            if (i < text.length() && text.charAt(i) == BEL) {
                i++;
            } else if (i < text.length() && text.charAt(i) == ESC) {
                i += 2;
            }
            return i;
        }
        if (next >= '@' && next <= '_') {
            // Other two-byte escape sequence (e.g. ESC 'M' for reverse index).
            return i + 1;
        }
        // Unrecognized; just drop the lone ESC.
        return i;
    }

    private static boolean isStrippedControlChar(char c) {
        if (c == '\n' || c == '\r' || c == '\t') {
            return false;
        }
        return (c <= 0x1F) || (c >= 0x7F && c <= 0x9F);
    }
}
