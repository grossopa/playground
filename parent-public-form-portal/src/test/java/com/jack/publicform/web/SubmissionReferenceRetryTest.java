package com.jack.publicform.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.UUID;
import java.util.concurrent.ConcurrentLinkedQueue;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;

import com.jack.publicform.model.FieldType;
import com.jack.publicform.model.FormDefinition;
import com.jack.publicform.model.FormSubmission;
import com.jack.publicform.service.RandomCodes;
import com.jack.publicform.service.SubmissionReferenceGenerator;

@SpringBootTest
@AutoConfigureMockMvc
class SubmissionReferenceRetryTest extends IntegrationTestSupport {

    private static final Queue<String> FORCED = new ConcurrentLinkedQueue<>();

    @TestConfiguration(proxyBeanMethods = false)
    static class ReferenceOverride {
        @Bean
        @Primary
        SubmissionReferenceGenerator testReferenceGenerator() {
            return () -> {
                String forced = FORCED.poll();
                return forced != null ? forced : RandomCodes.reference();
            };
        }
    }

    @BeforeEach
    void clearForcedReferences() {
        FORCED.clear();
    }

    private void insertExistingSubmission(String formId, String reference) {
        jdbc.sql("""
                INSERT INTO form_submission (id, reference, form_id, form_version, data_json, submitted_at)
                VALUES (:id, :reference, :formId, 1, '{}', :submittedAt)
                """)
                .param("id", UUID.randomUUID().toString())
                .param("reference", reference)
                .param("formId", formId)
                .param("submittedAt", OffsetDateTime.now())
                .update();
    }

    @Test
    void duplicateReferenceIsRetriedAndSecondReferenceIsPersisted() {
        FormDefinition form = createPublished("retry-form", "重试测试",
                List.of(field("name", FieldType.TEXT, "姓名", true)));
        insertExistingSubmission(form.id(), "AAAAAAAAAA");
        FORCED.add("AAAAAAAAAA");
        FORCED.add("BBBBBBBBBB");

        FormSubmission saved = submissionService.submit(form, Map.of("name", "张三"), "iphash", "JUnit");

        assertThat(saved.reference()).isEqualTo("BBBBBBBBBB");
        assertThat(countRows("form_submission")).isEqualTo(2);
        assertThat(submissionService.findById(saved.id()).orElseThrow().reference()).isEqualTo("BBBBBBBBBB");
        assertThat(auditDetails("SUBMISSION_RECEIVED")).containsExactly("ref=BBBBBBBBBB version=2");
    }

    @Test
    void exhaustedReferenceAttemptsFailWithoutPersistingOrAuditing() {
        FormDefinition form = createPublished("retry-exhaust", "重试耗尽",
                List.of(field("name", FieldType.TEXT, "姓名", true)));
        insertExistingSubmission(form.id(), "AAAAAAAAAA");
        for (int i = 0; i < 10; i++) {
            FORCED.add("AAAAAAAAAA");
        }

        assertThatThrownBy(() -> submissionService.submit(form, Map.of("name", "x"), null, null))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("unique submission reference");
        assertThat(countRows("form_submission")).isEqualTo(1);
        assertThat(auditDetails("SUBMISSION_RECEIVED")).isEmpty();
        assertThat(submissionService.findById("missing")).isEmpty();
    }
}
