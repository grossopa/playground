package com.jack.publicform.form;

import static com.jack.publicform.form.SchemaTexts.clean;
import static com.jack.publicform.form.SchemaTexts.trimToNull;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.springframework.stereotype.Component;

import com.jack.publicform.i18n.Messages;
import com.jack.publicform.model.FieldDef;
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
    public static final int STEP_TITLE_MAX_LENGTH = 60;
    public static final int STEP_DESCRIPTION_MAX_LENGTH = 300;
    public static final int MAX_STEPS = 6;

    private final Messages messages;
    private final FieldValidator fieldValidator;

    public FormSchemaValidator(Messages messages) {
        this.messages = messages;
        this.fieldValidator = new FieldValidator(messages);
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
            errors.add(messages.get("schema.successMessageTooLong",
                    Integer.toString(SUCCESS_MESSAGE_MAX_LENGTH)));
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
            FieldDef field = fieldValidator.validate(fieldsIn.get(i), i, keys, errors);
            if (field != null) {
                normalized.add(field);
            }
        }

        List<LayoutBlock> layoutIn = schemaIn == null ? List.of() : schemaIn.layout();
        List<LayoutBlock> layout;
        if (layoutIn.isEmpty()) {
            layout = normalized.stream().map(f -> LayoutBlock.field(f.key(), FieldWidth.FULL)).toList();
        } else {
            LayoutValidator collector = new LayoutValidator(messages, errors, keys);
            layout = collector.normalize(layoutIn, 0, null);
            boolean hasStep = layout.stream().anyMatch(b -> b.kind() == LayoutBlockKind.STEP);
            boolean hasOther = layout.stream().anyMatch(b -> b.kind() != LayoutBlockKind.STEP);
            if (hasStep && hasOther) {
                errors.add(messages.get("schema.stepsMixed"));
            }
            for (FieldDef field : normalized) {
                if (!collector.hasSeen(field.key())) {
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
}
