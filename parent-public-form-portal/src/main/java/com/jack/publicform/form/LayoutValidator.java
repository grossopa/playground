package com.jack.publicform.form;

import static com.jack.publicform.form.SchemaTexts.clean;
import static com.jack.publicform.form.SchemaTexts.trimToNull;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import com.jack.publicform.i18n.Messages;
import com.jack.publicform.model.FieldWidth;
import com.jack.publicform.model.LayoutBlock;
import com.jack.publicform.model.LayoutBlockKind;

/**
 * Validates the ordered layout tree. Every field must be referenced exactly once,
 * presentation blocks are trimmed and size-limited, STEP may only appear at the top
 * level, and SECTION may nest one level deep either at the root or inside a STEP.
 */
final class LayoutValidator {

    private final Messages messages;
    private final List<String> errors;
    private final Set<String> fieldKeys;
    private final Set<String> seenKeys = new HashSet<>();
    private int blockIndex;
    private int sectionCount;
    private int subheadingCount;
    private int dividerCount;
    private int stepCount;
    private boolean blockLimitReported;

    LayoutValidator(Messages messages, List<String> errors, Set<String> fieldKeys) {
        this.messages = messages;
        this.errors = errors;
        this.fieldKeys = fieldKeys;
    }

    boolean hasSeen(String key) {
        return seenKeys.contains(key);
    }

