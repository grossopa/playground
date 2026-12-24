package com.jack.publicform.form;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.fail;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.i18n.LocaleContextHolder;

import com.jack.publicform.model.FieldConstraints;
import com.jack.publicform.model.FieldDef;
import com.jack.publicform.model.FieldType;
import com.jack.publicform.model.FormSchema;
import com.jack.publicform.model.FormSettings;
import com.jack.publicform.support.TestMessages;

class FormSchemaValidatorTest {

    private static final FieldConstraints NONE = FieldConstraints.NONE;

    private final FormSchemaValidator validator = new FormSchemaValidator(TestMessages.create());

    @BeforeEach
    void pinDefaultLocale() {
        LocaleContextHolder.setLocale(Locale.SIMPLIFIED_CHINESE);
    }

    @AfterEach
    void resetLocale() {
        LocaleContextHolder.resetLocaleContext();
    }

    private static FieldDef field(String key, FieldType type, String label, boolean required,
                                  List<String> options, FieldConstraints constraints) {
        return new FieldDef(key, type, label, required, null, null, options, constraints);
    }

    private static FieldDef text(String key, String label) {
        return field(key, FieldType.TEXT, label, true, List.of(), NONE);
    }

    private static FormRequest request(String title, FieldDef... fields) {
        return new FormRequest(title, "", "", null, new FormSchema(List.of(fields)));
    }

    private List<String> errorsOf(FormRequest request) {
        try {
            validator.validate(request);
        } catch (SchemaValidationException e) {
            return e.errors();
        }
        fail("expected SchemaValidationException");
        return List.of();
    }

    @Test
    void normalizesBasicsAndAppliesDefaults() {
        FormSchemaValidator.ValidatedForm validated = validator.validate(
                new FormRequest("  报名表  ", "  ", "  说明  ", null,
                        new FormSchema(List.of(
                                field("name", FieldType.TEXT, " 姓名 ", true, List.of(),
                                        new FieldConstraints(2, null, "  ", null, null, null, null)),
                                field("bio", FieldType.TEXTAREA, "简介", false, List.of(), NONE),
                                field("topics", FieldType.CHECKBOX, "话题", true, List.of(" A ", "B"), NONE),
                                field("consent", FieldType.CONSENT, "同意", false, List.of(), NONE)))));

        assertThat(validated.title()).isEqualTo("报名表");
        assertThat(validated.description()).isEqualTo("说明");
        assertThat(validated.settings()).isEqualTo(FormSettings.DEFAULT);

        List<FieldDef> fields = validated.schema().fields();
        assertThat(fields).hasSize(4);
        assertThat(fields.get(0).label()).isEqualTo("姓名");
        assertThat(fields.get(0).constraints().minLength()).isEqualTo(2);
        assertThat(fields.get(0).constraints().maxLength()).isEqualTo(FormSchemaValidator.TEXT_MAX_LENGTH);
        assertThat(fields.get(0).constraints().pattern()).isNull();
        assertThat(fields.get(1).constraints().maxLength()).isEqualTo(FormSchemaValidator.TEXTAREA_MAX_LENGTH);
        assertThat(fields.get(2).options()).containsExactly("A", "B");
        assertThat(fields.get(2).constraints().minSelected()).isEqualTo(1);
        assertThat(fields.get(2).constraints().maxSelected()).isEqualTo(2);
        assertThat(fields.get(3).required()).isTrue();
    }

    @Test
    void canonicalizesNumberAndDateBounds() {
        FormSchemaValidator.ValidatedForm validated = validator.validate(request("T",
                field("age", FieldType.NUMBER, "年龄", false, List.of(),
                        new FieldConstraints(null, null, null, " 18.50 ", "120.00", null, null)),
                field("zero", FieldType.NUMBER, "零", false, List.of(),
                        new FieldConstraints(null, null, null, "-0.0", null, null, null)),
                field("day", FieldType.DATE, "日期", false, List.of(),
                        new FieldConstraints(null, null, null, "2026-12-01", "2026-12-31", null, null))));

        List<FieldDef> fields = validated.schema().fields();
        assertThat(fields.get(0).constraints().minValue()).isEqualTo("18.5");
        assertThat(fields.get(0).constraints().maxValue()).isEqualTo("120");
        assertThat(fields.get(1).constraints().minValue()).isEqualTo("0");
        assertThat(fields.get(2).constraints().minValue()).isEqualTo("2026-12-01");
        assertThat(fields.get(2).constraints().maxValue()).isEqualTo("2026-12-31");
    }

