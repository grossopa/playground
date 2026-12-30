package com.jack.publicform.model;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonInclude;

@JsonInclude(JsonInclude.Include.NON_NULL)
public record FieldDef(
        String key,
        FieldType type,
        String label,
        boolean required,
        String placeholder,
        String helpText,
        List<String> options,
        FieldConstraints constraints) {

    public FieldDef {
        options = options == null ? List.of() : List.copyOf(options);
        constraints = constraints == null ? FieldConstraints.NONE : constraints;
    }
}
