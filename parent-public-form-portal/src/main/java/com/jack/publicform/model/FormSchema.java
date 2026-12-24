package com.jack.publicform.model;

import java.util.List;

public record FormSchema(List<FieldDef> fields) {

    public FormSchema {
        fields = fields == null ? List.of() : fields;
    }
}
