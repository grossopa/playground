package com.jack.publicform.web;

import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;

import org.springframework.stereotype.Component;

import com.jack.publicform.form.FormTiming;

@Component
public class Fmt {

    private final DateTimeFormatter local;

    public Fmt(FormTiming timing) {
        this.local = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss").withZone(timing.zone());
    }

    public String ts(OffsetDateTime time) {
        return time == null ? "—" : local.format(time);
    }

    public static String shortHash(String hash) {
        if (hash == null || hash.isBlank()) {
            return "—";
        }
        return hash.length() <= 12 ? hash : hash.substring(0, 12);
    }

    public static String truncate(String value, int max) {
        if (value == null) {
            return "";
        }
        return value.length() <= max ? value : value.substring(0, max) + "…";
    }
}
