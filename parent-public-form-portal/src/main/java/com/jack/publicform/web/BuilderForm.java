package com.jack.publicform.web;

import java.util.List;

import com.jack.publicform.model.FieldDef;
import com.jack.publicform.model.FormSettings;
import com.jack.publicform.model.FormStatus;

/**
 * JSON shape embedded into the admin form builder page.
 */
public record BuilderForm(
        String id,
        String slug,
        FormStatus status,
        int version,
        String title,
        String description,
        FormSettings settings,
        List<FieldDef> fields) {
}
