package com.jack.publicform.form;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.fail;
import static org.assertj.core.groups.Tuple.tuple;

import java.time.LocalDateTime;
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
import com.jack.publicform.model.FieldWidth;
import com.jack.publicform.model.FormSchema;
import com.jack.publicform.model.FormSettings;
import com.jack.publicform.model.FormTheme;
import com.jack.publicform.model.LayoutBlock;
import com.jack.publicform.model.LayoutBlockKind;
import com.jack.publicform.support.TestMessages;

class FormSchemaValidatorTest {

    private static final FieldConstraints NONE = FieldConstraints.NONE;
    private static final String PNG_URL = "/uploads/123e4567-e89b-42d3-a456-426614174000.png";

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

    @Test
    void derivesFlatLayoutWhenNoneGivenAndDefaultsTheme() {
        FormSchemaValidator.ValidatedForm validated = validator.validate(new FormRequest("T", "", "",
                new FormSettings("提交", "感谢", null),
                new FormSchema(List.of(text("a", "A"), text("b", "B")))));

        assertThat(validated.settings().theme()).isEqualTo(FormTheme.DEFAULT);
        assertThat(validated.schema().layout())
                .extracting(LayoutBlock::kind, LayoutBlock::key, LayoutBlock::width)
                .containsExactly(tuple(LayoutBlockKind.FIELD, "a", FieldWidth.FULL),
                        tuple(LayoutBlockKind.FIELD, "b", FieldWidth.FULL));
        assertThat(validated.schema().effectiveLayout()).isEqualTo(validated.schema().layout());
        assertThat(validated.schema().fieldMap()).containsOnlyKeys("a", "b");
    }

    @Test
    void normalizesLayoutBlocksAndTheme() {
        FormSchema schema = new FormSchema(List.of(text("a", "A"), text("b", "B"), text("c", "C")), List.of(
                LayoutBlock.subheading("  标题  "),
                LayoutBlock.section(" 分组 ", " 说明 ", List.of(
                        LayoutBlock.field("a", FieldWidth.HALF),
                        LayoutBlock.field("b", null))),
                LayoutBlock.divider(),
                new LayoutBlock(LayoutBlockKind.FIELD, "c", FieldWidth.THIRD, null, null, null)));
        FormSchemaValidator.ValidatedForm validated = validator.validate(new FormRequest("T", "", "",
                new FormSettings("提交", "感谢", FormTheme.VIOLET), schema));

        assertThat(validated.settings().theme()).isEqualTo(FormTheme.VIOLET);
        List<LayoutBlock> layout = validated.schema().layout();
        assertThat(layout).hasSize(4);
        assertThat(layout.get(0)).isEqualTo(LayoutBlock.subheading("标题"));
        assertThat(layout.get(1).kind()).isEqualTo(LayoutBlockKind.SECTION);
        assertThat(layout.get(1).title()).isEqualTo("分组");
        assertThat(layout.get(1).description()).isEqualTo("说明");
        assertThat(layout.get(1).blocks()).extracting(LayoutBlock::key, LayoutBlock::width)
                .containsExactly(tuple("a", FieldWidth.HALF), tuple("b", FieldWidth.FULL));
        assertThat(layout.get(2)).isEqualTo(LayoutBlock.divider());
        assertThat(layout.get(3).key()).isEqualTo("c");
        assertThat(layout.get(3).width()).isEqualTo(FieldWidth.THIRD);
        assertThat(validated.schema().effectiveLayout()).isEqualTo(layout);
    }

    @Test
    void rejectsLayoutFieldReferenceErrors() {
        List<String> errors = errorsOf(new FormRequest("T", "", "", null, new FormSchema(
                List.of(text("a", "A"), text("b", "B")),
                List.of(LayoutBlock.field("a", FieldWidth.FULL),
                        LayoutBlock.field("a", FieldWidth.FULL),
                        LayoutBlock.field("ghost", FieldWidth.FULL)))));

        assertThat(errors)
                .contains("布局元素 #2：字段 a 在布局中被重复引用",
                        "布局元素 #3：引用了不存在的字段 ghost",
                        "字段 b 未出现在布局中（每个字段必须且只能出现一次）");
    }

