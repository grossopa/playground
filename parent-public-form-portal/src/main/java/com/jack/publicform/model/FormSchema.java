package com.jack.publicform.model;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public record FormSchema(List<FieldDef> fields, List<LayoutBlock> layout) {

    public FormSchema {
        fields = fields == null ? List.of() : List.copyOf(fields);
        layout = layout == null ? List.of() : List.copyOf(layout);
    }

    /** Legacy schemas persisted before layouts existed have no ordering blocks. */
    public FormSchema(List<FieldDef> fields) {
        this(fields, List.of());
    }

    /**
     * Ordered blocks used for rendering. Schemas stored without a layout fall back to
     * a flat single-column list of their fields.
     */
    public List<LayoutBlock> effectiveLayout() {
        if (!layout.isEmpty()) {
            return layout;
        }
        return fields.stream().map(f -> LayoutBlock.field(f.key(), FieldWidth.FULL)).toList();
    }

    /** A stepped form has STEP blocks at the top level and renders as a wizard. */
    public boolean stepped() {
        List<LayoutBlock> effective = effectiveLayout();
        return !layout.isEmpty() && effective.get(0).kind() == LayoutBlockKind.STEP;
    }

    public Map<String, FieldDef> fieldMap() {
        Map<String, FieldDef> map = new LinkedHashMap<>();
        for (FieldDef field : fields) {
            map.put(field.key(), field);
        }
        return map;
    }
}
