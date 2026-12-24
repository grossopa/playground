package com.jack.publicform.form;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.i18n.LocaleContextHolder;

import com.jack.publicform.model.FieldConstraints;
import com.jack.publicform.model.FieldDef;
import com.jack.publicform.model.FieldType;
import com.jack.publicform.model.FormSchema;
import com.jack.publicform.support.TestMessages;

class SubmissionValidatorTest {

    private final SubmissionValidator validator = new SubmissionValidator(TestMessages.create());

    @BeforeEach
    void pinDefaultLocale() {
        LocaleContextHolder.setLocale(Locale.SIMPLIFIED_CHINESE);
    }

    @AfterEach
    void resetLocale() {
        LocaleContextHolder.resetLocaleContext();
    }

    private static FieldDef field(String key, FieldType type, boolean required, String... options) {
        return new FieldDef(key, type, key, required, null, null, List.of(options), FieldConstraints.NONE);
    }

    private static FieldDef constrained(String key, FieldType type, boolean required, FieldConstraints c) {
        return new FieldDef(key, type, key, required, null, null, List.of(), c);
    }

    private static Map<String, String[]> params(String... kv) {
        Map<String, List<String>> tmp = new LinkedHashMap<>();
        for (int i = 0; i < kv.length; i += 2) {
            tmp.computeIfAbsent(kv[i], k -> new ArrayList<>()).add(kv[i + 1]);
        }
        Map<String, String[]> out = new LinkedHashMap<>();
        tmp.forEach((k, v) -> out.put(k, v.toArray(String[]::new)));
        return out;
    }

    private SubmissionValidator.Result validate(FormSchema schema, String... kv) {
        return validator.validate(schema, params(kv));
    }

    @Test
    void textIsTrimmedAndRequiredAndLengthConstraintsAreEnforced() {
        FormSchema schema = new FormSchema(List.of(
                constrained("name", FieldType.TEXT, true, new FieldConstraints(2, 5, null, null, null, null, null))));

        SubmissionValidator.Result ok = validate(schema, "f_name", "  张三  ");
        assertThat(ok.valid()).isTrue();
        assertThat(ok.data()).containsEntry("name", "张三");

        SubmissionValidator.Result missing = validate(schema);
        assertThat(missing.errors()).containsEntry("name", "此项为必填项");
        assertThat(missing.data()).containsEntry("name", "");

        assertThat(validate(schema, "f_name", " a ").errors()).containsEntry("name", "至少需要 2 个字符");
        assertThat(validate(schema, "f_name", "123456").errors()).containsEntry("name", "不能超过 5 个字符");
    }

    @Test
    void optionalEmptyTextIsAccepted() {
        FormSchema schema = new FormSchema(List.of(
                constrained("note", FieldType.TEXT, false, new FieldConstraints(3, 10, null, null, null, null, null))));

        SubmissionValidator.Result result = validate(schema, "f_note", "   ");

        assertThat(result.valid()).isTrue();
        assertThat(result.data()).containsEntry("note", "");
    }

    @Test
    void textRejectsNewlinesAndControlCharactersButAllowsTabs() {
        FormSchema schema = new FormSchema(List.of(field("name", FieldType.TEXT, false)));

        assertThat(validate(schema, "f_name", "a\nb").errors()).containsEntry("name", "包含非法字符");
        assertThat(validate(schema, "f_name", "a\u0007b").errors()).containsEntry("name", "包含非法字符");
        assertThat(validate(schema, "f_name", "a\tb").valid()).isTrue();
    }

    @Test
    void textPatternMustMatchEntireValue() {
        FormSchema schema = new FormSchema(List.of(
                constrained("code", FieldType.TEXT, false, new FieldConstraints(null, null, "[A-Z]{3}", null, null, null, null))));

        assertThat(validate(schema, "f_code", "ABC").valid()).isTrue();
        assertThat(validate(schema, "f_code", "ABCD").errors()).containsEntry("code", "格式不正确");
        assertThat(validate(schema, "f_code", "").valid()).isTrue();
    }

    @Test
    void textareaTrimsEachLineAndKeepsNewlines() {
        FormSchema schema = new FormSchema(List.of(
                constrained("notes", FieldType.TEXTAREA, true, new FieldConstraints(2, 100, null, null, null, null, null))));

        SubmissionValidator.Result result = validate(schema, "f_notes", "  第一行  \r\n  第二行  ");

        assertThat(result.valid()).isTrue();
        assertThat(result.data()).containsEntry("notes", "第一行\n第二行");
    }