    @Test
    void rejectsInvalidLayoutBlocks() {
        List<LayoutBlock> blocks = new ArrayList<>();
        blocks.add(LayoutBlock.subheading("   "));
        blocks.add(LayoutBlock.subheading("标".repeat(121)));
        blocks.add(LayoutBlock.section(" ", "", List.of(LayoutBlock.divider())));
        blocks.add(LayoutBlock.section("分".repeat(121), "说".repeat(301), List.of(LayoutBlock.divider())));
        blocks.add(LayoutBlock.section("空分组", null, List.of()));
        blocks.add(LayoutBlock.section("外层", null,
                List.of(LayoutBlock.section("内层", null, List.of(LayoutBlock.divider())))));
        blocks.add(new LayoutBlock(null, null, null, null, null, List.of()));
        List<String> errors = errorsOf(new FormRequest("T", "", "", null,
                new FormSchema(List.of(text("a", "A")), blocks)));

        assertThat(errors).contains(
                "布局元素 #1：子标题内容不能为空",
                "布局元素 #2：子标题不能超过 120 个字符",
                "布局元素 #3：分组标题不能为空",
                "布局元素 #5：分组标题不能超过 120 个字符",
                "布局元素 #5：分组说明不能超过 300 个字符",
                "布局元素 #7：分组至少需要包含 1 个字段或元素",
                "布局元素 #10：类型无效");
        assertThat(errors).anyMatch(e -> e.endsWith("分组不能嵌套分组"));
    }

    @Test
    void rejectsLayoutLimits() {
        List<LayoutBlock> manyBlocks = new ArrayList<>();
        manyBlocks.add(LayoutBlock.field("a", FieldWidth.FULL));
        for (int i = 0; i < FormSchemaValidator.MAX_LAYOUT_BLOCKS; i++) {
            manyBlocks.add(LayoutBlock.divider());
        }
        List<String> blockErrors = errorsOf(new FormRequest("T", "", "", null,
                new FormSchema(List.of(text("a", "A")), manyBlocks)));
        assertThat(blockErrors).contains("布局元素数量不能超过 80 个", "分割线数量不能超过 20 个");

        List<LayoutBlock> manySubheadings = new ArrayList<>();
        manySubheadings.add(LayoutBlock.field("a", FieldWidth.FULL));
        for (int i = 0; i < FormSchemaValidator.MAX_SUBHEADINGS + 1; i++) {
            manySubheadings.add(LayoutBlock.subheading("副标题" + i));
        }
        List<String> subheadingErrors = errorsOf(new FormRequest("T", "", "", null,
                new FormSchema(List.of(text("a", "A")), manySubheadings)));
        assertThat(subheadingErrors).contains("子标题数量不能超过 20 个");

        List<LayoutBlock> manySections = new ArrayList<>();
        manySections.add(LayoutBlock.field("a", FieldWidth.FULL));
        for (int i = 0; i < FormSchemaValidator.MAX_SECTIONS + 1; i++) {
            manySections.add(LayoutBlock.section("分组" + i, null, List.of(LayoutBlock.divider())));
        }
        List<String> sectionErrors = errorsOf(new FormRequest("T", "", "", null,
                new FormSchema(List.of(text("a", "A")), manySections)));
        assertThat(sectionErrors).contains("分组数量不能超过 10 个");
    }

