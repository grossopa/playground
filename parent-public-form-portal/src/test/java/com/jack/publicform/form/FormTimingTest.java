package com.jack.publicform.form;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.Locale;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.i18n.LocaleContextHolder;

import com.jack.publicform.i18n.Messages;
import com.jack.publicform.model.FormAvailability;
import com.jack.publicform.model.FormSettings;
import com.jack.publicform.model.FormTheme;
import com.jack.publicform.support.TestMessages;

class FormTimingTest {

    // 2026-12-26T00:00Z is 2026-12-26 08:00 in Asia/Shanghai.
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-26T00:00:00Z"), ZoneOffset.UTC);

    private final Messages messages = TestMessages.create();

    @AfterEach
    void resetLocale() {
        LocaleContextHolder.resetLocaleContext();
    }

    private static FormSettings window(String opensAt, String closesAt) {
        return new FormSettings("提交", "感谢", FormTheme.DEFAULT, opensAt, closesAt);
    }

    private static FormTiming timing(String zone) {
        return new FormTiming(CLOCK, TestMessages.create(), zone);
    }

    @Test
    void evaluatesOpenInclusiveCloseExclusiveInConfiguredZone() {
        FormTiming shanghai = timing("Asia/Shanghai");
        assertThat(shanghai.nowLocal()).isEqualTo(LocalDateTime.of(2026, 12, 26, 8, 0));
        assertThat(shanghai.zone()).isEqualTo(ZoneId.of("Asia/Shanghai"));

        assertThat(shanghai.availability(window(null, null))).isEqualTo(FormAvailability.AVAILABLE);
        assertThat(shanghai.availability(window("2026-12-26T08:00", null))).isEqualTo(FormAvailability.AVAILABLE);
        assertThat(shanghai.availability(window("2026-12-26T08:01", null))).isEqualTo(FormAvailability.NOT_OPEN);
        assertThat(shanghai.availability(window(null, "2026-12-26T08:01"))).isEqualTo(FormAvailability.AVAILABLE);
        assertThat(shanghai.availability(window(null, "2026-12-26T08:00"))).isEqualTo(FormAvailability.EXPIRED);
        assertThat(shanghai.availability(window("2026-12-26T07:00", "2026-12-26T09:00")))
                .isEqualTo(FormAvailability.AVAILABLE);
        assertThat(shanghai.availability(window("2026-12-26T08:01", "2026-12-26T09:00")))
                .isEqualTo(FormAvailability.NOT_OPEN);
        assertThat(shanghai.availability(window("2026-12-26T07:00", "2026-12-26T08:00")))
                .isEqualTo(FormAvailability.EXPIRED);
        assertThat(shanghai.availability(window("2026-12-26T09:00", "2026-12-26T10:00")))
                .isEqualTo(FormAvailability.NOT_OPEN);

        FormTiming utc = timing("UTC");
        assertThat(utc.nowLocal()).isEqualTo(LocalDateTime.of(2026, 12, 26, 0, 0));
        assertThat(utc.availability(window("2026-12-26T00:30", null))).isEqualTo(FormAvailability.NOT_OPEN);
        assertThat(shanghai.availability(window("2026-12-26T00:30", null)))
                .isEqualTo(FormAvailability.AVAILABLE);
    }

    @Test
    void blankZoneFallsBackToSystemZoneAndInvalidZoneFailsFast() {
        assertThat(timing("").zone()).isEqualTo(ZoneId.systemDefault());
        assertThat(timing("  ").zone()).isEqualTo(ZoneId.systemDefault());
        assertThat(new FormTiming(CLOCK, messages, null).zone()).isEqualTo(ZoneId.systemDefault());
        assertThatThrownBy(() -> timing("Mars/Olympus"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("portal.time-zone");
    }

    @Test
    void formatsStoredTimesAndDisplaysZone() {
        FormTiming shanghai = timing("Asia/Shanghai");
        assertThat(shanghai.format("2026-12-27T09:05")).isEqualTo("2026-12-27 09:05");
        assertThat(shanghai.format(null)).isNull();
        assertThat(shanghai.format(" ")).isNull();
        assertThat(shanghai.format("2026-12-27 09:05")).isNull();
        assertThat(shanghai.displayZone()).isEqualTo("Asia/Shanghai (UTC+08:00)");
        assertThat(timing("UTC").displayZone()).isEqualTo("UTC");
        assertThat(timing("Asia/Kolkata").displayZone()).isEqualTo("Asia/Kolkata (UTC+05:30)");
    }

    @Test
    void parsesOnlyStrictCanonicalTimestamps() {
        assertThat(FormSettings.parseTime("2024-02-29T23:59")).isEqualTo(LocalDateTime.of(2024, 2, 29, 23, 59));
        for (String invalid : new String[]{
                null, "", "   ", "2026-12-26 10:00", "2026-12-26T10:00:00", "2026-12-26T24:00",
                "2026-12-26T10:60", "2025-02-29T10:00", "2026-02-30T10:00", "2026/12/26T10:00",
                "2026-12-26T10:00Z", "2026-12-26T10:00+08:00", "2026-12-26T9:00"}) {
            assertThat(FormSettings.parseTime(invalid)).as("parse " + invalid).isNull();
        }
    }

    @Test
    void windowTextFollowsCurrentLocale() {
        FormTiming shanghai = timing("Asia/Shanghai");
        LocaleContextHolder.setLocale(Locale.SIMPLIFIED_CHINESE);
        assertThat(shanghai.windowText(window("2026-12-27T09:00", "2026-12-31T18:00")))
                .isEqualTo("开放 2026-12-27 09:00 · 截止 2026-12-31 18:00");
        assertThat(shanghai.windowText(window("2026-12-27T09:00", null)))
                .isEqualTo("开放 2026-12-27 09:00 起");
        assertThat(shanghai.windowText(window(null, "2026-12-31T18:00")))
                .isEqualTo("截止 2026-12-31 18:00");
        assertThat(shanghai.windowText(window(null, null))).isNull();

        LocaleContextHolder.setLocale(Locale.ENGLISH);
        assertThat(shanghai.windowText(window("2026-12-27T09:00", "2026-12-31T18:00")))
                .isEqualTo("Opens 2026-12-27 09:00 · Closes 2026-12-31 18:00");
        assertThat(shanghai.windowText(window("2026-12-27T09:00", null)))
                .isEqualTo("Opens 2026-12-27 09:00");

        LocaleContextHolder.setLocale(Locale.JAPANESE);
        assertThat(shanghai.windowText(window("2026-12-27T09:00", "2026-12-31T18:00")))
                .isEqualTo("受付開始 2026-12-27 09:00 · 締切 2026-12-31 18:00");
        assertThat(shanghai.windowText(window(null, "2026-12-31T18:00")))
                .isEqualTo("2026-12-31 18:00 締切");
    }
}
