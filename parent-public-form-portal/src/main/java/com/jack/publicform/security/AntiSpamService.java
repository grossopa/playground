package com.jack.publicform.security;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;

import org.springframework.stereotype.Service;

import com.jack.publicform.config.PortalProperties;

/**
 * Issues and verifies short-lived, form-bound anti-automation tokens.
 * A token proves the form was rendered by this server and sets a lower bound on
 * time-to-submit without any server-side state.
 */
@Service
public class AntiSpamService {

    public enum TokenStatus {
        OK,
        TOO_FAST,
        EXPIRED,
        INVALID
    }

    private static final String PURPOSE = "form-token";

    private final HmacService hmac;
    private final Clock clock;
    private final long minFillMillis;
    private final long maxAgeMillis;

    public AntiSpamService(HmacService hmac, Clock clock, PortalProperties properties) {
        this.hmac = hmac;
        this.clock = clock;
        this.minFillMillis = properties.security().tokenMinFill().toMillis();
        this.maxAgeMillis = properties.security().tokenMaxAge().toMillis();
    }

    public String issueToken(String formId) {
        return issueToken(formId, clock.millis());
    }

    String issueToken(String formId, long timestampMillis) {
        String nonce = hmac.randomBase64Url(8);
        String signature = hmac.signBase64Url(PURPOSE, payload(timestampMillis, nonce, formId));
        return timestampMillis + "." + nonce + "." + signature;
    }

    public TokenStatus verify(String formId, String token) {
        return verify(formId, token, clock.millis());
    }

    TokenStatus verify(String formId, String token, long nowMillis) {
        if (formId == null || token == null || token.isEmpty() || token.length() > 200) {
            return TokenStatus.INVALID;
        }
        String[] parts = token.split("\\.", -1);
        if (parts.length != 3 || parts[1].isEmpty() || parts[1].length() > 32) {
            return TokenStatus.INVALID;
        }
        long timestamp;
        try {
            timestamp = Long.parseLong(parts[0]);
        } catch (NumberFormatException e) {
            return TokenStatus.INVALID;
        }
        String expected = hmac.signBase64Url(PURPOSE, payload(timestamp, parts[1], formId));
        if (!MessageDigest.isEqual(expected.getBytes(StandardCharsets.UTF_8),
                parts[2].getBytes(StandardCharsets.UTF_8))) {
            return TokenStatus.INVALID;
        }
        long age = nowMillis - timestamp;
        if (age < 0) {
            return TokenStatus.INVALID;
        }
        if (age < minFillMillis) {
            return TokenStatus.TOO_FAST;
        }
        if (age > maxAgeMillis) {
            return TokenStatus.EXPIRED;
        }
        return TokenStatus.OK;
    }

    private static String payload(long timestamp, String nonce, String formId) {
        return timestamp + "." + nonce + "." + formId;
    }
}