    @Test
    void emailValidation() {
        FormSchema schema = new FormSchema(List.of(field("email", FieldType.EMAIL, true)));

        assertThat(validate(schema, "f_email", "  user@example.com ").data()).containsEntry("email", "user@example.com");
        assertThat(validate(schema, "f_email", "not-an-email").errors()).containsEntry("email", "请输入有效的邮箱地址");
        assertThat(validate(schema, "f_email", "a@b").errors()).containsEntry("email", "请输入有效的邮箱地址");
        assertThat(validate(schema, "f_email", "a b@example.com").errors()).containsEntry("email", "请输入有效的邮箱地址");
        assertThat(validate(schema).errors()).containsEntry("email", "此项为必填项");
        assertThat(validate(schema, "f_email", "x".repeat(250) + "@example.com").errors())
                .containsEntry("email", "不能超过 254 个字符");
    }

    @Test
    void phoneValidation() {
        FormSchema schema = new FormSchema(List.of(field("phone", FieldType.PHONE, false)));

        assertThat(validate(schema, "f_phone", "+86 (10) 1234-5678").valid()).isTrue();
        assertThat(validate(schema, "f_phone", "123").errors()).containsEntry("phone",
                "请输入有效的电话号码（5-20 位数字、空格、+、- 或括号）");
        assertThat(validate(schema, "f_phone", "123456789012345678901").errors()).containsEntry("phone",
                "请输入有效的电话号码（5-20 位数字、空格、+、- 或括号）");
        assertThat(validate(schema, "f_phone", "abc12345").errors()).containsEntry("phone",
                "请输入有效的电话号码（5-20 位数字、空格、+、- 或括号）");
        assertThat(validate(schema).valid()).isTrue();
    }

    @Test
    void numberIsValidatedAndCanonicalized() {
        FormSchema schema = new FormSchema(List.of(
                constrained("age", FieldType.NUMBER, true, new FieldConstraints(null, null, null, "18", "120", null, null))));

        assertThat(validate(schema, "f_age", " 28.50 ").data()).containsEntry("age", "28.5");
        assertThat(validate(schema, "f_age", "120.00").data()).containsEntry("age", "120");
        assertThat(validate(schema, "f_age", "17.99").errors()).containsEntry("age", "不能小于 18");
        assertThat(validate(schema, "f_age", "120.01").errors()).containsEntry("age", "不能大于 120");
        assertThat(validate(schema, "f_age", "12,5").errors()).containsEntry("age", "请输入有效的数字");
        assertThat(validate(schema, "f_age", "1e3").errors()).containsEntry("age", "请输入有效的数字");
        assertThat(validate(schema, "f_age", "007").errors()).containsEntry("age", "请输入有效的数字");
        assertThat(validate(schema, "f_age", "1.1234567").errors()).containsEntry("age", "请输入有效的数字");
        assertThat(validate(schema, "f_age", "1".repeat(31)).errors()).containsEntry("age", "请输入有效的数字");
        assertThat(validate(schema).errors()).containsEntry("age", "此项为必填项");

        FormSchema unbounded = new FormSchema(List.of(field("n", FieldType.NUMBER, false)));
        assertThat(validate(unbounded, "f_n", "-0.0").data()).containsEntry("n", "0");
        assertThat(validate(unbounded, "f_n", "-0").data()).containsEntry("n", "0");
        assertThat(validate(unbounded, "f_n", "999999999999999999.000001").valid()).isTrue();
    }

    @Test
    void dateValidation() {
        FormSchema schema = new FormSchema(List.of(
                constrained("day", FieldType.DATE, true, new FieldConstraints(null, null, null, "2026-12-01", "2026-12-31", null, null))));

        assertThat(validate(schema, "f_day", "2026-12-01").data()).containsEntry("day", "2026-12-01");
        assertThat(validate(schema, "f_day", "2026-12-31").valid()).isTrue();
        assertThat(validate(schema, "f_day", "2026-11-30").errors()).containsEntry("day", "日期不能早于 2026-12-01");
        assertThat(validate(schema, "f_day", "2027-01-01").errors()).containsEntry("day", "日期不能晚于 2026-12-31");
        assertThat(validate(schema, "f_day", "2026/12/10").errors()).containsEntry("day", "日期格式应为 YYYY-MM-DD");
        assertThat(validate(schema, "f_day", "2026-02-30").errors()).containsEntry("day", "请输入有效的日期");
        assertThat(validate(schema).errors()).containsEntry("day", "此项为必填项");
    }

