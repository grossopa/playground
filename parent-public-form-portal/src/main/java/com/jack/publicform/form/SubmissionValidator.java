package com.jack.publicform.form;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

import org.springframework.stereotype.Component;

import com.jack.publicform.i18n.Messages;
import com.jack.publicform.model.FieldConstraints;
import com.jack.publicform.model.FieldDef;
import com.jack.publicform.model.FieldType;
import com.jack.publicform.model.FormSchema;

/**
 * Validates and normalizes public submissions against a normalized {@link FormSchema}.
 */
@Component
public class SubmissionValidator {

    public static final String FIELD_PREFIX = "f_";
    public static final String FORM_ERROR_KEY = "_form";

    private static final Pattern EMAIL = Pattern.compile(
            "^[A-Za-z0-9.!#$%&'*+/=?^_`{|}~-]{1,64}@[A-Za-z0-9](?:[A-Za-z0-9-]{0,61}[A-Za-z0-9])?"
                    + "(?:\\.[A-Za-z0-9](?:[A-Za-z0-9-]{0,61}[A-Za-z0-9])?)+$");
    private static final Pattern PHONE = Pattern.compile("^[0-9+()\\- ]{5,20}$");
    private static final Pattern CONTROL_CHARS = Pattern.compile("[\\x00-\\x08\\x0B\\x0C\\x0E-\\x1F\\x7F]");
    private static final int EMAIL_MAX_LENGTH = 254;
    private static final int NUMBER_MAX_INPUT_LENGTH = 30;

    private final Messages messages;

    public SubmissionValidator(Messages messages) {
        this.messages = messages;
    }

    public record Result(Map<String, Object> data, Map<String, Object> rawValues, Map<String, String> errors) {
        public Result {
            data = Collections.unmodifiableMap(new LinkedHashMap<>(data));
            rawValues = Collections.unmodifiableMap(new LinkedHashMap<>(rawValues));
            errors = Collections.unmodifiableMap(new LinkedHashMap<>(errors));
        }

        public boolean valid() {
            return errors.isEmpty();
        }
    }

    public Result validate(FormSchema schema, Map<String, String[]> params) {
        Map<String, Object> data = new LinkedHashMap<>();
        Map<String, Object> rawValues = new LinkedHashMap<>();
        Map<String, String> errors = new LinkedHashMap<>();
        Map<String, Pattern> patterns = new HashMap<>();

        List<FieldDef> fields = schema.fields();
        Set<String> knownParams = new HashSet<>();
        for (FieldDef field : fields) {
            String paramName = paramName(field);
            knownParams.add(paramName);
            String[] values = params.get(paramName);
            if (field.type() == FieldType.CHECKBOX) {
                validateCheckbox(field, values, data, rawValues, errors);
            } else {
                validateScalar(field, values, data, rawValues, errors, patterns);
            }
        }

        for (String name : params.keySet()) {
            if (name.startsWith(FIELD_PREFIX) && !knownParams.contains(name)) {
                errors.putIfAbsent(FORM_ERROR_KEY, messages.get("validation.unknownField"));
                break;
            }
        }
        return new Result(data, rawValues, errors);
    }

    private static String paramName(FieldDef field) {
        return FIELD_PREFIX + field.key();
    }

