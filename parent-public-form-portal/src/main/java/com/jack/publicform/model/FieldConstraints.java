package com.jack.publicform.model;

import com.fasterxml.jackson.annotation.JsonInclude;

@JsonInclude(JsonInclude.Include.NON_NULL)
public record FieldConstraints(
        Integer minLength,
        Integer maxLength,
        String pattern,
        String minValue,
        String maxValue,
        Integer minSelected,
        Integer maxSelected) {

    public static final FieldConstraints NONE = new FieldConstraints(null, null, null, null, null, null, null);
}
