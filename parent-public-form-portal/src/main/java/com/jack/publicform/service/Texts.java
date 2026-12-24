package com.jack.publicform.service;

import java.util.regex.Pattern;

/**
 * Cleanup for free-text values persisted to storage, audit and logs.
 */
final class Texts {

    private static final Pattern CONTROL = Pattern.compile("[\\x00-\\x1F\\x7F]+");

    private Texts() {
    }

    /** Replaces control characters with spaces and trims; {@code null} stays {@code null}. */
    static String singleLine(String value) {
        if (value == null) {
            return null;
        }
        return CONTROL.matcher(value).replaceAll(" ").trim();
    }

    static String truncate(String value, int max) {
        if (value == null) {
            return null;
        }
        return value.length() <= max ? value : value.substring(0, max);
    }
}
