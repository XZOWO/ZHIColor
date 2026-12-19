package com.naivety.zhicolor.bridge;

import java.text.Normalizer;

public final class LyricTextSanitizer {
    static final int ZERO_WIDTH_SPACE_CODE_POINT = 0x200B;
    static final int WORD_JOINER_CODE_POINT = 0x2060;
    static final int FUNCTION_APPLICATION_CODE_POINT = 0x2061;
    static final int BYTE_ORDER_MARK_CODE_POINT = 0xFEFF;
    static final String ZERO_WIDTH_SPACE = codePointString(ZERO_WIDTH_SPACE_CODE_POINT);
    public static final String WAITING_DOTS_MARKER =
            ZERO_WIDTH_SPACE + codePointString(WORD_JOINER_CODE_POINT);
    public static final String LOADING_DOTS_MARKER =
            ZERO_WIDTH_SPACE + codePointString(FUNCTION_APPLICATION_CODE_POINT);

    private LyricTextSanitizer() {
    }

    public static String removeIgnorableCharacters(String value) {
        if (value == null || value.isEmpty()) {
            return "";
        }
        StringBuilder cleaned = null;
        for (int index = 0; index < value.length(); index++) {
            char character = value.charAt(index);
            if (!isIgnorableCharacter(character)) {
                if (cleaned != null) {
                    cleaned.append(character);
                }
                continue;
            }
            if (cleaned == null) {
                cleaned = new StringBuilder(value.length());
                cleaned.append(value, 0, index);
            }
        }
        return cleaned == null ? value : cleaned.toString();
    }

    static boolean isIgnorableCharacter(char character) {
        return character == ZERO_WIDTH_SPACE_CODE_POINT
                || character == WORD_JOINER_CODE_POINT
                || character == FUNCTION_APPLICATION_CODE_POINT
                || character == BYTE_ORDER_MARK_CODE_POINT;
    }

    /** True when a non-empty official lyric slot contains no visible glyphs. */
    static boolean isPlaceholderOnly(String value) {
        if (value == null || value.isEmpty()) {
            return false;
        }
        for (int offset = 0; offset < value.length();) {
            int codePoint = value.codePointAt(offset);
            offset += Character.charCount(codePoint);
            if (codePoint <= Character.MAX_VALUE
                    && isIgnorableCharacter((char) codePoint)) {
                continue;
            }
            if (!Character.isWhitespace(codePoint) && !Character.isSpaceChar(codePoint)) {
                return false;
            }
        }
        return true;
    }

    /** True when {@code value} is the standalone waiting-dots placeholder token. */
    public static boolean isWaitingDotsMarker(CharSequence value) {
        return isTwoCharMarker(value, ZERO_WIDTH_SPACE_CODE_POINT, WORD_JOINER_CODE_POINT);
    }

    /** True when {@code value} is the lockscreen loading-dots placeholder token. */
    public static boolean isLoadingDotsMarker(CharSequence value) {
        return isTwoCharMarker(
                value, ZERO_WIDTH_SPACE_CODE_POINT, FUNCTION_APPLICATION_CODE_POINT);
    }

    private static boolean isTwoCharMarker(
            CharSequence value, int firstCodePoint, int secondCodePoint) {
        if (value == null || value.length() < 2) {
            return false;
        }
        int start = 0;
        int end = value.length();
        while (start < end && Character.isWhitespace(value.charAt(start))) {
            start++;
        }
        while (end > start && Character.isWhitespace(value.charAt(end - 1))) {
            end--;
        }
        return end - start == 2
                && value.charAt(start) == firstCodePoint
                && value.charAt(start + 1) == secondCodePoint;
    }

    static String codePointString(int codePoint) {
        return new String(Character.toChars(codePoint));
    }
}
