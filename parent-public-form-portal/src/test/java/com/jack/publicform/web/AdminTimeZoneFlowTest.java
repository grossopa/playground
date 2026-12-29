package com.jack.publicform.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.test.web.servlet.MvcResult;

import com.jack.publicform.model.FieldType;
import com.jack.publicform.model.FormDefinition;
import com.jack.publicform.model.FormSubmission;
import com.jack.publicform.support.MutableClock;

@SpringBootTest(properties = "portal.time-zone=Pacific/Kiritimati")
@AutoConfigureMockMvc
@Import(AdminTimeZoneFlowTest.ClockConfig.class)
class AdminTimeZoneFlowTest extends IntegrationTestSupport {

    static final Instant NOW = Instant.parse("2026-12-26T23:30:00Z");

    @TestConfiguration(proxyBeanMethods = false)
    static class ClockConfig {

        @Bean
        @Primary
        MutableClock testClock() {
            return new MutableClock(NOW);
        }
    }

    @Autowired
    private MutableClock clock;

    @BeforeEach
    void resetClock() {
        clock.set(NOW);
    }

    @Test
    void adminPagesAndExportFileNameUseConfiguredZone() throws Exception {
        AdminClient admin = loginAsAdmin();
        FormDefinition form = createPublished("tz-form", "时区测试",
                List.of(field("name", FieldType.TEXT, "姓名", true)));
        FormSubmission submission = submissionService.submit(form, Map.of("name", "张三"), "iphash", "UA");

        // 2026-12-26T23:30:00Z is 2026-12-27 13:30:00 in Pacific/Kiritimati (UTC+14),
        // 2026-12-27 07:30:00 in the host zone Asia/Shanghai and 2026-12-26 in UTC.
        String expected = "2026-12-27 13:30:00";
        for (String page : List.of("/admin", "/admin/forms", "/admin/forms/" + form.id() + "/submissions",
                "/admin/submissions/" + submission.id(), "/admin/audit")) {
            String body = html(mockMvc.perform(asAdmin(admin, get(page))).andExpect(status().isOk()).andReturn());
            assertThat(body).as(page).contains(expected).doesNotContain("2026-12-27 07:30:00");
        }

        MvcResult export = mockMvc.perform(asAdmin(admin, get("/admin/forms/" + form.id() + "/export.csv")))
                .andExpect(status().isOk())
                .andReturn();
        assertThat(export.getResponse().getHeader("Content-Disposition"))
                .contains("submissions-tz-form-20261227.csv")
                .doesNotContain("20261226");
    }
}