    private void validateScalar(FieldDef field, String[] values, Map<String, Object> data,
                                Map<String, Object> rawValues, Map<String, String> errors,
                                Map<String, Pattern> patterns) {
        String raw = values == null || values.length == 0 || values[0] == null ? "" : normalizeNewlines(values[0]);
        FieldConstraints c = field.constraints();
        boolean multiline = field.type() == FieldType.TEXTAREA;
        String value = trimSpaces(raw, multiline);

        switch (field.type()) {
            case TEXT, TEXTAREA -> {
                rawValues.put(field.key(), raw);
                if (hasIllegalControl(value, multiline)) {
                    errors.put(field.key(), messages.get("validation.illegalChars"));
                    data.put(field.key(), "");
                    return;
                }
                String error = checkRequiredAndLength(field, value, c);
                if (error == null && c.pattern() != null && !value.isEmpty()) {
                    Pattern pattern = patterns.computeIfAbsent(c.pattern(), Pattern::compile);
                    if (!pattern.matcher(value).matches()) {
                        error = messages.get("validation.invalidFormat");
                    }
                }
                finishScalar(field, value, error, data, errors);
            }
            case EMAIL -> {
                rawValues.put(field.key(), raw);
                String error = checkSingleLine(field, value);
                if (error == null && value.length() > EMAIL_MAX_LENGTH) {
                    error = messages.get("validation.maxLength", Integer.toString(EMAIL_MAX_LENGTH));
                }
                if (error == null && !value.isEmpty() && !EMAIL.matcher(value).matches()) {
                    error = messages.get("validation.invalidEmail");
                }
                finishScalar(field, value, error, data, errors);
            }
            case PHONE -> {
                rawValues.put(field.key(), raw);
                String error = checkSingleLine(field, value);
                if (error == null && !value.isEmpty() && !PHONE.matcher(value).matches()) {
                    error = messages.get("validation.invalidPhone");
                }
                finishScalar(field, value, error, data, errors);
            }
            case NUMBER -> {
                rawValues.put(field.key(), raw);
                String error = checkSingleLine(field, value);
                String normalized = value;
                if (error == null && !value.isEmpty() && value.length() > NUMBER_MAX_INPUT_LENGTH) {
                    error = messages.get("validation.invalidNumber");
                }
                if (error == null && !value.isEmpty() && !FormPatterns.NUMBER.matcher(value).matches()) {
                    error = messages.get("validation.invalidNumber");
                }
                if (error == null && !value.isEmpty()) {
                    BigDecimal number = new BigDecimal(value);
                    if (c.minValue() != null && number.compareTo(new BigDecimal(c.minValue())) < 0) {
                        error = messages.get("validation.minNumber", c.minValue());
                    } else if (c.maxValue() != null && number.compareTo(new BigDecimal(c.maxValue())) > 0) {
                        error = messages.get("validation.maxNumber", c.maxValue());
                    }
                    normalized = FormSchemaValidator.canonicalDecimal(number);
                }
                finishScalar(field, normalized, error, data, errors);
            }
            case DATE -> {
                rawValues.put(field.key(), raw);
                String error = checkSingleLine(field, value);
                LocalDate date = null;
                if (error == null && !value.isEmpty() && !FormPatterns.DATE.matcher(value).matches()) {
                    error = messages.get("validation.dateFormat");
                }
                if (error == null && !value.isEmpty()) {
                    try {
                        date = LocalDate.parse(value);
                    } catch (DateTimeParseException e) {
                        error = messages.get("validation.invalidDate");
                    }
                }
                if (error == null && date != null && c.minValue() != null
                        && date.isBefore(LocalDate.parse(c.minValue()))) {
                    error = messages.get("validation.minDate", c.minValue());
                }
                if (error == null && date != null && c.maxValue() != null
                        && date.isAfter(LocalDate.parse(c.maxValue()))) {
                    error = messages.get("validation.maxDate", c.maxValue());
                }
                finishScalar(field, error == null && date != null ? date.toString() : value, error, data, errors);
            }
            case SELECT, RADIO -> {
                rawValues.put(field.key(), raw);
                String error = checkSingleLine(field, value);
                if (error == null && value.isEmpty() && field.required()) {
                    error = messages.get("validation.required");
                }
                if (error == null && !value.isEmpty() && !field.options().contains(value)) {
                    error = messages.get("validation.invalidOption");
                }
                finishScalar(field, value, error, data, errors);
            }
            case CONSENT -> {
                boolean checked = "1".equals(value) || "on".equals(value) || "true".equals(value);
                rawValues.put(field.key(), checked ? "1" : "");
                if (!checked) {
                    errors.put(field.key(), messages.get("validation.consentRequired"));
                    data.put(field.key(), "");
                } else {
                    data.put(field.key(), "1");
                }
            }
            default -> throw new IllegalStateException("Unsupported field type: " + field.type());
        }
    }

