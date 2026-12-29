package com.jack.publicform.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MvcResult;

import com.jack.publicform.model.FieldWidth;
import com.jack.publicform.model.FormDefinition;
import com.jack.publicform.model.FormSchema;
import com.jack.publicform.model.FormSettings;
import com.jack.publicform.model.FormTheme;
import com.jack.publicform.model.LayoutBlock;
import com.jack.publicform.model.LayoutBlockKind;

@SpringBootTest
@AutoConfigureMockMvc
class LayoutThemeFlowTest extends IntegrationTestSupport {

    @Test
    void layoutAndThemeAreValidatedStoredAndRendered() throws Exception {
        AdminClient admin = loginAsAdmin();
        String json = """
                {
                  "title": "亲子活动报名",
                  "slug": "family-day",
                  "description": "活动信息",
                  "settings": {"submitButtonLabel": "提交报名", "successMessage": "报名成功", "theme": "FOREST"},
                  "schema": {
                    "fields": [
                      {"key": "child_name", "type": "TEXT", "label": "孩子姓名", "required": true},
                      {"key": "age", "type": "NUMBER", "label": "年龄", "required": true},
                      {"key": "note", "type": "TEXTAREA", "label": "备注", "required": false},
                      {"key": "consent", "type": "CONSENT", "label": "我已知悉", "required": true}
                    ],
                    "layout": [
                      {"kind": "SUBHEADING", "title": "基本信息"},
                      {"kind": "SECTION", "title": "孩子信息", "description": "请填写参加活动的孩子", "blocks": [
                        {"kind": "FIELD", "key": "child_name", "width": "HALF"},
                        {"kind": "FIELD", "key": "age", "width": "HALF"}
                      ]},
                      {"kind": "DIVIDER"},
                      {"kind": "SECTION", "title": "补充信息", "blocks": [
                        {"kind": "FIELD", "key": "note", "width": "THIRD"},
                        {"kind": "FIELD", "key": "consent", "width": "THIRD"}
                      ]}
                    ]
                  }
                }
                """;
        mockMvc.perform(asAdmin(admin, jsonPost("/api/admin/forms", json)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.slug").value("family-day"));

        FormDefinition stored = formService.findBySlug("family-day").orElseThrow();
        assertThat(stored.settings().theme()).isEqualTo(FormTheme.FOREST);
        List<LayoutBlock> layout = stored.schema().layout();
        assertThat(layout).extracting(LayoutBlock::kind).containsExactly(
                LayoutBlockKind.SUBHEADING, LayoutBlockKind.SECTION, LayoutBlockKind.DIVIDER, LayoutBlockKind.SECTION);
        assertThat(layout.get(1).blocks()).extracting(LayoutBlock::key, LayoutBlock::width)
                .containsExactly(org.assertj.core.groups.Tuple.tuple("child_name", FieldWidth.HALF),
                        org.assertj.core.groups.Tuple.tuple("age", FieldWidth.HALF));
        assertThat(layout.get(3).blocks()).extracting(LayoutBlock::width)
                .containsExactly(FieldWidth.THIRD, FieldWidth.THIRD);
        assertThat(stored.schema().effectiveLayout()).isEqualTo(layout);

        formService.publish(stored.id(), "test-admin", "iphash");

        PublicPage page = openPublicForm("family-day");
        String body = page.html();
        assertThat(body).contains(
                "data-theme=\"forest\"",
                "class=\"pf-grid\"",
                "class=\"pf-subheading\">基本信息</h3>",
                "<legend class=\"pf-section-title\">孩子信息</legend>",
                "请填写参加活动的孩子",
                "class=\"pf-divider\"",
                "pf-field w-half",
                "pf-field w-third",
                "name=\"f_child_name\"",
                "name=\"f_age\"",
                "name=\"f_note\"",
                "name=\"f_consent\"");
        assertThat(body.indexOf("基本信息")).isLessThan(body.indexOf("孩子信息"));
        assertThat(body.indexOf("孩子信息")).isLessThan(body.indexOf("补充信息"));
        assertThat(body).doesNotContain("style=\"", "<script>");

        mockMvc.perform(publicPost("family-day", page)
                        .param("f_child_name", "小明")
                        .param("f_age", "7")
                        .param("f_note", "无")
                        .param("f_consent", "1"))
                .andExpect(status().is3xxRedirection());
        assertThat(countRows("form_submission")).isEqualTo(1);
    }

    @Test
    void legacyStoredFormWithoutLayoutOrThemeRendersFlatWithDefaultTheme() throws Exception {
        jdbc.sql("""
                INSERT INTO form_def (id, slug, title, description, status, schema_json, settings_json,
                    version, created_by, created_at, updated_at, published_at)
                VALUES ('legacy-id', 'legacy-form', '旧表单', '', 'PUBLISHED',
                    '{"fields":[{"key":"name","type":"TEXT","label":"姓名","required":true}]}',
                    '{"submitButtonLabel":"提交","successMessage":"感谢您的提交！"}',
                    1, 'seed', CURRENT_TIMESTAMP, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)
                """).update();

        FormDefinition legacy = formService.findBySlug("legacy-form").orElseThrow();
        assertThat(legacy.settings().theme()).isEqualTo(FormTheme.DEFAULT);
        assertThat(legacy.schema().layout()).isEmpty();
        assertThat(legacy.schema().effectiveLayout()).singleElement().satisfies(block -> {
            assertThat(block.kind()).isEqualTo(LayoutBlockKind.FIELD);
            assertThat(block.key()).isEqualTo("name");
            assertThat(block.width()).isEqualTo(FieldWidth.FULL);
        });

        String body = openPublicForm("legacy-form").html();
        assertThat(body).contains("data-theme=\"default\"", "class=\"pf-grid\"", "pf-field w-full",
                "name=\"f_name\"");

        AdminClient admin = loginAsAdmin();
        MvcResult edit = mockMvc.perform(asAdmin(admin, get("/admin/forms/legacy-id/edit")))
                .andExpect(status().isOk()).andReturn();
        String editHtml = html(edit);
        assertThat(editHtml).contains(
                "&quot;layout&quot;:[{&quot;kind&quot;:&quot;FIELD&quot;,&quot;key&quot;:&quot;name&quot;,"
                        + "&quot;width&quot;:&quot;FULL&quot;}]",
                "&quot;theme&quot;:&quot;DEFAULT&quot;");
    }

    @Test
    void legacyJsonDeserializesWithDefaults() {
        FormSchema schema = JSON.readValue(
                "{\"fields\":[{\"key\":\"name\",\"type\":\"TEXT\",\"label\":\"姓名\",\"required\":true}]}",
                FormSchema.class);
        assertThat(schema.layout()).isEmpty();
        assertThat(schema.effectiveLayout()).hasSize(1);
        assertThat(schema.effectiveLayout().get(0).key()).isEqualTo("name");

        FormSettings settings = JSON.readValue(
                "{\"submitButtonLabel\":\"提交\",\"successMessage\":\"好\"}", FormSettings.class);
        assertThat(settings.theme()).isEqualTo(FormTheme.DEFAULT);
        FormSettings nullTheme = JSON.readValue(
                "{\"submitButtonLabel\":\"提交\",\"successMessage\":\"好\",\"theme\":null}", FormSettings.class);
        assertThat(nullTheme.theme()).isEqualTo(FormTheme.DEFAULT);
    }

    @SuppressWarnings("unchecked")
    @Test
    void invalidLayoutAndThemeAreRejected() throws Exception {
        AdminClient admin = loginAsAdmin();

        String badTheme = """
                {"title":"T","settings":{"submitButtonLabel":"提交","successMessage":"好",
                 "theme":"NEON;background:url(https://evil.example)"},
                 "schema":{"fields":[{"key":"a","type":"TEXT","label":"A","required":true}]}}
                """;
        mockMvc.perform(asAdmin(admin, jsonPost("/api/admin/forms", badTheme)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("请求体格式错误"));

        String badLayout = """
                {"title":"T","schema":{
                  "fields":[{"key":"a","type":"TEXT","label":"A","required":true},
                            {"key":"b","type":"TEXT","label":"B","required":true}],
                  "layout":[
                    {"kind":"FIELD","key":"a","width":"HALF"},
                    {"kind":"FIELD","key":"a","width":"FULL"},
                    {"kind":"FIELD","key":"ghost","width":"FULL"},
                    {"kind":"SUBHEADING","title":"   "},
                    {"kind":"SECTION","title":"空分组","blocks":[]},
                    {"kind":"SECTION","title":"嵌套","blocks":[
                      {"kind":"SECTION","title":"内层","blocks":[{"kind":"DIVIDER"}]}
                    ]}
                  ]}}
                """;
        MvcResult res = mockMvc.perform(asAdmin(admin, jsonPost("/api/admin/forms", badLayout)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("表单配置校验失败"))
                .andReturn();
        List<String> errors = (List<String>) parseMap(res).get("errors");
        assertThat(errors)
                .anyMatch(e -> e.contains("重复引用"))
                .anyMatch(e -> e.contains("不存在的字段 ghost"))
                .anyMatch(e -> e.contains("子标题内容不能为空"))
                .anyMatch(e -> e.contains("分组至少需要包含 1 个字段或元素"))
                .anyMatch(e -> e.contains("分组不能嵌套分组"))
                .anyMatch(e -> e.contains("未出现在布局中") && e.contains("b"));
        assertThat(countRows("form_def")).isZero();
    }

    @Test
    void layoutTextIsEscapedOnPublicAndBuilderPages() throws Exception {
        AdminClient admin = loginAsAdmin();
        String json = """
                {"title":"XSS","slug":"xss-layout",
                 "settings":{"submitButtonLabel":"提交","successMessage":"好","theme":"OCEAN"},
                 "schema":{"fields":[{"key":"a","type":"TEXT","label":"A","required":true}],
                   "layout":[
                     {"kind":"SUBHEADING","title":"<img src=x onerror=alert(1)>"},
                     {"kind":"SECTION","title":"<script>alert(1)</script>",
                      "description":"<b onmouseover=alert(2)>描述</b>",
                      "blocks":[{"kind":"FIELD","key":"a","width":"HALF"}]}
                   ]}}
                """;
        mockMvc.perform(asAdmin(admin, jsonPost("/api/admin/forms", json)))
                .andExpect(status().isCreated());
        FormDefinition stored = formService.findBySlug("xss-layout").orElseThrow();
        formService.publish(stored.id(), "test-admin", "iphash");

        String body = openPublicForm("xss-layout").html();
        assertThat(body).contains(
                "data-theme=\"ocean\"",
                "&lt;img src=x onerror=alert(1)&gt;",
                "&lt;script&gt;alert(1)&lt;/script&gt;",
                "&lt;b onmouseover=alert(2)&gt;描述&lt;/b&gt;");
        assertThat(body).doesNotContain("<img src=x onerror", "<script>alert(1)</script>",
                "<b onmouseover");

        MvcResult edit = mockMvc.perform(asAdmin(admin, get("/admin/forms/" + stored.id() + "/edit")))
                .andExpect(status().isOk()).andReturn();
        assertThat(html(edit)).doesNotContain("<img src=x onerror", "<script>alert(1)</script>",
                "<b onmouseover");
    }

    @Test
    void builderPageEmbedsLayoutThemeAndPreviewMarkup() throws Exception {
        AdminClient admin = loginAsAdmin();
        MvcResult page = mockMvc.perform(asAdmin(admin, get("/admin/forms/new")))
                .andExpect(status().isOk()).andReturn();
        String body = html(page);
        assertThat(body).contains(
                "id=\"meta-theme\"",
                "<option value=\"DEFAULT\">品牌红（默认）</option>",
                "<option value=\"OCEAN\">海洋蓝</option>",
                "<option value=\"FOREST\">森林绿</option>",
                "<option value=\"AMBER\">琥珀橙</option>",
                "<option value=\"VIOLET\">紫罗兰</option>",
                "<option value=\"GRAPHITE\">石墨黑</option>",
                "id=\"layout-list\"",
                "id=\"btn-add-subheading\"",
                "id=\"btn-add-divider\"",
                "id=\"btn-add-section\"",
                "id=\"f-width\"",
                "<option value=\"FULL\">整行</option>",
                "<option value=\"HALF\">半行（一行 2 个）</option>",
                "<option value=\"THIRD\">三分之一行（一行 3 个）</option>",
                "id=\"preview-card\"",
                "id=\"preview-fields\"",
                "id=\"btn-preview-desktop\"",
                "id=\"btn-preview-mobile\"",
                "&quot;layout&quot;:[]");
    }
}
