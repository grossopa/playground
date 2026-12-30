package com.jack.publicform.form;

import static com.jack.publicform.form.SchemaTexts.brief;
import static com.jack.publicform.form.SchemaTexts.clean;
import static com.jack.publicform.form.SchemaTexts.trimToNull;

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

import com.jack.publicform.i18n.Messages;
import com.jack.publicform.model.FieldConstraints;
import com.jack.publicform.model.FieldDef;
import com.jack.publicform.model.FieldType;

final class FieldValidator {

    private static final Pattern KEY_PATTERN = Pattern.compile("^[a-z][a-z0-9_]{0,39}$");

    private final Messages messages;

    FieldValidator(Messages messages) {
        this.messages = messages;
    }

    FieldDef validate(FieldDef in, int index, Set<String> keys, List<String> errors) {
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
        } else if (label.length() > FormSchemaValidator.LABEL_MAX_LENGTH) {
            errors.add(messages.get("schema.labelTooLong", prefix,
                    Integer.toString(FormSchemaValidator.LABEL_MAX_LENGTH)));
        }
        String id = label.isEmpty() ? prefix : messages.get("schema.fieldWithLabel", prefix, brief(label));

        FieldType type = in.type();
        if (type == null) {
            errors.add(messages.get("schema.fieldTypeInvalid", prefix));
            return null;
        }

        String placeholder = trimToNull(in.placeholder());
        if (placeholder != null && placeholder.length() > FormSchemaValidator.PLACEHOLDER_MAX_LENGTH) {
            errors.add(messages.get("schema.placeholderTooLong", id));
        }
        String helpText = trimToNull(in.helpText());
        if (helpText != null && helpText.length() > FormSchemaValidator.HELP_TEXT_MAX_LENGTH) {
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
                int hardMax = type == FieldType.TEXT
                        ? FormSchemaValidator.TEXT_MAX_LENGTH : FormSchemaValidator.TEXTAREA_MAX_LENGTH;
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
                    if (pattern.length() > FormSchemaValidator.PATTERN_MAX_LENGTH) {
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
                        min == null ? null : FormSchemaValidator.canonicalDecimal(min),
                        max == null ? null : FormSchemaValidator.canonicalDecimal(max), null, null);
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
        if (optionsIn.size() > FormSchemaValidator.MAX_OPTIONS) {
            errors.add(messages.get("schema.tooManyOptions", id, Integer.toString(FormSchemaValidator.MAX_OPTIONS)));
        }
        List<String> options = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (String raw : optionsIn) {
            String option = clean(raw);
            if (option.isEmpty()) {
                errors.add(messages.get("schema.optionEmpty", id));
                continue;
            }
            if (option.length() > FormSchemaValidator.OPTION_MAX_LENGTH) {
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
}
