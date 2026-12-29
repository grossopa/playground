package com.jack.publicform.web;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.jdbc.core.simple.JdbcClient;

import com.jack.publicform.form.FormRequest;
import com.jack.publicform.model.AuditEntry;
import com.jack.publicform.model.FieldType;
import com.jack.publicform.model.FormDefinition;
import com.jack.publicform.model.FormSchema;
import com.jack.publicform.model.FormSettings;
import com.jack.publicform.model.FormStatus;
import com.jack.publicform.model.FormSubmission;
import com.jack.publicform.repo.AuditRepository;

@SpringBootTest
@AutoConfigureMockMvc
@Import(AuditFailureFlowTest.FailingAuditConfig.class)
class AuditFailureFlowTest extends IntegrationTestSupport {

    @TestConfiguration(proxyBeanMethods = false)
    static class FailingAuditConfig {

        @Bean
        @Primary
        AuditRepository failingAuditRepository(JdbcClient jdbc) {
            return new AuditRepository(jdbc) {
                @Override
                public void insert(AuditEntry e) {
                    throw new DataAccessResourceFailureException("simulated audit outage");
                }
            };
        }
    }

    @Autowired
    private AuditRepository auditRepository;

    @Test
    void businessWritesStillCommitWhenAuditInsertFails() {
        assertThat(auditRepository.getClass().getName()).as("failing AuditRepository override is active")
                .contains("AuditFailureFlowTest");

        FormDefinition draft = formService.create(new FormRequest("审计宕机", "audit-down", "", FormSettings.DEFAULT,
                        new FormSchema(List.of(field("name", FieldType.TEXT, "姓名", true)))),
                "test-admin", "iphash");
        FormDefinition published = formService.publish(draft.id(), "test-admin", "iphash");
        FormSubmission submission = submissionService.submit(published, Map.of("name", "张三"), "iphash", "UA");

        assertThat(published.status()).isEqualTo(FormStatus.PUBLISHED);
        assertThat(published.version()).isEqualTo(2);
        assertThat(submission.reference()).isNotBlank();
        assertThat(formService.findById(draft.id()).orElseThrow().status()).isEqualTo(FormStatus.PUBLISHED);
        assertThat(countRows("form_submission")).isEqualTo(1);
        assertThat(countRows("audit_log")).isZero();
    }
}
