package com.jack.publicform.form;

import java.util.regex.Pattern;

/**
 * Wire formats shared by schema validation, submission validation and request routing.
 */
public final class FormPatterns {

    /** Public slug grammar: used for {@code /f/{slug}} and admin form slugs. */
    public static final String SLUG = "[a-z0-9][a-z0-9-]{0,58}[a-z0-9]";
    public static final Pattern SLUG_PATTERN = Pattern.compile("^" + SLUG + "$");
    public static final Pattern SUBMIT_PATH = Pattern.compile("^/f/" + SLUG + "$");
    public static final Pattern NUMBER = Pattern.compile("^-?(?:0|[1-9]\\d{0,17})(?:\\.\\d{1,6})?$");
    public static final Pattern DATE = Pattern.compile("^\\d{4}-\\d{2}-\\d{2}$");

    private FormPatterns() {
    }
}
