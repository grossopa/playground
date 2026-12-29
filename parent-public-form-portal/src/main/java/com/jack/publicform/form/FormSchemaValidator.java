package com.jack.publicform.form;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

import org.springframework.stereotype.Component;

import com.jack.publicform.i18n.Messages;
import com.jack.publicform.model.FieldConstraints;
import com.jack.publicform.model.FieldDef;
import com.jack.publicform.model.FieldType;
import com.jack.publicform.model.FieldWidth;
import com.jack.publicform.model.FormSchema;
import com.jack.publicform.model.FormSettings;
import com.jack.publicform.model.FormTheme;
import com.jack.publicform.model.LayoutBlock;
import com.jack.publicform.model.LayoutBlockKind;

/**
 * Validates and normalizes admin-authored form definitions so that all downstream
 * code can rely on a small, well-formed schema.
 */
@Component
public class FormSchemaValidator {

    public static final int MAX_FIELDS = 40;
    public static final int MAX_OPTIONS = 50;
    public static final int TEXT_MAX_LENGTH = 200;
    public static final int TEXTAREA_MAX_LENGTH = 2000;
    public static final int TITLE_MAX_LENGTH = 150;
    public static final int DESCRIPTION_MAX_LENGTH = 2000;
    public static final int LABEL_MAX_LENGTH = 120;
    public static final int SUBMIT_LABEL_MAX_LENGTH = 30;
    public static final int SUCCESS_MESSAGE_MAX_LENGTH = 500;
    public static final int PLACEHOLDER_MAX_LENGTH = 120;
    public static final int HELP_TEXT_MAX_LENGTH = 300;
    public static final int PATTERN_MAX_LENGTH = 200;
    public static final int OPTION_MAX_LENGTH = 80;
    public static final int SUBHEADING_MAX_LENGTH = 120;
    public static final int SECTION_TITLE_MAX_LENGTH = 120;
    public static final int SECTION_DESCRIPTION_MAX_LENGTH = 300;
    public static final int MAX_LAYOUT_BLOCKS = 80;
    public static final int MAX_SECTIONS = 10;
    public static final int MAX_SUBHEADINGS = 20;
    public static final int MAX_DIVIDERS = 20;
    public static final int IMAGE_TITLE_MAX_LENGTH = 120;
    public static final int IMAGE_ALT_MAX_LENGTH = 120;

    private static final Pattern KEY_PATTERN = Pattern.compile("^[a-z][a-z0-9_]{0,39}$");

    private final Messages messages;

    public FormSchemaValidator(Messages messages) {
        this.messages = messages;
    }

    public record ValidatedForm(String title, String description, FormSettings settings, FormSchema schema) {
    }