    private void validateCheckbox(FieldDef field, String[] values, Map<String, Object> data,
                                  Map<String, Object> rawValues, Map<String, String> errors) {
        List<String> cleaned = new ArrayList<>();
        if (values != null) {
            for (String v : values) {
                String raw = v == null ? "" : normalizeNewlines(v);
                String t = raw.trim();
                if (!t.isEmpty()) {
                    cleaned.add(t);
                }
            }
        }
        LinkedHashSet<String> unique = new LinkedHashSet<>(cleaned);
        List<String> normalized = new ArrayList<>(unique);
        rawValues.put(field.key(), List.copyOf(unique));

        String error = null;
        for (String v : normalized) {
            if (v.length() > FormSchemaValidator.OPTION_MAX_LENGTH || hasIllegalControl(v, false)) {
                error = messages.get("validation.invalidOption");
                break;
            }
            if (!field.options().contains(v)) {
                error = messages.get("validation.invalidOption");
                break;
            }
        }
        if (error == null) {
            FieldConstraints c = field.constraints();
            int min = c.minSelected() == null ? 0 : c.minSelected();
            int max = c.maxSelected() == null ? field.options().size() : c.maxSelected();
            if (normalized.size() < min) {
                error = messages.get("validation.minSelected", Integer.toString(min));
            } else if (normalized.size() > max) {
                error = messages.get("validation.maxSelected", Integer.toString(max));
            }
        }
        if (error != null) {
            errors.put(field.key(), error);
            data.put(field.key(), List.of());
        } else {
            data.put(field.key(), List.copyOf(normalized));
        }
    }

    private String checkRequiredAndLength(FieldDef field, String value, FieldConstraints c) {
        if (field.required() && value.isEmpty()) {
            return messages.get("validation.required");
        }
        if (!field.required() && value.isEmpty()) {
            return null;
        }
        int min = c.minLength() == null ? 0 : c.minLength();
        int max = c.maxLength() == null ? Integer.MAX_VALUE : c.maxLength();
        if (value.length() < min) {
            return messages.get("validation.minLength", Integer.toString(min));
        }
        if (value.length() > max) {
            return messages.get("validation.maxLength", Integer.toString(max));
        }
        return null;
    }

    private String checkSingleLine(FieldDef field, String value) {
        if (hasIllegalControl(value, false)) {
            return messages.get("validation.illegalChars");
        }
        if (field.required() && value.isEmpty()) {
            return messages.get("validation.required");
        }
        return null;
    }

    private static void finishScalar(FieldDef field, String normalizedValue, String error,
                                     Map<String, Object> data, Map<String, String> errors) {
        if (error != null) {
            errors.put(field.key(), error);
            data.put(field.key(), "");
        } else {
            data.put(field.key(), normalizedValue);
        }
    }

    private static String normalizeNewlines(String s) {
        return s.replace("\r\n", "\n").replace('\r', '\n');
    }

    private static String trimSpaces(String s, boolean multiline) {
        if (multiline) {
            String[] lines = s.split("\n", -1);
            StringBuilder sb = new StringBuilder(s.length());
            for (int i = 0; i < lines.length; i++) {
                if (i > 0) {
                    sb.append('\n');
                }
                sb.append(lines[i].strip());
            }
            return sb.toString().strip();
        }
        return s.strip();
    }

    private static boolean hasIllegalControl(String value, boolean multiline) {
        if (CONTROL_CHARS.matcher(value).find()) {
            return true;
        }
        return !multiline && value.indexOf('\n') >= 0;
    }
}
