package com.jack.publicform.model;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.format.ResolverStyle;

public record FormSettings(String submitButtonLabel, String successMessage, FormTheme theme,
                           String opensAt, String closesAt) {

    public static final FormSettings DEFAULT = new FormSettings("提交", "感谢您的提交！", FormTheme.DEFAULT);

    /** Canonical wall-clock format of HTML datetime-local inputs: {@code yyyy-MM-ddTHH:mm}. */
    public static final DateTimeFormatter TIME_FORMAT =
            DateTimeFormatter.ofPattern("uuuu-MM-dd'T'HH:mm").withResolverStyle(ResolverStyle.STRICT);

    public FormSettings {
        theme = theme == null ? FormTheme.DEFAULT : theme;
    }

    public FormSettings(String submitButtonLabel, String successMessage, FormTheme theme) {
        this(submitButtonLabel, successMessage, theme, null, null);
    }

    public FormSettings(String submitButtonLabel, String successMessage) {
        this(submitButtonLabel, successMessage, FormTheme.DEFAULT, null, null);
    }

    public LocalDateTime opensAtTime() {
        return parseTime(opensAt);
    }

    public LocalDateTime closesAtTime() {
        return parseTime(closesAt);
    }

    /** Parses the canonical wall-clock format; blank or malformed values yield {@code null}. */
    public static LocalDateTime parseTime(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return LocalDateTime.parse(value.trim(), TIME_FORMAT);
        } catch (DateTimeParseException e) {
            return null;
        }
    }
}
