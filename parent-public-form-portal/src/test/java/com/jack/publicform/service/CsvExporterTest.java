package com.jack.publicform.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import com.jack.publicform.model.FieldConstraints;
import com.jack.publicform.model.FieldDef;
import com.jack.publicform.model.FieldType;
import com.jack.publicform.model.FormDefinition;
import com.jack.publicform.model.FormSchema;
import com.jack.publicform.model.FormSettings;
import com.jack.publicform.model.FormStatus;
import com.jack.publicform.model.FormSubmission;

class CsvExporterTest {

    private static final OffsetDateTime NOW = OffsetDateTime.parse("2026-12-19T00:00:00Z");

    private static FieldDef field(String key, FieldType type, String label) {
        return new FieldDef(key, type, label, false, null, null, List.of(), FieldConstraints.NONE);
    }

    private static FormDefinition form(FieldDef... fields) {
        return new FormDefinition("form-id", "slug", "标题", "", FormStatus.PUBLISHED,
                new FormSchema(List.of(fields)), FormSettings.DEFAULT, 1, "admin", NOW, NOW, NOW, null);
    }

    private static FormSubmission submission(String reference, Map<String, Object> data) {
        return new FormSubmission("id-" + reference, reference, "form-id", 2, data,
                OffsetDateTime.parse("2026-12-19T08:30:00+08:00"), "abc123", "TestAgent/1.0");
    }

    @Test
    void buildsHeaderAndRowsWithEscapingAndNormalization() {
        FormDefinition form = form(
                field("full_name", FieldType.TEXT, "姓名"),
                field("topics", FieldType.CHECKBOX, "话题"),
                field("consent", FieldType.CONSENT, "同意"));
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("full_name", "张三, \"老张\"\n第二行");
        data.put("topics", List.of("安全", "性能"));
        data.put("consent", "1");

        String csv = CsvExporter.build(form, List.of(submission("ABCDEFGHIJ", data)));

        String[] lines = csv.split("\r\n");
        assertThat(csv).endsWith("\r\n");
        assertThat(lines).hasSize(2);
        assertThat(lines[0]).isEqualTo("reference,submitted_at,form_version,ip_hash,user_agent,姓名,话题,同意");
        assertThat(lines[1]).startsWith("ABCDEFGHIJ,2026-12-19T00:30:00Z,2,abc123,TestAgent/1.0,");
        assertThat(lines[1]).contains("\"张三, \"\"老张\"\"\n第二行\"");
        assertThat(lines[1]).contains("安全; 性能");
        assertThat(lines[1]).endsWith(",安全; 性能,已同意");
    }

    @Test
    void neutralizesSpreadsheetFormulas() {
        FormDefinition form = form(
                field("a", FieldType.TEXT, "A"),
                field("b", FieldType.TEXT, "B"),
                field("c", FieldType.TEXT, "C"),
                field("d", FieldType.TEXT, "D"),
                field("e", FieldType.TEXT, "E"));
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("a", "=SUM(A1:A2)");
        data.put("b", "+1+1");
        data.put("c", "-2+3");
        data.put("d", "@SUM(A1)");
        data.put("e", "safe");

        String csv = CsvExporter.build(form, List.of(submission("ABCDEFGHIJ", data)));

        assertThat(csv).contains(",'=SUM(A1:A2),'+1+1,'-2+3,'@SUM(A1),safe");
    }

    @Test
    void escapeCoversFormulaTriggersQuotesAndCommas() {
        assertThat(CsvExporter.escape("=1+1")).isEqualTo("'=1+1");
        assertThat(CsvExporter.escape("+drop")).isEqualTo("'+drop");
        assertThat(CsvExporter.escape("-drop")).isEqualTo("'-drop");
        assertThat(CsvExporter.escape("@cmd")).isEqualTo("'@cmd");
        assertThat(CsvExporter.escape("\tlead")).isEqualTo("'\tlead");
        assertThat(CsvExporter.escape("\rlead")).isEqualTo("\"'\rlead\"");
        assertThat(CsvExporter.escape("a,b")).isEqualTo("\"a,b\"");
        assertThat(CsvExporter.escape("he said \"hi\"")).isEqualTo("\"he said \"\"hi\"\"\"");
        assertThat(CsvExporter.escape("line1\nline2")).isEqualTo("\"line1\nline2\"");
        assertThat(CsvExporter.escape("plain")).isEqualTo("plain");
        assertThat(CsvExporter.escape(null)).isEmpty();
        assertThat(CsvExporter.escape("")).isEmpty();
    }

    @Test
    void duplicateLabelsGetKeySuffixAndExtraKeysGetColumns() {
        FormDefinition form = form(
                field("note1", FieldType.TEXT, "备注"),
                field("note2", FieldType.TEXT, "备注"));
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("note1", "一");
        data.put("note2", "二");
        data.put("legacy_extra", "旧字段");

        String csv = CsvExporter.build(form, List.of(submission("ABCDEFGHIJ", data)));

        String[] lines = csv.split("\r\n");
        assertThat(lines[0]).isEqualTo("reference,submitted_at,form_version,ip_hash,user_agent,备注,备注 (note2),legacy_extra");
        assertThat(lines[1]).endsWith(",一,二,旧字段");
    }

    @Test
    void missingValuesBecomeEmptyCellsAndEmptySubmissionListYieldsHeaderOnly() {
        FormDefinition form = form(field("name", FieldType.TEXT, "姓名"));
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("name", null);

        String csv = CsvExporter.build(form, List.of(submission("ABCDEFGHIJ", data)));
        assertThat(csv.split("\r\n")[1]).endsWith(",TestAgent/1.0,").endsWith(",");

        String empty = CsvExporter.build(form, List.of());
        assertThat(empty).isEqualTo("reference,submitted_at,form_version,ip_hash,user_agent,姓名\r\n");
    }
}