    @Test
    void normalizesImageBlocks() {
        FormSchema schema = new FormSchema(List.of(text("a", "A")), List.of(
                LayoutBlock.field("a", FieldWidth.FULL),
                new LayoutBlock(LayoutBlockKind.IMAGE, null, FieldWidth.HALF, "  活动海报 ", "ignored",
                        List.of(), " " + PNG_URL + " ", " 海报替代文字 "),
                LayoutBlock.section("图片分组", null, List.of(
                        LayoutBlock.image(null, PNG_URL, "  ", " ")))));
        FormSchemaValidator.ValidatedForm validated = validator.validate(
                new FormRequest("T", "", "", null, schema));

        List<LayoutBlock> layout = validated.schema().layout();
        assertThat(layout).hasSize(3);
        LayoutBlock image = layout.get(1);
        assertThat(image.kind()).isEqualTo(LayoutBlockKind.IMAGE);
        assertThat(image.width()).isEqualTo(FieldWidth.HALF);
        assertThat(image.image()).isEqualTo(PNG_URL);
        assertThat(image.title()).isEqualTo("活动海报");
        assertThat(image.alt()).isEqualTo("海报替代文字");
        assertThat(image.description()).isNull();
        assertThat(image.blocks()).isEmpty();
        LayoutBlock nested = layout.get(2).blocks().get(0);
        assertThat(nested).isEqualTo(LayoutBlock.image(FieldWidth.FULL, PNG_URL, null, null));
    }

    @Test
    void rejectsInvalidImageBlocks() {
        List<LayoutBlock> blocks = new ArrayList<>();
        blocks.add(LayoutBlock.field("a", FieldWidth.FULL));
        blocks.add(LayoutBlock.image(FieldWidth.FULL, null, null, null));
        blocks.add(LayoutBlock.image(FieldWidth.FULL, "https://evil.example/x.png", null, null));
        blocks.add(LayoutBlock.image(FieldWidth.FULL, "data:image/png;base64,AAAA", null, null));
        blocks.add(LayoutBlock.image(FieldWidth.FULL, "/uploads/123e4567-e89b-42d3-a456-426614174000.svg", null, null));
        blocks.add(LayoutBlock.image(FieldWidth.FULL, "/uploads/../123e4567-e89b-42d3-a456-426614174000.png", null, null));
        blocks.add(LayoutBlock.image(FieldWidth.FULL, "/uploads/not-a-uuid.png", null, null));
        blocks.add(LayoutBlock.image(FieldWidth.FULL, "/uploads/123E4567-E89B-42D3-A456-426614174000.png", null, null));
        blocks.add(LayoutBlock.image(FieldWidth.FULL, PNG_URL, "标".repeat(121), "替".repeat(121)));
        List<String> errors = errorsOf(new FormRequest("T", "", "", null,
                new FormSchema(List.of(text("a", "A")), blocks)));

        String invalid = "布局元素 #%d：图片无效，请重新上传 PNG、JPEG、WebP 图片";
        assertThat(errors).containsExactly(
                "布局元素 #2：请选择图片",
                invalid.formatted(3),
                invalid.formatted(4),
                invalid.formatted(5),
                invalid.formatted(6),
                invalid.formatted(7),
                invalid.formatted(8),
                "布局元素 #9：图片标题不能超过 120 个字符",
                "布局元素 #9：替代文字不能超过 120 个字符");
    }

    @Test
    void acceptsManyUploadedImagesOfEachAllowedExtension() {
        List<LayoutBlock> blocks = new ArrayList<>();
        blocks.add(LayoutBlock.field("a", FieldWidth.FULL));
        String[] extensions = {"png", "jpg", "webp", "png", "webp"};
        for (int i = 0; i < extensions.length; i++) {
            blocks.add(LayoutBlock.image(FieldWidth.FULL,
                    "/uploads/00000000-0000-4000-8000-00000000000" + i + "." + extensions[i], null, null));
        }
        FormSchemaValidator.ValidatedForm validated = validator.validate(
                new FormRequest("T", "", "", null, new FormSchema(List.of(text("a", "A")), blocks)));

        assertThat(validated.schema().layout()).hasSize(6);
        assertThat(validated.schema().layout().get(2).image())
                .isEqualTo("/uploads/00000000-0000-4000-8000-000000000001.jpg");
    }