    @Test
    void optionalEmptyTypedFieldsAreAccepted() {
        FormSchema schema = new FormSchema(List.of(
                field("email", FieldType.EMAIL, false),
                field("phone", FieldType.PHONE, false),
                constrained("age", FieldType.NUMBER, false, new FieldConstraints(null, null, null, "18", "120", null, null)),
                constrained("day", FieldType.DATE, false, new FieldConstraints(null, null, null, "2026-12-01", "2026-12-31", null, null)),
                constrained("code", FieldType.TEXT, false, new FieldConstraints(2, 5, "[A-Z]{3}", null, null, null, null)),
                constrained("notes", FieldType.TEXTAREA, false, new FieldConstraints(2, 50, "[A-Z]{3}", null, null, null, null)),
                field("session", FieldType.SELECT, false, "上午场", "下午场"),
                field("workshop", FieldType.RADIO, false, "前端", "后端")));

        SubmissionValidator.Result omitted = validate(schema);
        assertThat(omitted.valid()).isTrue();
        assertThat(omitted.data()).containsEntry("email", "").containsEntry("phone", "")
                .containsEntry("age", "").containsEntry("day", "").containsEntry("code", "")
                .containsEntry("notes", "").containsEntry("session", "").containsEntry("workshop", "");

        SubmissionValidator.Result blank = validate(schema, "f_email", "  ", "f_phone", "",
                "f_age", " ", "f_day", "", "f_code", "   ", "f_notes", " \r\n ", "f_session", "", "f_workshop", "");
        assertThat(blank.valid()).isTrue();
    }

    @Test
    void optionalEmptyCheckboxIsAcceptedWhenNoMinimum() {
        FormSchema schema = new FormSchema(List.of(
                new FieldDef("topics", FieldType.CHECKBOX, "topics", false, null, null, List.of("A", "B"),
                        new FieldConstraints(null, null, null, null, null, 0, 2))));

        SubmissionValidator.Result result = validate(schema);

        assertThat(result.valid()).isTrue();
        assertThat(result.data()).containsEntry("topics", List.of());
    }

    @Test
    void selectAndRadioRequireConfiguredOptions() {
        FormSchema schema = new FormSchema(List.of(
                field("session", FieldType.SELECT, true, "上午场", "下午场"),
                field("workshop", FieldType.RADIO, false, "前端", "后端")));

        SubmissionValidator.Result ok = validate(schema, "f_session", "上午场", "f_workshop", "后端");
        assertThat(ok.valid()).isTrue();
        assertThat(ok.data()).containsEntry("session", "上午场").containsEntry("workshop", "后端");

        assertThat(validate(schema, "f_workshop", "前端").errors()).containsEntry("session", "此项为必填项");
        assertThat(validate(schema, "f_session", "夜场", "f_workshop", "前端").errors())
                .containsEntry("session", "请选择有效的选项");
        assertThat(validate(schema, "f_session", "上午场", "f_workshop", "运维").errors())
                .containsEntry("workshop", "请选择有效的选项");
        assertThat(validate(schema, "f_session", "上午场").valid()).isTrue();
    }

    @Test
    void checkboxDeduplicatesAndEnforcesSelectionBounds() {
        FormSchema schema = new FormSchema(List.of(
                new FieldDef("topics", FieldType.CHECKBOX, "topics", false, null, null,
                        List.of("安全", "性能", "架构"),
                        new FieldConstraints(null, null, null, null, null, 1, 2))));

        Map<String, String[]> params = new LinkedHashMap<>();
        params.put("f_topics", new String[] {"安全", " 架构 ", "安全", ""});
        SubmissionValidator.Result ok = validator.validate(schema, params);
        assertThat(ok.valid()).isTrue();
        assertThat(ok.data()).containsEntry("topics", List.of("安全", "架构"));
        assertThat(ok.rawValues()).containsEntry("topics", List.of("安全", "架构"));

        assertThat(validate(schema).errors()).containsEntry("topics", "请至少选择 1 项");
        assertThat(validator.validate(schema, params("f_topics", "安全", "f_topics", "性能", "f_topics", "架构")).errors())
                .containsEntry("topics", "最多选择 2 项");
        assertThat(validator.validate(schema, params("f_topics", "安全", "f_topics", "运维")).errors())
                .containsEntry("topics", "请选择有效的选项");
    }

