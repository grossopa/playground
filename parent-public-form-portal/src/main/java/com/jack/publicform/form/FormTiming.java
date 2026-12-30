package com.jack.publicform.form;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import com.jack.publicform.i18n.Messages;
import com.jack.publicform.model.FormAvailability;
import com.jack.publicform.model.FormSettings;

/**
 * Evaluates and formats optional form availability windows. Stored wall-clock values are
 * interpreted in {@code portal.time-zone} (default: JVM time zone); a form is available
 * while {@code opensAt <= now < closesAt}.
 */
@Component
public final class FormTiming {

    private static final DateTimeFormatter DISPLAY_FORMAT = DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm");

    private final Clock clock;
    private final ZoneId zone;
    private final Messages messages;

    public FormTiming(Clock clock, Messages messages, @Value("${portal.time-zone:}") String timeZone) {
        this.clock = clock;
        this.messages = messages;
        String configured = timeZone == null ? "" : timeZone.trim();
        if (configured.isEmpty()) {
            this.zone = ZoneId.systemDefault();
        } else {
            try {
                this.zone = ZoneId.of(configured);
            } catch (RuntimeException e) {
                throw new IllegalStateException("Invalid portal.time-zone: " + configured, e);
            }
        }
    }

    public ZoneId zone() {
        return zone;
    }

    public LocalDateTime nowLocal() {
        return LocalDateTime.now(clock.withZone(zone));
    }

    public FormAvailability availability(FormSettings settings) {
        LocalDateTime now = nowLocal();
        LocalDateTime opensAt = settings.opensAtTime();
        if (opensAt != null && now.isBefore(opensAt)) {
            return FormAvailability.NOT_OPEN;
        }
        LocalDateTime closesAt = settings.closesAtTime();
        if (closesAt != null && !now.isBefore(closesAt)) {
            return FormAvailability.EXPIRED;
        }
        return FormAvailability.AVAILABLE;
    }

    /** Formats a stored time for display, or {@code null} when unset or malformed. */
    public String format(String storedTime) {
        LocalDateTime time = FormSettings.parseTime(storedTime);
        return time == null ? null : DISPLAY_FORMAT.format(time);
    }

    /** Human-readable server time zone, e.g. {@code Asia/Shanghai (UTC+08:00)}. */
    public String displayZone() {
        ZonedDateTime now = ZonedDateTime.now(clock.withZone(zone));
        String offsetId = now.getOffset().getId();
        String utcOffset = offsetId.equals("Z") ? "UTC" : "UTC" + offsetId;
        String id = zone.getId();
        return id.equals("UTC") || id.equals("Z") || id.equals(utcOffset) ? utcOffset : id + " (" + utcOffset + ")";
    }

    /** Localized schedule summary such as "开放 2026-12-27 09:00 · 截止 2026-12-31 18:00", or {@code null}. */
    public String windowText(FormSettings settings) {
        String opens = format(settings.opensAt());
        String closes = format(settings.closesAt());
        if (opens != null && closes != null) {
            return messages.get("window.both", opens, closes);
        }
        if (opens != null) {
            return messages.get("window.opensOnly", opens);
        }
        if (closes != null) {
            return messages.get("window.closesOnly", closes);
        }
        return null;
    }
}