    @Test
    void normalizesStepBlocks() {
        FormSchema schema = new FormSchema(List.of(text("a", "A"), text("b", "B"), text("c", "C")), List.of(
                LayoutBlock.step(" 基本信息 ", " 请填写基本信息 ", List.of(
                        LayoutBlock.field("a", FieldWidth.HALF),
                        LayoutBlock.section(" 孩子信息 ", " 说明 ", List.of(LayoutBlock.field("b", FieldWidth.HALF))),
                        LayoutBlock.divider())),
                LayoutBlock.step("补充信息", null, List.of(LayoutBlock.field("c", null)))));
        FormSchemaValidator.ValidatedForm validated = validator.validate(
                new FormRequest("T", "", "", null, schema));

        List<LayoutBlock> layout = validated.schema().layout();
        assertThat(layout).extracting(LayoutBlock::kind).containsExactly(LayoutBlockKind.STEP, LayoutBlockKind.STEP);
        assertThat(validated.schema().stepped()).isTrue();
        LayoutBlock first = layout.get(0);
        assertThat(first.title()).isEqualTo("基本信息");
        assertThat(first.description()).isEqualTo("请填写基本信息");
        assertThat(first.blocks()).extracting(LayoutBlock::kind)
                .containsExactly(LayoutBlockKind.FIELD, LayoutBlockKind.SECTION, LayoutBlockKind.DIVIDER);
        assertThat(first.blocks().get(1).title()).isEqualTo("孩子信息");
        assertThat(first.blocks().get(1).description()).isEqualTo("说明");
        assertThat(first.blocks().get(1).blocks()).extracting(LayoutBlock::key).containsExactly("b");
        LayoutBlock second = layout.get(1);
        assertThat(second.description()).isNull();
        assertThat(second.blocks()).containsExactly(LayoutBlock.field("c", FieldWidth.FULL));
        assertThat(validated.schema().effectiveLayout()).isEqualTo(layout);
    }

    @Test
    void rejectsInvalidStepBlocks() {
        List<LayoutBlock> blocks = new ArrayList<>();
        blocks.add(LayoutBlock.step("  ", null, List.of(LayoutBlock.divider())));
        blocks.add(LayoutBlock.step("标".repeat(61), "说".repeat(301), List.of(LayoutBlock.divider())));
        blocks.add(LayoutBlock.step("空步骤", null, List.of()));
        blocks.add(LayoutBlock.step("外层", null, List.of(
                LayoutBlock.step("嵌套步骤", null, List.of(LayoutBlock.divider())))));
        blocks.add(LayoutBlock.step("分组嵌套", null, List.of(
                LayoutBlock.section("外分组", null, List.of(
                        LayoutBlock.section("内分组", null, List.of(LayoutBlock.divider())))))));
        List<String> errors = errorsOf(new FormRequest("T", "", "", null,
                new FormSchema(List.of(text("a", "A")), blocks)));

        assertThat(errors).contains(
                "布局元素 #1：步骤标题不能为空",
                "布局元素 #3：步骤标题不能超过 60 个字符",
                "布局元素 #3：步骤说明不能超过 300 个字符",
                "布局元素 #5：步骤至少需要包含 1 个字段或元素",
                "布局元素 #7：步骤只能位于顶层，不能嵌套在其他元素内",
                "字段 a 未出现在布局中（每个字段必须且只能出现一次）");
        assertThat(errors).anyMatch(e -> e.contains("布局元素 #10") && e.endsWith("分组不能嵌套分组"));

        List<FieldDef> fields = new ArrayList<>();
        List<LayoutBlock> manySteps = new ArrayList<>();
        for (int i = 0; i < FormSchemaValidator.MAX_STEPS + 1; i++) {
            fields.add(text("f" + i, "F" + i));
            manySteps.add(LayoutBlock.step("步骤" + i, null, List.of(LayoutBlock.field("f" + i, FieldWidth.FULL))));
        }
        assertThat(errorsOf(new FormRequest("T", "", "", null, new FormSchema(fields, manySteps))))
                .containsExactly("步骤数量不能超过 6 个");

        List<String> mixed = errorsOf(new FormRequest("T", "", "", null, new FormSchema(
                List.of(text("a", "A"), text("b", "B")),
                List.of(LayoutBlock.step("步骤", null, List.of(LayoutBlock.field("a", FieldWidth.FULL))),
                        LayoutBlock.field("b", FieldWidth.FULL)))));
        assertThat(mixed).containsExactly("分步表单的顶层只能包含步骤，不能与其他布局元素混用");
    }