    @Test
    void consentAcceptsCheckedValuesOnly() {
        FormSchema schema = new FormSchema(List.of(field("consent", FieldType.CONSENT, true)));

        assertThat(validate(schema, "f_consent", "1").data()).containsEntry("consent", "1");
        assertThat(validate(schema, "f_consent", "on").data()).containsEntry("consent", "1");
        assertThat(validate(schema, "f_consent", "true").data()).containsEntry("consent", "1");
        assertThat(validate(schema).errors()).containsEntry("consent", "请勾选同意");
        assertThat(validate(schema, "f_consent", "yes").errors()).containsEntry("consent", "请勾选同意");
        assertThat(validate(schema, "f_consent", "0").errors()).containsEntry("consent", "请勾选同意");
    }

    @Test
    void unknownFormFieldIsReportedAsFormLevelError() {
        FormSchema schema = new FormSchema(List.of(field("name", FieldType.TEXT, true)));

        SubmissionValidator.Result result = validate(schema,
                "f_name", "张三", "f_hack", "x", "_ft", "token", "_hp", "", "_csrf", "y", "other", "z");

        assertThat(result.valid()).isFalse();
        assertThat(result.errors()).containsOnlyKeys(SubmissionValidator.FORM_ERROR_KEY);
        assertThat(result.errors()).containsEntry(SubmissionValidator.FORM_ERROR_KEY, "提交包含未知字段，请刷新页面后重试");
    }

    @Test
    void nonFormParametersAreIgnored() {
        FormSchema schema = new FormSchema(List.of(field("name", FieldType.TEXT, true)));

        SubmissionValidator.Result result = validate(schema, "f_name", "张三", "_ft", "token", "_hp", "bot");

        assertThat(result.valid()).isTrue();
        assertThat(result.data()).containsOnlyKeys("name");
    }

    @Test
    void rawValuesPreserveUserInputForReRendering() {
        FormSchema schema = new FormSchema(List.of(field("age", FieldType.NUMBER, false)));
        Map<String, String[]> params = new LinkedHashMap<>();
        params.put("f_age", new String[] {" 017 "});

        SubmissionValidator.Result result = validator.validate(schema, params);

        assertThat(result.valid()).isFalse();
        assertThat(result.rawValues()).containsEntry("age", " 017 ");
        assertThat(result.data()).containsEntry("age", "");
    }

    @Test
    void validationMessagesFollowRequestLocale() {
        FormSchema schema = new FormSchema(List.of(
                constrained("name", FieldType.TEXT, true, new FieldConstraints(2, 5, null, null, null, null, null)),
                constrained("age", FieldType.NUMBER, false, new FieldConstraints(null, null, null, "18", "120", null, null)),
                constrained("topics", FieldType.CHECKBOX, false, new FieldConstraints(null, null, null, null, null, 2, 3)),
                field("consent", FieldType.CONSENT, true)));
        try {
            LocaleContextHolder.setLocale(Locale.ENGLISH);
            SubmissionValidator.Result en = validate(schema, "f_name", "a", "f_age", "5");
            assertThat(en.errors()).containsEntry("name", "Must be at least 2 characters")
                    .containsEntry("age", "Must not be less than 18")
                    .containsEntry("topics", "Please select at least 2")
                    .containsEntry("consent", "Please tick the consent checkbox");

            LocaleContextHolder.setLocale(Locale.JAPANESE);
            SubmissionValidator.Result ja = validate(schema, "f_name", "123456", "f_age", "200");
            assertThat(ja.errors()).containsEntry("name", "5 文字以内で入力してください")
                    .containsEntry("age", "120 以下で入力してください")
                    .containsEntry("topics", "2 個以上選択してください")
                    .containsEntry("consent", "同意にチェックを入れてください");

            SubmissionValidator.Result jaRequired = validate(schema);
            assertThat(jaRequired.errors()).containsEntry("name", "この項目は必須です");
        } finally {
            LocaleContextHolder.setLocale(Locale.SIMPLIFIED_CHINESE);
        }
    }
}
