package com.jack.publicform.model;

import java.util.Locale;

/**
 * Built-in preset themes for public form pages. The allowlist is closed on purpose:
 * admins pick an enum value, never arbitrary CSS or colors.
 */
public enum FormTheme {
    DEFAULT,
    OCEAN,
    FOREST,
    AMBER,
    VIOLET,
    GRAPHITE;

    public String cssId() {
        return name().toLowerCase(Locale.ROOT);
    }
}