    List<LayoutBlock> normalize(List<LayoutBlock> blocks, int depth, LayoutBlockKind containerKind) {
        List<LayoutBlock> out = new ArrayList<>();
        for (LayoutBlock in : blocks) {
            blockIndex++;
            if (blockIndex > FormSchemaValidator.MAX_LAYOUT_BLOCKS) {
                if (!blockLimitReported) {
                    errors.add(messages.get("schema.tooManyBlocks",
                            Integer.toString(FormSchemaValidator.MAX_LAYOUT_BLOCKS)));
                    blockLimitReported = true;
                }
                break;
            }
            String prefix = messages.get("schema.layoutBlockPrefix", Integer.toString(blockIndex));
            if (in == null) {
                errors.add(messages.get("schema.layoutBlockRequired", prefix));
                continue;
            }
            LayoutBlockKind kind = in.kind();
            if (kind == null) {
                errors.add(messages.get("schema.layoutKindInvalid", prefix));
                continue;
            }
            int before = errors.size();
            switch (kind) {
                case FIELD -> {
                    String key = clean(in.key());
                    if (key.isEmpty()) {
                        errors.add(messages.get("schema.layoutFieldKeyRequired", prefix));
                    } else {
                        if (!seenKeys.add(key)) {
                            errors.add(messages.get("schema.layoutFieldDuplicate", prefix, key));
                        }
                        if (!fieldKeys.contains(key)) {
                            errors.add(messages.get("schema.layoutFieldUnknown", prefix, key));
                        }
                    }
                    if (errors.size() == before) {
                        FieldWidth width = in.width() == null ? FieldWidth.FULL : in.width();
                        out.add(LayoutBlock.field(key, width));
                    }
                }
                case SUBHEADING -> {
                    subheadingCount++;
                    if (subheadingCount == FormSchemaValidator.MAX_SUBHEADINGS + 1) {
                        errors.add(messages.get("schema.tooManySubheadings",
                                Integer.toString(FormSchemaValidator.MAX_SUBHEADINGS)));
                    }
                    String title = clean(in.title());
                    if (title.isEmpty()) {
                        errors.add(messages.get("schema.subheadingRequired", prefix));
                    } else if (title.length() > FormSchemaValidator.SUBHEADING_MAX_LENGTH) {
                        errors.add(messages.get("schema.subheadingTooLong", prefix,
                                Integer.toString(FormSchemaValidator.SUBHEADING_MAX_LENGTH)));
                    }
                    if (errors.size() == before) {
                        out.add(LayoutBlock.subheading(title));
                    }
                }
                case DIVIDER -> {
                    dividerCount++;
                    if (dividerCount == FormSchemaValidator.MAX_DIVIDERS + 1) {
                        errors.add(messages.get("schema.tooManyDividers",
                                Integer.toString(FormSchemaValidator.MAX_DIVIDERS)));
                    }
                    out.add(LayoutBlock.divider());
                }
                case SECTION -> {
                    if (containerKind != null && containerKind != LayoutBlockKind.STEP) {
                        errors.add(messages.get("schema.sectionNested", prefix));
                        continue;
                    }
                    sectionCount++;
                    if (sectionCount == FormSchemaValidator.MAX_SECTIONS + 1) {
                        errors.add(messages.get("schema.tooManySections",
                                Integer.toString(FormSchemaValidator.MAX_SECTIONS)));
                    }
                    String title = clean(in.title());
                    if (title.isEmpty()) {
                        errors.add(messages.get("schema.sectionTitleRequired", prefix));
                    } else if (title.length() > FormSchemaValidator.SECTION_TITLE_MAX_LENGTH) {
                        errors.add(messages.get("schema.sectionTitleTooLong", prefix,
                                Integer.toString(FormSchemaValidator.SECTION_TITLE_MAX_LENGTH)));
                    }
                    String description = trimToNull(in.description());
                    if (description != null && description.length() > FormSchemaValidator.SECTION_DESCRIPTION_MAX_LENGTH) {
                        errors.add(messages.get("schema.sectionDescriptionTooLong", prefix,
                                Integer.toString(FormSchemaValidator.SECTION_DESCRIPTION_MAX_LENGTH)));
                    }
                    List<LayoutBlock> childrenIn = in.blocks();
                    if (childrenIn.isEmpty()) {
                        errors.add(messages.get("schema.sectionEmpty", prefix));
                    }
                    List<LayoutBlock> children = normalize(childrenIn, depth + 1, LayoutBlockKind.SECTION);
                    if (errors.size() == before) {
                        out.add(LayoutBlock.section(title, description, children));
                    }
                }
                case STEP -> {
                    if (depth > 0) {
                        errors.add(messages.get("schema.stepNested", prefix));
                        continue;
                    }
                    stepCount++;
                    if (stepCount == FormSchemaValidator.MAX_STEPS + 1) {
                        errors.add(messages.get("schema.tooManySteps",
                                Integer.toString(FormSchemaValidator.MAX_STEPS)));
                    }
                    String title = clean(in.title());
                    if (title.isEmpty()) {
                        errors.add(messages.get("schema.stepTitleRequired", prefix));
                    } else if (title.length() > FormSchemaValidator.STEP_TITLE_MAX_LENGTH) {
                        errors.add(messages.get("schema.stepTitleTooLong", prefix,
                                Integer.toString(FormSchemaValidator.STEP_TITLE_MAX_LENGTH)));
                    }
                    String description = trimToNull(in.description());
                    if (description != null && description.length() > FormSchemaValidator.STEP_DESCRIPTION_MAX_LENGTH) {
                        errors.add(messages.get("schema.stepDescriptionTooLong", prefix,
                                Integer.toString(FormSchemaValidator.STEP_DESCRIPTION_MAX_LENGTH)));
                    }
                    List<LayoutBlock> childrenIn = in.blocks();
                    if (childrenIn.isEmpty()) {
                        errors.add(messages.get("schema.stepEmpty", prefix));
                    }
                    List<LayoutBlock> children = normalize(childrenIn, depth + 1, LayoutBlockKind.STEP);
                    if (errors.size() == before) {
                        out.add(LayoutBlock.step(title, description, children));
                    }
                }
                case IMAGE -> {
                    String src = trimToNull(in.image());
                    if (src == null) {
                        errors.add(messages.get("schema.imageRequired", prefix));
                    } else if (!FormPatterns.UPLOAD_URL_PATTERN.matcher(src).matches()) {
                        errors.add(messages.get("schema.imageInvalid", prefix));
                    }
                    String title = trimToNull(in.title());
                    if (title != null && title.length() > FormSchemaValidator.IMAGE_TITLE_MAX_LENGTH) {
                        errors.add(messages.get("schema.imageTitleTooLong", prefix,
                                Integer.toString(FormSchemaValidator.IMAGE_TITLE_MAX_LENGTH)));
                    }
                    String alt = trimToNull(in.alt());
                    if (alt != null && alt.length() > FormSchemaValidator.IMAGE_ALT_MAX_LENGTH) {
                        errors.add(messages.get("schema.imageAltTooLong", prefix,
                                Integer.toString(FormSchemaValidator.IMAGE_ALT_MAX_LENGTH)));
                    }
                    FieldWidth width = in.width() == null ? FieldWidth.FULL : in.width();
                    if (errors.size() == before) {
                        out.add(LayoutBlock.image(width, src, title, alt));
                    }
                }
            }
        }
        return out;
    }
}
