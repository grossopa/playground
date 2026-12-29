package com.jack.publicform.form;

import com.jack.publicform.model.FormSchema;
import com.jack.publicform.model.FormSettings;

public record FormRequest(String title, String slug, String description, FormSettings settings, FormSchema schema,
                          Integer version) {

    public FormRequest(String title, String slug, String description, FormSettings settings, FormSchema schema) {
        this(title, slug, description, settings, schema, null);
    }
}