    public ValidatedForm validate(FormRequest req) {
        if (req == null) {
            throw new SchemaValidationException(List.of(messages.get("schema.requestEmpty")));
        }
        List<String> errors = new ArrayList<>();

        String title = clean(req.title());
        if (title.isEmpty()) {
            errors.add(messages.get("schema.titleRequired"));
        } else if (title.length() > TITLE_MAX_LENGTH) {
            errors.add(messages.get("schema.titleTooLong", Integer.toString(TITLE_MAX_LENGTH)));
        }

        String description = clean(req.description());
        if (description.length() > DESCRIPTION_MAX_LENGTH) {
            errors.add(messages.get("schema.descriptionTooLong", Integer.toString(DESCRIPTION_MAX_LENGTH)));
        }

        FormSettings settingsIn = req.settings();
        String submitLabel = settingsIn == null ? "" : clean(settingsIn.submitButtonLabel());
        if (submitLabel.isEmpty()) {
            submitLabel = messages.get("form.defaultSubmitLabel");
        } else if (submitLabel.length() > SUBMIT_LABEL_MAX_LENGTH) {
            errors.add(messages.get("schema.submitLabelTooLong", Integer.toString(SUBMIT_LABEL_MAX_LENGTH)));
        }
        String successMessage = settingsIn == null ? "" : clean(settingsIn.successMessage());
        if (successMessage.isEmpty()) {
            successMessage = messages.get("form.defaultSuccessMessage");
        } else if (successMessage.length() > SUCCESS_MESSAGE_MAX_LENGTH) {
            errors.add(messages.get("schema.successMessageTooLong", Integer.toString(SUCCESS_MESSAGE_MAX_LENGTH)));
        }
        FormTheme theme = settingsIn == null || settingsIn.theme() == null
                ? FormTheme.DEFAULT : settingsIn.theme();
        String opensAt = normalizeTime(settingsIn == null ? null : settingsIn.opensAt(),
                "schema.opensAtFormat", errors);
        String closesAt = normalizeTime(settingsIn == null ? null : settingsIn.closesAt(),
                "schema.closesAtFormat", errors);
        if (opensAt != null && closesAt != null
                && !FormSettings.parseTime(closesAt).isAfter(FormSettings.parseTime(opensAt))) {
            errors.add(messages.get("schema.timeRangeInvalid"));
        }
        FormSettings settings = new FormSettings(submitLabel, successMessage, theme, opensAt, closesAt);

        FormSchema schemaIn = req.schema();
        List<FieldDef> fieldsIn = schemaIn == null ? List.of() : schemaIn.fields();
        if (fieldsIn.isEmpty()) {
            errors.add(messages.get("schema.fieldsRequired"));
        }
        if (fieldsIn.size() > MAX_FIELDS) {
            errors.add(messages.get("schema.tooManyFields", Integer.toString(MAX_FIELDS)));
        }

        List<FieldDef> normalized = new ArrayList<>();
        Set<String> keys = new HashSet<>();
        int limit = Math.min(fieldsIn.size(), MAX_FIELDS);
        for (int i = 0; i < limit; i++) {
            FieldDef field = validateField(fieldsIn.get(i), i, keys, errors);
            if (field != null) {
                normalized.add(field);
            }
        }

        List<LayoutBlock> layoutIn = schemaIn == null ? List.of() : schemaIn.layout();
        List<LayoutBlock> layout;
        if (layoutIn.isEmpty()) {
            layout = normalized.stream().map(f -> LayoutBlock.field(f.key(), FieldWidth.FULL)).toList();
        } else {
            LayoutCollector collector = new LayoutCollector(errors, keys);
            layout = collector.normalize(layoutIn, 0);
            for (FieldDef field : normalized) {
                if (!collector.seenKeys.contains(field.key())) {
                    errors.add(messages.get("schema.layoutFieldMissing", field.key()));
                }
            }
        }

        if (!errors.isEmpty()) {
            throw new SchemaValidationException(errors);
        }
        return new ValidatedForm(title, description, settings,
                new FormSchema(List.copyOf(normalized), List.copyOf(layout)));
    }

    /**
     * Validates the ordered layout tree. Every field must be referenced exactly once,
     * presentation blocks are trimmed and size-limited, and SECTION may not nest.
     */
    private final class LayoutCollector {

        private final List<String> errors;
        private final Set<String> fieldKeys;
        private final Set<String> seenKeys = new HashSet<>();
        private int blockIndex;
        private int sectionCount;
        private int subheadingCount;
        private int dividerCount;
        private boolean blockLimitReported;

        private LayoutCollector(List<String> errors, Set<String> fieldKeys) {
            this.errors = errors;
            this.fieldKeys = fieldKeys;
        }