    @Test
    void rejectsMissingTitleAndFields() {
        List<String> errors = errorsOf(new FormRequest("   ", "", "", null, new FormSchema(List.of())));

        assertThat(errors).contains("表单标题不能为空", "至少需要配置 1 个字段");
    }

    @Test
    void rejectsInvalidKeysAndDuplicateKeys() {
        List<String> errors = errorsOf(request("T",
                field("Bad-Key", FieldType.TEXT, "姓名", true, List.of(), NONE),
                text("dup", "字段一"),
                text("dup", "字段二"),
                field("", FieldType.TEXT, "空", false, List.of(), NONE)));

        assertThat(errors).anyMatch(e -> e.contains("#1") && e.contains("key 必须以小写字母开头"));
        assertThat(errors).anyMatch(e -> e.contains("#3") && e.contains("重复"));
        assertThat(errors).anyMatch(e -> e.contains("#4") && e.contains("key 不能为空"));
    }

    @Test
    void validatesTextConstraints() {
        List<String> errors = errorsOf(request("T",
                field("a", FieldType.TEXT, "A", false, List.of("x"),
                        new FieldConstraints(5, 2, null, null, null, null, null)),
                field("b", FieldType.TEXT, "B", false, List.of(),
                        new FieldConstraints(null, 500, null, null, null, null, null)),
                field("c", FieldType.TEXT, "C", false, List.of(),
                        new FieldConstraints(null, null, "[", null, null, null, null)),
                field("d", FieldType.TEXTAREA, "D", false, List.of(),
                        new FieldConstraints(-1, 2001, null, null, null, null, null))));

        assertThat(errors).anyMatch(e -> e.contains("文本类型不支持选项"));
        assertThat(errors).anyMatch(e -> e.contains("最大长度必须在 1 到 200 之间"));
        assertThat(errors).anyMatch(e -> e.contains("正则表达式语法无效"));
        assertThat(errors).anyMatch(e -> e.contains("最小长度不能为负数"));
        assertThat(errors).anyMatch(e -> e.contains("最大长度必须在 1 到 2000 之间"));

        // min > max is checked independently
        List<String> minMax = errorsOf(request("T",
                field("a", FieldType.TEXT, "A", false, List.of(),
                        new FieldConstraints(10, 5, null, null, null, null, null))));
        assertThat(minMax).containsExactly("字段 #1（A）：最小长度不能大于最大长度");
    }

    @Test
    void validatesNumberBounds() {
        List<String> errors = errorsOf(request("T",
                field("a", FieldType.NUMBER, "A", false, List.of(),
                        new FieldConstraints(null, null, null, "10", "5", null, null)),
                field("b", FieldType.NUMBER, "B", false, List.of(),
                        new FieldConstraints(null, null, null, "abc", null, null, null)),
                field("c", FieldType.NUMBER, "C", false, List.of("option"),
                        NONE)));

        assertThat(errors).anyMatch(e -> e.contains("最小值不能大于最大值"));
        assertThat(errors).anyMatch(e -> e.contains("最小值格式无效"));
        assertThat(errors).anyMatch(e -> e.contains("数字类型不支持选项"));
    }

    @Test
    void validatesDateBounds() {
        List<String> errors = errorsOf(request("T",
                field("a", FieldType.DATE, "A", false, List.of(),
                        new FieldConstraints(null, null, null, "2026-12-31", "2026-12-01", null, null)),
                field("b", FieldType.DATE, "B", false, List.of(),
                        new FieldConstraints(null, null, null, "2026-02-30", null, null, null)),
                field("c", FieldType.DATE, "C", false, List.of(),
                        new FieldConstraints(null, null, null, "2026/01/01", null, null, null))));

        assertThat(errors).anyMatch(e -> e.contains("最早日期不能晚于最晚日期"));
        assertThat(errors).anyMatch(e -> e.contains("不是有效日期"));
        assertThat(errors).anyMatch(e -> e.contains("格式应为 YYYY-MM-DD"));
    }

