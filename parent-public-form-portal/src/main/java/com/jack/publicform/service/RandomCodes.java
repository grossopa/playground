package com.jack.publicform.service;

import java.security.SecureRandom;

public final class RandomCodes {

    private static final SecureRandom RANDOM = new SecureRandom();
    public static final String REFERENCE_ALPHABET = "23456789ABCDEFGHJKMNPQRSTVWXYZ";
    public static final String LOWERCASE_ALPHABET = "23456789abcdefghjkmnpqrstvwxyz";
    public static final int REFERENCE_LENGTH = 10;

    private RandomCodes() {
    }

    public static String code(String alphabet, int length) {
        StringBuilder sb = new StringBuilder(length);
        for (int i = 0; i < length; i++) {
            sb.append(alphabet.charAt(RANDOM.nextInt(alphabet.length())));
        }
        return sb.toString();
    }

    public static String reference() {
        return code(REFERENCE_ALPHABET, REFERENCE_LENGTH);
    }
}
