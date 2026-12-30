package com.jack.publicform.security;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.util.unit.DataSize;

import com.jack.publicform.config.PortalProperties;
import com.jack.publicform.support.MutableClock;

class AntiSpamServiceTest {

    private static final String FORM_ID = "form-1";

    private MutableClock clock;
    private AntiSpamService antiSpam;

    @BeforeEach
    void setUp() {
        clock = new MutableClock(Instant.parse("2026-12-19T00:00:00Z"));
        PortalProperties properties = new PortalProperties(
                new PortalProperties.Admin("admin", "管理员", "Test-Admin-Pass-2026!"),
                new PortalProperties.Security(
                        "unit-test-secret-0123456789abcdef0123456789abcdef",
                        false, false, false,
                        Duration.ofMillis(1500), Duration.ofHours(12),
                        5, Duration.ofMinutes(1),
                        15, Duration.ofMinutes(5),
                        5, Duration.ofMinutes(10),
                        DataSize.ofKilobytes(64),
                        "memory"),
                new PortalProperties.Upload("./data/uploads", false, Duration.ofHours(24)));
        antiSpam = new AntiSpamService(new HmacService(properties), clock, properties);
    }

    @Test
    void tokenIsTooFastUntilMinFillElapsesThenOkUntilMaxAge() {
        String token = antiSpam.issueToken(FORM_ID);

        assertThat(antiSpam.verify(FORM_ID, token)).isEqualTo(AntiSpamService.TokenStatus.TOO_FAST);

        clock.advance(Duration.ofMillis(1499));
        assertThat(antiSpam.verify(FORM_ID, token)).isEqualTo(AntiSpamService.TokenStatus.TOO_FAST);

        clock.advance(Duration.ofMillis(1));
        assertThat(antiSpam.verify(FORM_ID, token)).isEqualTo(AntiSpamService.TokenStatus.OK);

        clock.advance(Duration.ofHours(12).minusMillis(1500));
        assertThat(antiSpam.verify(FORM_ID, token)).isEqualTo(AntiSpamService.TokenStatus.OK);

        clock.advance(Duration.ofMillis(1));
        assertThat(antiSpam.verify(FORM_ID, token)).isEqualTo(AntiSpamService.TokenStatus.EXPIRED);
    }

    @Test
    void tokenIsBoundToTheFormItWasIssuedFor() {
        String token = antiSpam.issueToken(FORM_ID);
        clock.advance(Duration.ofSeconds(5));

        assertThat(antiSpam.verify("form-2", token)).isEqualTo(AntiSpamService.TokenStatus.INVALID);
        assertThat(antiSpam.verify(FORM_ID, token)).isEqualTo(AntiSpamService.TokenStatus.OK);
    }

    @Test
    void tamperingWithSignatureOrTimestampInvalidatesToken() {
        String token = antiSpam.issueToken(FORM_ID);
        clock.advance(Duration.ofSeconds(5));
        String[] parts = token.split("\\.");

        char flipped = parts[2].charAt(0) == 'A' ? 'B' : 'A';
        String badSignature = parts[0] + "." + parts[1] + "." + flipped + parts[2].substring(1);
        assertThat(antiSpam.verify(FORM_ID, badSignature)).isEqualTo(AntiSpamService.TokenStatus.INVALID);

        String modifiedTimestamp = (Long.parseLong(parts[0]) + 1000) + "." + parts[1] + "." + parts[2];
        assertThat(antiSpam.verify(FORM_ID, modifiedTimestamp)).isEqualTo(AntiSpamService.TokenStatus.INVALID);

        String modifiedNonce = parts[0] + ".AAAAAAAAAAA." + parts[2];
        if (!modifiedNonce.equals(token)) {
            assertThat(antiSpam.verify(FORM_ID, modifiedNonce)).isEqualTo(AntiSpamService.TokenStatus.INVALID);
        }
    }

    @Test
    void futureTimestampsAreRejected() {
        long now = clock.millis();
        String futureToken = antiSpam.issueToken(FORM_ID, now + 10_000);

        assertThat(antiSpam.verify(FORM_ID, futureToken)).isEqualTo(AntiSpamService.TokenStatus.INVALID);
    }

    @Test
    void malformedTokensAreRejected() {
        assertThat(antiSpam.verify(FORM_ID, null)).isEqualTo(AntiSpamService.TokenStatus.INVALID);
        assertThat(antiSpam.verify(FORM_ID, "")).isEqualTo(AntiSpamService.TokenStatus.INVALID);
        assertThat(antiSpam.verify(FORM_ID, "garbage")).isEqualTo(AntiSpamService.TokenStatus.INVALID);
        assertThat(antiSpam.verify(FORM_ID, "a.b")).isEqualTo(AntiSpamService.TokenStatus.INVALID);
        assertThat(antiSpam.verify(FORM_ID, "1.2.3.4")).isEqualTo(AntiSpamService.TokenStatus.INVALID);
        assertThat(antiSpam.verify(FORM_ID, "abc.nonce.sig")).isEqualTo(AntiSpamService.TokenStatus.INVALID);
        assertThat(antiSpam.verify(FORM_ID, ".nonce.sig")).isEqualTo(AntiSpamService.TokenStatus.INVALID);
        assertThat(antiSpam.verify(FORM_ID, "1..sig")).isEqualTo(AntiSpamService.TokenStatus.INVALID);
        assertThat(antiSpam.verify(FORM_ID, "x".repeat(201))).isEqualTo(AntiSpamService.TokenStatus.INVALID);
        assertThat(antiSpam.verify(null, "1.nonce.sig")).isEqualTo(AntiSpamService.TokenStatus.INVALID);
    }

    @Test
    void tokensUseRandomNonces() {
        String first = antiSpam.issueToken(FORM_ID);
        String second = antiSpam.issueToken(FORM_ID);

        assertThat(first).isNotEqualTo(second);
        assertThat(first.split("\\.")).hasSize(3);
    }
}