    @Test
    void validatesChoiceOptionsAndCheckboxBounds() {
        List<String> fewOptions = errorsOf(request("T",
                field("sel", FieldType.SELECT, "选择", true, List.of("only"), NONE)));
        assertThat(fewOptions).containsExactly("字段 #1（选择）：至少需要 2 个选项");

        List<String> duplicateOptions = errorsOf(request("T",
                field("sel", FieldType.RADIO, "选择", true, List.of("A", "a", "  ", "B"), NONE)));
        assertThat(duplicateOptions).anyMatch(e -> e.contains("重复"));
        assertThat(duplicateOptions).anyMatch(e -> e.contains("选项内容不能为空"));

        List<String> bounds = errorsOf(request("T",
                field("cb", FieldType.CHECKBOX, "多选", false, List.of("A", "B", "C"),
                        new FieldConstraints(null, null, null, null, null, 5, 0)),
                field("cb2", FieldType.CHECKBOX, "多选2", true, List.of("A", "B", "C"),
                        new FieldConstraints(null, null, null, null, null, 3, 2))));
        assertThat(bounds).anyMatch(e -> e.contains("最少选择项数必须在 0 到 3 之间"));
        assertThat(bounds).anyMatch(e -> e.contains("最多选择项数必须在 1 到 3 之间"));
        assertThat(bounds).anyMatch(e -> e.contains("最少选择项数不能大于最多选择项数"));
    }

    @Test
    void consentIgnoresOptionsAndForcesRequired() {
        List<String> errors = errorsOf(request("T",
                field("consent", FieldType.CONSENT, "同意", false, List.of("x"), NONE)));
        assertThat(errors).containsExactly("字段 #1（同意）：同意勾选类型不支持选项");

        FormSchemaValidator.ValidatedForm validated = validator.validate(request("T",
                field("consent", FieldType.CONSENT, "同意", false, List.of(), NONE)));
        assertThat(validated.schema().fields().get(0).required()).isTrue();
    }

    @Test
    void limitsFieldCount() {
        List<FieldDef> fields = new ArrayList<>();
        for (int i = 0; i < FormSchemaValidator.MAX_FIELDS + 1; i++) {
            fields.add(text("f" + i, "字段" + i));
        }
        List<String> errors = errorsOf(new FormRequest("T", "", "", null, new FormSchema(fields)));

        assertThat(errors).contains("字段数量不能超过 40 个");
    }

    @Test
    void rejectsOverlongMetadata() {
        List<FieldDef> fields = List.of(new FieldDef("name", FieldType.TEXT, "名".repeat(121), true,
                "p".repeat(121), "h".repeat(301), List.of(),
                new FieldConstraints(null, null, "a".repeat(201), null, null, null, null)));
        List<String> errors = errorsOf(new FormRequest("t".repeat(151), "", "d".repeat(2001),
                new FormSettings("b".repeat(31), "s".repeat(501)), new FormSchema(fields)));

        assertThat(errors).contains("表单标题不能超过 150 个字符", "表单说明不能超过 2000 个字符",
                "提交按钮文字不能超过 30 个字符", "提交成功提示不能超过 500 个字符");
        assertThat(errors).anyMatch(e -> e.contains("字段名称不能超过 120 个字符"));
        assertThat(errors).anyMatch(e -> e.contains("占位提示不能超过 120 个字符"));
        assertThat(errors).anyMatch(e -> e.contains("帮助文字不能超过 300 个字符"));
        assertThat(errors).anyMatch(e -> e.contains("正则表达式不能超过 200 个字符"));
    }

    @Test
    void schemaErrorsAndDefaultsFollowLocale() {
        try {
            LocaleContextHolder.setLocale(Locale.ENGLISH);
            FormSchemaValidator.ValidatedForm en = validator.validate(request("T",
                    field("name", FieldType.TEXT, "Name", true, List.of(), NONE)));
            assertThat(en.settings()).isEqualTo(new FormSettings("Submit", "Thank you for your submission!"));
            assertThat(errorsOf(new FormRequest("", "", "", null, new FormSchema(List.of()))))
                    .containsExactly("Form title must not be empty", "At least 1 field is required");
            assertThat(errorsOf(request("T", field("Bad", FieldType.TEXT, "A", true, List.of(), NONE))))
                    .anyMatch(e -> e.startsWith("Field #1: Key must start"));

            LocaleContextHolder.setLocale(Locale.JAPANESE);
            FormSchemaValidator.ValidatedForm ja = validator.validate(request("T",
                    field("name", FieldType.TEXT, "名前", true, List.of(), NONE)));
            assertThat(ja.settings()).isEqualTo(new FormSettings("送信", "ご送信ありがとうございます！"));
            assertThat(errorsOf(new FormRequest("", "", "", null, new FormSchema(List.of()))))
                    .containsExactly("フォームタイトルは必須です", "項目を 1 つ以上設定してください");
            assertThat(errorsOf(request("T", field("Bad", FieldType.TEXT, "A", true, List.of(), NONE))))
                    .anyMatch(e -> e.startsWith("項目 #1：キーは小文字で始まり"));
        } finally {
            LocaleContextHolder.setLocale(Locale.SIMPLIFIED_CHINESE);
        }
    }
}
