package com.jack.publicform.form;

import java.util.List;

public class SchemaValidationException extends RuntimeException {

    private final List<String> errors;

    public SchemaValidationException(List<String> errors) {
        super("Form schema validation failed");
        this.errors = errors.size() > 50 ? List.copyOf(errors.subList(0, 50)) : List.copyOf(errors);
    }

    public List<String> errors() {
        return errors;
    }
}
