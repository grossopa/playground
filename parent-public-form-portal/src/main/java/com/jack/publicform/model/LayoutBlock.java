package com.jack.publicform.model;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * One entry of the form layout. FIELD blocks reference a field key plus its width;
 * SUBHEADING, DIVIDER and SECTION are pure presentation blocks. IMAGE carries a
 * same-origin {@code /uploads/...} URL plus optional title (figcaption) and alt text. STEP
 * is a top-level wizard step that owns its child blocks. SECTION nests child blocks (one
 * level deep), either at the root or inside a STEP.
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record LayoutBlock(
        LayoutBlockKind kind,
        String key,
        FieldWidth width,
        String title,
        String description,
        List<LayoutBlock> blocks,
        String image,
        String alt) {

    public LayoutBlock {
        blocks = blocks == null ? List.of() : List.copyOf(blocks);
    }

    public LayoutBlock(LayoutBlockKind kind, String key, FieldWidth width, String title,
                       String description, List<LayoutBlock> blocks) {
        this(kind, key, width, title, description, blocks, null, null);
    }

    public static LayoutBlock field(String key, FieldWidth width) {
        return new LayoutBlock(LayoutBlockKind.FIELD, key, width == null ? FieldWidth.FULL : width,
                null, null, List.of());
    }

    public static LayoutBlock subheading(String title) {
        return new LayoutBlock(LayoutBlockKind.SUBHEADING, null, null, title, null, List.of());
    }

    public static LayoutBlock divider() {
        return new LayoutBlock(LayoutBlockKind.DIVIDER, null, null, null, null, List.of());
    }

    public static LayoutBlock section(String title, String description, List<LayoutBlock> blocks) {
        return new LayoutBlock(LayoutBlockKind.SECTION, null, null, title, description, blocks);
    }

    public static LayoutBlock image(FieldWidth width, String image, String title, String alt) {
        return new LayoutBlock(LayoutBlockKind.IMAGE, null, width == null ? FieldWidth.FULL : width,
                title, null, List.of(), image, alt);
    }

    public static LayoutBlock step(String title, String description, List<LayoutBlock> blocks) {
        return new LayoutBlock(LayoutBlockKind.STEP, null, null, title, description, blocks);
    }
}
