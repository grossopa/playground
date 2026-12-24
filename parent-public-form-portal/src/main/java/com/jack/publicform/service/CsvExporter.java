package com.jack.publicform.service;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.jack.publicform.model.FieldDef;
import com.jack.publicform.model.FieldType;
import com.jack.publicform.model.FormDefinition;
import com.jack.publicform.model.FormSubmission;

/**
 * Builds RFC 4180 CSV with spreadsheet formula-injection neutralization.
 */
public final class CsvExporter {

    private static final DateTimeFormatter ISO = DateTimeFormatter.ISO_OFFSET_DATE_TIME;

    private CsvExporter() {
    }

    public static String build(FormDefinition form, List<FormSubmission> submissions) {
        return build(form, submissions, "已同意");
    }

    public static String build(FormDefinition form, List<FormSubmission> submissions, String consentedLabel) {
        Map<String, String> headers = new LinkedHashMap<>();
        Map<String, String> usedHeaders = new HashMap<>();
        Map<String, FieldType> types = new HashMap<>();
        for (FieldDef field : form.schema().fields()) {
            String header = field.label();
            if (usedHeaders.containsKey(header)) {
                header = field.label() + " (" + field.key() + ")";
            }
            usedHeaders.put(header, field.key());
            headers.put(field.key(), header);
            types.put(field.key(), field.type());
        }
        for (FormSubmission s : submissions) {
            for (String key : s.data().keySet()) {
                if (!headers.containsKey(key)) {
                    String header = key;
                    if (usedHeaders.containsKey(header)) {
                        header = key + " (extra)";
                    }
                    headers.put(key, header);
                }
            }
        }

        StringBuilder sb = new StringBuilder();
        List<String> headRow = new ArrayList<>(List.of("reference", "submitted_at", "form_version", "ip_hash", "user_agent"));
        headRow.addAll(headers.values());
        appendRow(sb, headRow);

        for (FormSubmission s : submissions) {
            List<String> row = new ArrayList<>();
            row.add(s.reference());
            row.add(formatIso(s.submittedAt()));
            row.add(Integer.toString(s.formVersion()));
            row.add(s.ipHash() == null ? "" : s.ipHash());
            row.add(s.userAgent() == null ? "" : s.userAgent());
            for (String key : headers.keySet()) {
                row.add(formatValue(s.data().get(key), types.get(key), consentedLabel));
            }
            appendRow(sb, row);
        }
        return sb.toString();
    }

    private static String formatIso(OffsetDateTime t) {
        return ISO.format(t.withOffsetSameInstant(ZoneOffset.UTC));
    }

    private static String formatValue(Object value, FieldType type, String consentedLabel) {
        if (value == null) {
            return "";
        }
        if (value instanceof List<?> list) {
            List<String> parts = new ArrayList<>();
            for (Object item : list) {
                parts.add(item == null ? "" : item.toString());
            }
            return String.join("; ", parts);
        }
        String text = value.toString();
        if (type == FieldType.CONSENT && "1".equals(text)) {
            return consentedLabel;
        }
        return text;
    }

    private static void appendRow(StringBuilder sb, List<String> cells) {
        for (int i = 0; i < cells.size(); i++) {
            if (i > 0) {
                sb.append(',');
            }
            sb.append(escape(cells.get(i)));
        }
        sb.append("\r\n");
    }

    static String escape(String value) {
        String s = value == null ? "" : value;
        boolean formulaRisk = !s.isEmpty() && "=+-@\t\r".indexOf(s.charAt(0)) >= 0;
        if (formulaRisk) {
            s = "'" + s;
        }
        boolean needsQuotes = s.contains(",") || s.contains("\"") || s.contains("\n") || s.contains("\r");
        if (needsQuotes) {
            s = "\"" + s.replace("\"", "\"\"") + "\"";
        }
        return s;
    }
}