    @Test
    void normalizesTimeWindowAndDefaultsToUnbounded() {
        FormSchemaValidator.ValidatedForm validated = validator.validate(new FormRequest("T", "", "",
                new FormSettings("提交", "感谢", FormTheme.DEFAULT, " 2026-12-27T09:00 ", " 2026-12-31T18:00 "),
                new FormSchema(List.of(text("a", "A")))));
        assertThat(validated.settings().opensAt()).isEqualTo("2026-12-27T09:00");
        assertThat(validated.settings().closesAt()).isEqualTo("2026-12-31T18:00");
        assertThat(validated.settings().opensAtTime()).isEqualTo(LocalDateTime.of(2026, 12, 27, 9, 0));
        assertThat(validated.settings().closesAtTime()).isEqualTo(LocalDateTime.of(2026, 12, 31, 18, 0));

        FormSchemaValidator.ValidatedForm blank = validator.validate(new FormRequest("T", "", "",
                new FormSettings(FormSettings.DEFAULT.submitButtonLabel(), FormSettings.DEFAULT.successMessage(),
                        FormTheme.DEFAULT, "  ", ""),
                new FormSchema(List.of(text("a", "A")))));
        assertThat(blank.settings().opensAt()).isNull();
        assertThat(blank.settings().closesAt()).isNull();
        assertThat(blank.settings()).isEqualTo(FormSettings.DEFAULT);

        FormSchemaValidator.ValidatedForm opensOnly = validator.validate(new FormRequest("T", "", "",
                new FormSettings("提交", "感谢", FormTheme.DEFAULT, "2026-12-27T09:00", null),
                new FormSchema(List.of(text("a", "A")))));
        assertThat(opensOnly.settings().opensAt()).isEqualTo("2026-12-27T09:00");
        assertThat(opensOnly.settings().closesAt()).isNull();
    }

    @Test
    void rejectsMalformedOrReversedTimeWindow() {
        FormSettings reversed = new FormSettings("提交", "感谢", FormTheme.DEFAULT,
                "2026-12-31T18:00", "2026-12-27T09:00");
        assertThat(errorsOf(new FormRequest("T", "", "", reversed,
                new FormSchema(List.of(text("a", "A")))))).containsExactly("截止时间必须晚于开放时间");

        FormSettings equal = new FormSettings("提交", "感谢", FormTheme.DEFAULT,
                "2026-12-27T09:00", "2026-12-27T09:00");
        assertThat(errorsOf(new FormRequest("T", "", "", equal,
                new FormSchema(List.of(text("a", "A")))))).containsExactly("截止时间必须晚于开放时间");

        FormSettings malformed = new FormSettings("提交", "感谢", FormTheme.DEFAULT,
                "2026-12-27 09:00", "2026-02-30T10:00");
        assertThat(errorsOf(new FormRequest("T", "", "", malformed,
                new FormSchema(List.of(text("a", "A"))))))
                .containsExactly("开放时间格式无效，请使用 YYYY-MM-DD HH:mm",
                        "截止时间格式无效，请使用 YYYY-MM-DD HH:mm");

        FormSettings seconds = new FormSettings("提交", "感谢", FormTheme.DEFAULT,
                "2026-12-27T09:00:00", null);
        assertThat(errorsOf(new FormRequest("T", "", "", seconds,
                new FormSchema(List.of(text("a", "A"))))))
                .containsExactly("开放时间格式无效，请使用 YYYY-MM-DD HH:mm");

        LocaleContextHolder.setLocale(Locale.ENGLISH);
        assertThat(errorsOf(new FormRequest("T", "", "", reversed,
                new FormSchema(List.of(text("a", "A"))))))
                .containsExactly("Closing time must be later than opening time");
    }
}
