package com.jack.publicform.form;

final class SchemaTexts {

    private SchemaTexts() {
    }

    static String clean(String s) {
        return s == null ? "" : s.trim();
    }

    static String trimToNull(String s) {
        String t = clean(s);
        return t.isEmpty() ? null : t;
    }

    static String brief(String s) {
        return s.length() <= 24 ? s : s.substring(0, 24) + "…";
    }
}
