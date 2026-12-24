package com.jack.publicform.security;

import org.springframework.stereotype.Component;

/**
 * Pseudonymizes client IP addresses with HMAC-SHA256 before persistence or logging
 * so the database never holds raw personal network identifiers.
 */
@Component
public class IpHasher {

    private final HmacService hmac;

    public IpHasher(HmacService hmac) {
        this.hmac = hmac;
    }

    public String hash(String ip) {
        if (ip == null || ip.isBlank()) {
            return null;
        }
        return hmac.signHex("client-ip", ip.trim());
    }
}
