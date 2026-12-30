package com.jack.publicform.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.groups.Tuple.tuple;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MvcResult;

import com.jack.publicform.model.FieldType;
import com.jack.publicform.model.FieldWidth;
import com.jack.publicform.model.FormDefinition;
import com.jack.publicform.model.FormTheme;
import com.jack.publicform.model.LayoutBlock;
import com.jack.publicform.model.LayoutBlockKind;

@SpringBootTest
@AutoConfigureMockMvc
class SteppedFormFlowTest extends IntegrationTestSupport {

    private static final String STEPPED_JSON = """
            {
              "title": "参会报名",
              "slug": "stepped-event",
              "settings": {"submitButtonLabel": "提交报名", "successMessage": "报名成功", "theme": "OCEAN"},
              "schema": {
                "fields": [
                  {"key": "name", "type": "TEXT", "label": "姓名", "required": true},
                  {"key": "email", "type": "EMAIL", "label": "邮箱", "required": true},
                  {"key": "session", "type": "RADIO", "label": "场次", "required": true,
                   "options": ["上午场", "下午场"]},
                  {"key": "interests", "type": "CHECKBOX", "label": "兴趣", "required": true,
                   "options": ["参观", "讲座"]},
                  {"key": "consent", "type": "CONSENT", "label": "我已知悉", "required": true}
                ],
                "layout": [
                  {"kind": "STEP", "title": "参会信息", "description": "请填写您的个人信息", "blocks": [
                    {"kind": "FIELD", "key": "name", "width": "HALF"},
                    {"kind": "FIELD", "key": "email", "width": "HALF"}
                  ]},
                  {"kind": "STEP", "title": "参会选择", "blocks": [
                    {"kind": "SECTION", "title": "场次", "description": "请选择", "blocks": [
                      {"kind": "FIELD", "key": "session", "width": "FULL"},
                      {"kind": "FIELD", "key": "interests", "width": "FULL"}
                    ]},
                    {"kind": "FIELD", "key": "consent", "width": "FULL"}
                  ]}
                ]
              }
            }
            """;

    private static String sectionTag(String html, String marker) {
        Matcher m = Pattern.compile("<section\\b[^>]*" + Pattern.quote(marker) + "[^>]*>").matcher(html);
        assertThat(m.find()).as("section tag containing " + marker).isTrue();
        return m.group();
    }

