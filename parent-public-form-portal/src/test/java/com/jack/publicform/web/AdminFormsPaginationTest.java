package com.jack.publicform.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.model;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MvcResult;

import com.jack.publicform.model.FieldType;
import com.jack.publicform.model.FormDefinition;

@SpringBootTest
@AutoConfigureMockMvc
class AdminFormsPaginationTest extends IntegrationTestSupport {

    private static final Pattern SLUG_IN_ROW = Pattern.compile("<code>/f/([a-z0-9-]+)</code>");

    private static List<String> rowSlugs(String html) {
        Matcher matcher = SLUG_IN_ROW.matcher(html);
        List<String> slugs = new ArrayList<>();
        while (matcher.find()) {
            slugs.add(matcher.group(1));
        }
        return slugs;
    }

    @Test
    void formsListIsPaginatedTwentyPerPage() throws Exception {
        AdminClient admin = loginAsAdmin();
        for (int i = 1; i <= 25; i++) {
            createDraft(String.format("page-form-%02d", i), "分页表单 " + i,
                    List.of(field("name", FieldType.TEXT, "姓名", true)));
        }

        MvcResult first = mockMvc.perform(asAdmin(admin, get("/admin/forms")))
                .andExpect(status().isOk()).andReturn();
        String firstHtml = html(first);
        List<String> firstSlugs = rowSlugs(firstHtml);
        assertThat(firstSlugs).hasSize(20);
        assertThat(firstHtml).contains("第 1 / 2 页", "page=2");
        assertThat(firstHtml).doesNotContain("page=0");

        MvcResult second = mockMvc.perform(asAdmin(admin, get("/admin/forms").param("page", "2")))
                .andExpect(status().isOk()).andReturn();
        String secondHtml = html(second);
        List<String> secondSlugs = rowSlugs(secondHtml);
        assertThat(secondSlugs).hasSize(5);
        assertThat(secondHtml).contains("第 2 / 2 页", "page=1");

        Set<String> all = new HashSet<>(firstSlugs);
        all.addAll(secondSlugs);
        assertThat(all).hasSize(25).contains("page-form-01", "page-form-25");
        assertThat(firstSlugs).doesNotContainAnyElementsOf(secondSlugs);

        MvcResult clampedHigh = mockMvc.perform(asAdmin(admin, get("/admin/forms").param("page", "99")))
                .andExpect(status().isOk()).andReturn();
        assertThat(rowSlugs(html(clampedHigh))).hasSize(5);
        MvcResult clampedLow = mockMvc.perform(asAdmin(admin, get("/admin/forms").param("page", "0")))
                .andExpect(status().isOk()).andReturn();
        assertThat(rowSlugs(html(clampedLow))).hasSize(20);
    }

    @Test
    void emptyFormListRendersWithoutPagination() throws Exception {
        AdminClient admin = loginAsAdmin();
        MvcResult page = mockMvc.perform(asAdmin(admin, get("/admin/forms")))
                .andExpect(status().isOk())
                .andExpect(model().attribute("total", 0L))
                .andExpect(model().attribute("totalPages", 1))
                .andReturn();
        assertThat(html(page)).doesNotContain("class=\"pagination\"");
    }

    @Test
    void dashboardUsesAggregatedCountsAndSubmissionTotalsPerPage() throws Exception {
        AdminClient admin = loginAsAdmin();
        FormDefinition open = createPublished("dash-pub-1", "已发布表单",
                List.of(field("name", FieldType.TEXT, "姓名", true)));
        FormDefinition toClose = createPublished("dash-pub-2", "将关闭表单",
                List.of(field("name", FieldType.TEXT, "姓名", true)));
        formService.close(toClose.id(), "test-admin", "iphash");
        createDraft("dash-draft-1", "草稿一", List.of(field("name", FieldType.TEXT, "姓名", true)));
        createDraft("dash-draft-2", "草稿二", List.of(field("name", FieldType.TEXT, "姓名", true)));
        submissionService.submit(open, Map.of("name", "甲"), null, null);
        submissionService.submit(open, Map.of("name", "乙"), null, null);

        mockMvc.perform(asAdmin(admin, get("/admin")))
                .andExpect(status().isOk())
                .andExpect(model().attribute("formTotal", 4L))
                .andExpect(model().attribute("formPublished", 1L))
                .andExpect(model().attribute("formDraft", 2L))
                .andExpect(model().attribute("formClosed", 1L))
                .andExpect(model().attribute("submissionTotal", 2L))
                .andExpect(model().attribute("submissionWeek", 2L));

        MvcResult list = mockMvc.perform(asAdmin(admin, get("/admin/forms")))
                .andExpect(status().isOk()).andReturn();
        String listHtml = html(list);
        assertThat(listHtml).contains(
                "href=\"/admin/forms/" + open.id() + "/submissions\">2</a>",
                "href=\"/admin/forms/" + toClose.id() + "/submissions\">0</a>");
        assertThat(formService.formStatusCounts().values().stream().mapToLong(Long::longValue).sum()).isEqualTo(4L);
    }
}