        private List<LayoutBlock> normalize(List<LayoutBlock> blocks, int depth) {
            List<LayoutBlock> out = new ArrayList<>();
            for (LayoutBlock in : blocks) {
                blockIndex++;
                if (blockIndex > MAX_LAYOUT_BLOCKS) {
                    if (!blockLimitReported) {
                        errors.add(messages.get("schema.tooManyBlocks", Integer.toString(MAX_LAYOUT_BLOCKS)));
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
                        if (subheadingCount == MAX_SUBHEADINGS + 1) {
                            errors.add(messages.get("schema.tooManySubheadings", Integer.toString(MAX_SUBHEADINGS)));
                        }
                        String title = clean(in.title());
                        if (title.isEmpty()) {
                            errors.add(messages.get("schema.subheadingRequired", prefix));
                        } else if (title.length() > SUBHEADING_MAX_LENGTH) {
                            errors.add(messages.get("schema.subheadingTooLong", prefix,
                                    Integer.toString(SUBHEADING_MAX_LENGTH)));
                        }
                        if (errors.size() == before) {
                            out.add(LayoutBlock.subheading(title));
                        }
                    }
                    case DIVIDER -> {
                        dividerCount++;
                        if (dividerCount == MAX_DIVIDERS + 1) {
                            errors.add(messages.get("schema.tooManyDividers", Integer.toString(MAX_DIVIDERS)));
                        }
                        out.add(LayoutBlock.divider());
                    }
                    case SECTION -> {
                        if (depth > 0) {
                            errors.add(messages.get("schema.sectionNested", prefix));
                            continue;
                        }
                        sectionCount++;
                        if (sectionCount == MAX_SECTIONS + 1) {
                            errors.add(messages.get("schema.tooManySections", Integer.toString(MAX_SECTIONS)));
                        }
                        String title = clean(in.title());
                        if (title.isEmpty()) {
                            errors.add(messages.get("schema.sectionTitleRequired", prefix));
                        } else if (title.length() > SECTION_TITLE_MAX_LENGTH) {
                            errors.add(messages.get("schema.sectionTitleTooLong", prefix,
                                    Integer.toString(SECTION_TITLE_MAX_LENGTH)));
                        }
                        String description = trimToNull(in.description());
                        if (description != null && description.length() > SECTION_DESCRIPTION_MAX_LENGTH) {
                            errors.add(messages.get("schema.sectionDescriptionTooLong", prefix,
                                    Integer.toString(SECTION_DESCRIPTION_MAX_LENGTH)));
                        }
                        List<LayoutBlock> childrenIn = in.blocks();
                        if (childrenIn.isEmpty()) {
                            errors.add(messages.get("schema.sectionEmpty", prefix));
                        }
                        List<LayoutBlock> children = normalize(childrenIn, depth + 1);
                        if (errors.size() == before) {
                            out.add(LayoutBlock.section(title, description, children));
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
                        if (title != null && title.length() > IMAGE_TITLE_MAX_LENGTH) {
                            errors.add(messages.get("schema.imageTitleTooLong", prefix,
                                    Integer.toString(IMAGE_TITLE_MAX_LENGTH)));
                        }
                        String alt = trimToNull(in.alt());
                        if (alt != null && alt.length() > IMAGE_ALT_MAX_LENGTH) {
                            errors.add(messages.get("schema.imageAltTooLong", prefix,
                                    Integer.toString(IMAGE_ALT_MAX_LENGTH)));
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

    private FieldDef validateField(FieldDef in, int index, Set<String> keys, List<String> errors) {
        String prefix = messages.get("schema.fieldPrefix", Integer.toString(index + 1));
        if (in == null) {
            errors.add(messages.get("schema.fieldConfigRequired", prefix));
            return null;
        }
        int before = errors.size();

        String key = clean(in.key());
        if (key.isEmpty()) {
            errors.add(messages.get("schema.keyRequired", prefix));
        } else if (!KEY_PATTERN.matcher(key).matches()) {
            errors.add(messages.get("schema.keyInvalid", prefix));
        } else if (!keys.add(key)) {
            errors.add(messages.get("schema.keyDuplicate", prefix, key));
        }

        String label = clean(in.label());
        if (label.isEmpty()) {
            errors.add(messages.get("schema.labelRequired", prefix));
        } else if (label.length() > LABEL_MAX_LENGTH) {
            errors.add(messages.get("schema.labelTooLong", prefix, Integer.toString(LABEL_MAX_LENGTH)));
        }
        String id = label.isEmpty() ? prefix : messages.get("schema.fieldWithLabel", prefix, brief(label));

        FieldType type = in.type();
        if (type == null) {
            errors.add(messages.get("schema.fieldTypeInvalid", prefix));
            return null;
        }

        String placeholder = trimToNull(in.placeholder());
        if (placeholder != null && placeholder.length() > PLACEHOLDER_MAX_LENGTH) {
            errors.add(messages.get("schema.placeholderTooLong", id));
        }
        String helpText = trimToNull(in.helpText());
        if (helpText != null && helpText.length() > HELP_TEXT_MAX_LENGTH) {
            errors.add(messages.get("schema.helpTextTooLong", id));
        }

        List<String> optionsIn = in.options() == null ? List.of() : in.options();
        FieldConstraints c = in.constraints() == null ? FieldConstraints.NONE : in.constraints();
        boolean required = in.required();
        List<String> options = List.of();
        FieldConstraints normalizedConstraints = FieldConstraints.NONE;

        switch (type) {
            case TEXT, TEXTAREA -> {
                if (!optionsIn.isEmpty()) {
                    errors.add(messages.get("schema.textNoOptions", id));
                }
                int hardMax = type == FieldType.TEXT ? TEXT_MAX_LENGTH : TEXTAREA_MAX_LENGTH;
                Integer min = c.minLength();
                Integer max = c.maxLength();
                if (min != null && min < 0) {
                    errors.add(messages.get("schema.minLengthNegative", id));
                    min = null;
                }
                if (max == null) {
                    max = hardMax;
                } else if (max < 1 || max > hardMax) {
                    errors.add(messages.get("schema.maxLengthRange", id, Integer.toString(hardMax)));
                    max = null;
                }
                if (min != null && max != null && min > max) {
                    errors.add(messages.get("schema.minLengthGreaterThanMax", id));
                }
                String pattern = trimToNull(c.pattern());
                if (pattern != null) {
                    if (pattern.length() > PATTERN_MAX_LENGTH) {
                        errors.add(messages.get("schema.patternTooLong", id));
                        pattern = null;
                    } else {
                        try {
                            Pattern.compile(pattern);
                        } catch (PatternSyntaxException e) {
                            errors.add(messages.get("schema.patternInvalid", id));
                            pattern = null;
                        }
                    }
                }
                normalizedConstraints = new FieldConstraints(min, max, pattern, null, null, null, null);
            }
            case EMAIL, PHONE -> {
                if (!optionsIn.isEmpty()) {
                    errors.add(messages.get("schema.typeNoOptions", id));
                }
                normalizedConstraints = FieldConstraints.NONE;
            }
            case NUMBER -> {
                if (!optionsIn.isEmpty()) {
                    errors.add(messages.get("schema.numberNoOptions", id));
                }
                String minRaw = trimToNull(c.minValue());
                String maxRaw = trimToNull(c.maxValue());
                BigDecimal min = parseDecimal(minRaw, id, messages.get("schema.what.minValue"), errors);
                BigDecimal max = parseDecimal(maxRaw, id, messages.get("schema.what.maxValue"), errors);
                if (min != null && max != null && min.compareTo(max) > 0) {
                    errors.add(messages.get("schema.minGreaterThanMax", id));
                }
                normalizedConstraints = new FieldConstraints(null, null, null,
                        min == null ? null : canonicalDecimal(min),
                        max == null ? null : canonicalDecimal(max), null, null);
            }
            case DATE -> {
                if (!optionsIn.isEmpty()) {
                    errors.add(messages.get("schema.dateNoOptions", id));
                }
                String minRaw = trimToNull(c.minValue());
                String maxRaw = trimToNull(c.maxValue());
                LocalDate min = parseDate(minRaw, id, messages.get("schema.what.earliestDate"), errors);
                LocalDate max = parseDate(maxRaw, id, messages.get("schema.what.latestDate"), errors);
                if (min != null && max != null && min.isAfter(max)) {
                    errors.add(messages.get("schema.earliestAfterLatest", id));
                }
                normalizedConstraints = new FieldConstraints(null, null, null,
                        min == null ? null : min.toString(), max == null ? null : max.toString(), null, null);
            }
            case SELECT, RADIO, CHECKBOX -> {
                options = normalizeOptions(optionsIn, id, errors);
                if (type == FieldType.CHECKBOX) {
                    int total = options.size();
                    Integer minS = c.minSelected();
                    Integer maxS = c.maxSelected();
                    if (minS != null && (minS < 0 || minS > total)) {
                        errors.add(messages.get("schema.minSelectedRange", id, Integer.toString(total)));
                        minS = null;
                    }
                    if (maxS != null && (maxS < 1 || maxS > total)) {
                        errors.add(messages.get("schema.maxSelectedRange", id, Integer.toString(total)));
                        maxS = null;
                    }
                    int effMin = Math.max(minS == null ? 0 : minS, required ? 1 : 0);
                    int effMax = maxS == null ? total : maxS;
                    if (total > 0 && effMin > effMax) {
                        errors.add(messages.get("schema.minSelectedGreaterThanMax", id));
                    }
                    normalizedConstraints = new FieldConstraints(null, null, null, null, null, effMin, effMax);
                }
            }
            case CONSENT -> {
                if (!optionsIn.isEmpty()) {
                    errors.add(messages.get("schema.consentNoOptions", id));
                }
                required = true;
            }
        }

        if (errors.size() > before) {
            return null;
        }
        return new FieldDef(key, type, label, required, placeholder, helpText, options, normalizedConstraints);
    }

    private List<String> normalizeOptions(List<String> optionsIn, String id, List<String> errors) {
        if (optionsIn.size() < 2) {
            errors.add(messages.get("schema.optionsTooFew", id));
        }
        if (optionsIn.size() > MAX_OPTIONS) {
            errors.add(messages.get("schema.tooManyOptions", id, Integer.toString(MAX_OPTIONS)));
        }
        List<String> options = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (String raw : optionsIn) {
            String option = clean(raw);
            if (option.isEmpty()) {
                errors.add(messages.get("schema.optionEmpty", id));
                continue;
            }
            if (option.length() > OPTION_MAX_LENGTH) {
                errors.add(messages.get("schema.optionTooLong", id));
                continue;
            }
            if (!seen.add(option.toLowerCase(Locale.ROOT))) {
                errors.add(messages.get("schema.optionDuplicate", id, brief(option)));
                continue;
            }
            options.add(option);
        }
        return List.copyOf(options);
    }

    private BigDecimal parseDecimal(String raw, String id, String what, List<String> errors) {
        if (raw == null) {
            return null;
        }
        if (!FormPatterns.NUMBER.matcher(raw).matches()) {
            errors.add(messages.get("schema.numberFormatInvalid", id, what));
            return null;
        }
        return new BigDecimal(raw);
    }

    private LocalDate parseDate(String raw, String id, String what, List<String> errors) {
        if (raw == null) {
            return null;
        }
        if (!FormPatterns.DATE.matcher(raw).matches()) {
            errors.add(messages.get("schema.dateFormatInvalid", id, what));
            return null;
        }
        try {
            return LocalDate.parse(raw);
        } catch (DateTimeParseException e) {
            errors.add(messages.get("schema.dateInvalid", id, what));
            return null;
        }
    }

    private String normalizeTime(String raw, String formatErrorKey, List<String> errors) {
        String value = trimToNull(raw);
        if (value == null) {
            return null;
        }
        if (FormSettings.parseTime(value) == null) {
            errors.add(messages.get(formatErrorKey));
            return null;
        }
        return value;
    }

    static String canonicalDecimal(BigDecimal value) {
        if (value.compareTo(BigDecimal.ZERO) == 0) {
            return "0";
        }
        return value.stripTrailingZeros().toPlainString();
    }

    private static String clean(String s) {
        return s == null ? "" : s.trim();
    }

    private static String trimToNull(String s) {
        String t = clean(s);
        return t.isEmpty() ? null : t;
    }

    private static String brief(String s) {
        return s.length() <= 24 ? s : s.substring(0, 24) + "…";
    }
}
