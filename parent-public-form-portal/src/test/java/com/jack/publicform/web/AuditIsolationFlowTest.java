package com.jack.publicform.web;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import com.jack.publicform.service.AuditService;

@SpringBootTest
@AutoConfigureMockMvc
class AuditIsolationFlowTest extends IntegrationTestSupport {

    @Autowired
    private AuditService audit;

    @Autowired
    private PlatformTransactionManager txManager;

    @Test
    void auditRowsSurviveOuterTransactionRollback() {
        new TransactionTemplate(txManager).executeWithoutResult(status -> {
            jdbc.sql("""
                    INSERT INTO form_def (id, slug, title, description, status, schema_json, settings_json,
                                          version, created_by, created_at, updated_at)
                    VALUES ('rolled-back', 'rolled-back', '回滚表单', '', 'DRAFT', '{"fields":[]}', '{}',
                            1, 'tester', CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)
                    """).update();
            audit.record("tester", "OUTER_ROLLED_BACK", "form", "rolled-back", "probe", "iphash");
            status.setRollbackOnly();
        });

        assertThat(countRows("form_def")).isZero();
        assertThat(auditActions()).containsExactly("OUTER_ROLLED_BACK");
    }
}
