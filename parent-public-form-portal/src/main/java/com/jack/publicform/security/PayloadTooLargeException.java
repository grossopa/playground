package com.jack.publicform.security;

public class PayloadTooLargeException extends RuntimeException {

    public PayloadTooLargeException() {
        super("Payload too large");
    }
}