    @Test
    void steppedFormIsStoredAndRenderedAsWizard() throws Exception {
        AdminClient admin = loginAsAdmin();
        mockMvc.perform(asAdmin(admin, jsonPost("/api/admin/forms", STEPPED_JSON)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.slug").value("stepped-event"));

        FormDefinition stored = formService.findBySlug("stepped-event").orElseThrow();
        assertThat(stored.settings().theme()).isEqualTo(FormTheme.OCEAN);
        List<LayoutBlock> layout = stored.schema().layout();
        assertThat(layout).extracting(LayoutBlock::kind)
                .containsExactly(LayoutBlockKind.STEP, LayoutBlockKind.STEP);
        assertThat(stored.schema().stepped()).isTrue();
        assertThat(layout.get(0).title()).isEqualTo("参会信息");
        assertThat(layout.get(0).description()).isEqualTo("请填写您的个人信息");
        assertThat(layout.get(0).blocks()).extracting(LayoutBlock::key, LayoutBlock::width)
                .containsExactly(tuple("name", FieldWidth.HALF), tuple("email", FieldWidth.HALF));
        assertThat(layout.get(1).blocks()).extracting(LayoutBlock::kind)
                .containsExactly(LayoutBlockKind.SECTION, LayoutBlockKind.FIELD);
        assertThat(layout.get(1).blocks().get(0).blocks()).extracting(LayoutBlock::key)
                .containsExactly("session", "interests");

        formService.publish(stored.id(), "test-admin", "iphash");

        PublicPage page = openPublicForm("stepped-event");
        String body = page.html();
        assertThat(body).contains(
                "data-theme=\"ocean\"",
                "class=\"pf-form pf-wizard\"",
                "class=\"pf-steps-nav\"",
                "data-step-index=\"0\"",
                "data-step-index=\"1\"",
                "data-step-index=\"2\"",
                "data-step-index=\"3\"",
                "aria-current=\"step\"",
                "id=\"pf_step_0\"",
                "id=\"pf_step_1\"",
                "id=\"pf_step_review\"",
                "data-wizard-next",
                "data-wizard-back",
                "下一步：参会选择",
                "下一步：审核",
                "上一步",
                "审核",
                "确认",
                "id=\"pf-review\"",
                "id=\"pf-review-empty\"",
                "pf-actions-fallback",
                "data-pf-print",
                "打印页面",
                "src=\"/js/form.js\"",
                "data-field-key=\"consent\"",
                "data-field-type=\"RADIO\"",
                "data-field-type=\"CHECKBOX\"",
                "data-required=\"true\"",
                "请填写您的个人信息",
                "请选择",
                "name=\"f_session\"",
                "name=\"f_interests\"",
                "&quot;fieldRequired&quot;:&quot;此项为必填项&quot;");
        assertThat(body.indexOf("id=\"pf_step_0\"")).isLessThan(body.indexOf("id=\"pf_step_1\""));
        assertThat(body.indexOf("id=\"pf_step_1\"")).isLessThan(body.indexOf("id=\"pf_step_review\""));
        String reviewTag = sectionTag(body, "pf-step-review");
        assertThat(reviewTag).contains(
                "data-step-index=\"2\"", " hidden", "aria-labelledby=\"pf_step_review\"");
        assertThat(body).doesNotContain("style=\"", "<script>");
        // Indicator markers must not collide with the review panel class used by form.js.
        assertThat(body).contains("class=\"pf-step pf-ind-review\"", "class=\"pf-step pf-ind-confirm\"");
        assertThat(body).doesNotContain("pf-step pf-step-review", "pf-step pf-step-confirm");

        MvcResult en = mockMvc.perform(get("/f/stepped-event").param("lang", "en"))
                .andExpect(status().isOk()).andReturn();
        assertThat(html(en)).contains(
                "aria-label=\"Form steps\"",
                "Continue to: 参会选择",
                "Continue to: Review",
                ">Review</span>",
                ">Confirmation</span>",
                ">Back</button>",
                "Print page");

        MvcResult invalid = mockMvc.perform(publicPost("stepped-event", page).param("f_name", "小明"))
                .andExpect(status().is(422)).andReturn();
        String invalidHtml = html(invalid);
        assertThat(invalidHtml).contains(
                "class=\"pf-form pf-wizard\"",
                "class=\"pf-field w-half has-error\"",
                "class=\"pf-field w-full has-error\"",
                "aria-invalid=\"true\"",
                "value=\"小明\"",
                "id=\"err_email\"",
                "id=\"err_consent\"",
                "此项为必填项",
                "请至少选择 1 项",
                "请勾选同意");
        assertThat(countRows("form_submission")).isZero();

        MvcResult accepted = mockMvc.perform(publicPost("stepped-event", page)
                        .param("f_name", "小明")
                        .param("f_email", "ming@example.com")
                        .param("f_session", "上午场")
                        .param("f_interests", "参观", "讲座")
                        .param("f_consent", "1"))
                .andExpect(status().is3xxRedirection())
                .andReturn();
        String location = accepted.getResponse().getRedirectedUrl();
        assertThat(location).matches(".*/f/stepped-event/done\\?ref=[0-9A-Z]{10}$");
        String reference = referencedValue(location);
        assertThat(countRows("form_submission")).isEqualTo(1);

        MvcResult done = mockMvc.perform(get("/f/stepped-event/done").param("ref", reference))
                .andExpect(status().isOk()).andReturn();
        String doneHtml = html(done);
        assertThat(doneHtml).contains(
                "class=\"pf-steps-nav\"",
                "pf-steps-done",
                "is-complete",
                "is-current\" aria-current=\"step\"",
                "参会信息",
                "参会选择",
                "审核",
                "确认",
                "data-pf-print",
                "打印页面",
                "src=\"/js/form.js\"",
                reference);
        // Completed steps keep their numbers; the tick is drawn by CSS, not by swapping the number.
        assertThat(doneHtml).contains(
                "<span class=\"pf-step-num\" aria-hidden=\"true\">1</span>",
                "<span class=\"pf-step-num\" aria-hidden=\"true\">2</span>",
                "<span class=\"pf-step-num\" aria-hidden=\"true\">3</span>",
                "<span class=\"pf-step-num\" aria-hidden=\"true\">4</span>");
        assertThat(doneHtml).doesNotContain("✓");
        assertThat(doneHtml).doesNotContain("style=\"", "<script>");
    }

    @Test
    void plainFormIsNotRenderedAsWizard() throws Exception {
        createPublished("plain-form", "普通表单", List.of(field("name", FieldType.TEXT, "姓名", true)));

        PublicPage page = openPublicForm("plain-form");
        String body = page.html();
        assertThat(body).contains(
                "class=\"pf-actions\"",
                "data-pf-print",
                "src=\"/js/form.js\"",
                "name=\"f_name\"");
        assertThat(body).doesNotContain(
                "pf-wizard",
                "pf-steps-nav",
                "pf-step-panel",
                "data-wizard-next",
                "id=\"pf-review\"",
                "pf-actions-fallback");

        MvcResult accepted = mockMvc.perform(publicPost("plain-form", page).param("f_name", "小红"))
                .andExpect(status().is3xxRedirection()).andReturn();
        String reference = referencedValue(accepted.getResponse().getRedirectedUrl());
        MvcResult done = mockMvc.perform(get("/f/plain-form/done").param("ref", reference))
                .andExpect(status().isOk()).andReturn();
        String doneHtml = html(done);
        assertThat(doneHtml).contains("done-actions", "data-pf-print", "返回表单列表", reference);
        assertThat(doneHtml).doesNotContain("pf-steps-nav", "pf-steps-done");
    }

    @Test
    void steppedTextIsEscapedAndBuilderExposesStepControls() throws Exception {
        AdminClient admin = loginAsAdmin();
        String json = """
                {"title":"XSS","slug":"xss-steps",
                 "settings":{"submitButtonLabel":"提交","successMessage":"好","theme":"OCEAN"},
                 "schema":{"fields":[{"key":"a","type":"TEXT","label":"A","required":true}],
                   "layout":[
                     {"kind":"STEP","title":"<img src=x onerror=alert(1)>",
                      "description":"<b onmouseover=alert(2)>说明</b>",
                      "blocks":[{"kind":"FIELD","key":"a","width":"HALF"}]}
                   ]}}
                """;
        mockMvc.perform(asAdmin(admin, jsonPost("/api/admin/forms", json)))
                .andExpect(status().isCreated());
        FormDefinition stored = formService.findBySlug("xss-steps").orElseThrow();
        formService.publish(stored.id(), "test-admin", "iphash");

        String body = openPublicForm("xss-steps").html();
        assertThat(body).contains(
                "&lt;img src=x onerror=alert(1)&gt;",
                "&lt;b onmouseover=alert(2)&gt;说明&lt;/b&gt;");
        assertThat(body).doesNotContain("<img src=x onerror", "<b onmouseover");

        MvcResult done = mockMvc.perform(get("/f/xss-steps/done"))
                .andExpect(status().isOk()).andReturn();
        String doneHtml = html(done);
        assertThat(doneHtml).contains("&lt;img src=x onerror=alert(1)&gt;");
        assertThat(doneHtml).doesNotContain("<img src=x onerror");

        MvcResult edit = mockMvc.perform(asAdmin(admin, get("/admin/forms/" + stored.id() + "/edit")))
                .andExpect(status().isOk()).andReturn();
        String editHtml = html(edit);
        assertThat(editHtml).contains(
                "id=\"btn-add-step\"",
                "id=\"step-form\"",
                "id=\"step-title\"",
                "id=\"step-desc\"",
                "&quot;kind&quot;:&quot;STEP&quot;");
        assertThat(editHtml).doesNotContain("<img src=x onerror", "<b onmouseover");

        MvcResult fresh = mockMvc.perform(asAdmin(admin, get("/admin/forms/new")))
                .andExpect(status().isOk()).andReturn();
        assertThat(html(fresh)).contains(
                "id=\"btn-add-step\"",
                "id=\"step-form\"",
                "id=\"step-title\"",
                "maxlength=\"60\"",
                "id=\"step-desc\"");
    }
}
