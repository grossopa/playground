package com.jack.publicform.service;

/**
 * Source of unique submission reference codes. The default implementation draws random
 * codes; tests can override the bean to force collisions and exercise the retry path.
 */
@FunctionalInterface
public interface SubmissionReferenceGenerator {

    String next();
}
