package com.jack.publicform.repo;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import com.jack.publicform.model.FormSubmission;

import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

@Repository
public class SubmissionRepository {

    public record RecentSubmission(String reference, String formId, String formTitle, String formSlug,
                                   OffsetDateTime submittedAt) {
    }

    private static final TypeReference<Map<String, Object>> DATA_TYPE = new TypeReference<>() {
    };

    private final JdbcClient jdbc;
    private final JsonMapper json;

    public SubmissionRepository(JdbcClient jdbc, JsonMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    public void insert(FormSubmission s) {
        jdbc.sql("""
                INSERT INTO form_submission (id, reference, form_id, form_version, data_json,
                                             submitted_at, ip_hash, user_agent)
                VALUES (:id, :reference, :formId, :formVersion, :dataJson,
                        :submittedAt, :ipHash, :userAgent)
                """)
                .param("id", s.id())
                .param("reference", s.reference())
                .param("formId", s.formId())
                .param("formVersion", s.formVersion())
                .param("dataJson", json.writeValueAsString(s.data()))
                .param("submittedAt", s.submittedAt())
                .param("ipHash", s.ipHash())
                .param("userAgent", s.userAgent())
                .update();
    }

    public Optional<FormSubmission> findById(String id) {
        return jdbc.sql("SELECT * FROM form_submission WHERE id = :id")
                .param("id", id)
                .query((rs, n) -> map(rs))
                .optional();
    }

    public List<FormSubmission> findByFormId(String formId, int limit, int offset) {
        return jdbc.sql("""
                SELECT * FROM form_submission
                 WHERE form_id = :formId
                 ORDER BY submitted_at DESC, reference DESC
                 LIMIT :limit OFFSET :offset
                """)
                .param("formId", formId)
                .param("limit", limit)
                .param("offset", offset)
                .query((rs, n) -> map(rs))
                .list();
    }

    public List<FormSubmission> findAllByFormId(String formId) {
        return jdbc.sql("""
                SELECT * FROM form_submission
                 WHERE form_id = :formId
                 ORDER BY submitted_at ASC, reference ASC
                """)
                .param("formId", formId)
                .query((rs, n) -> map(rs))
                .list();
    }

    public long countByFormId(String formId) {
        return jdbc.sql("SELECT COUNT(*) FROM form_submission WHERE form_id = :formId")
                .param("formId", formId)
                .query(Long.class)
                .single();
    }

    public Map<String, Long> countByForm() {
        Map<String, Long> counts = new HashMap<>();
        jdbc.sql("SELECT form_id, COUNT(*) AS cnt FROM form_submission GROUP BY form_id")
                .query(rs -> {
                    counts.put(rs.getString("form_id"), rs.getLong("cnt"));
                });
        return counts;
    }

    public long countAll() {
        return jdbc.sql("SELECT COUNT(*) FROM form_submission").query(Long.class).single();
    }

    public long countSince(OffsetDateTime since) {
        return jdbc.sql("SELECT COUNT(*) FROM form_submission WHERE submitted_at >= :since")
                .param("since", since)
                .query(Long.class)
                .single();
    }

    public boolean existsByReference(String reference) {
        return jdbc.sql("SELECT COUNT(*) FROM form_submission WHERE reference = :reference")
                .param("reference", reference)
                .query(Long.class)
                .single() > 0;
    }

    public List<RecentSubmission> findRecent(int limit) {
        return jdbc.sql("""
                SELECT s.reference, s.form_id, f.title AS form_title, f.slug AS form_slug, s.submitted_at
                  FROM form_submission s
                  JOIN form_def f ON f.id = s.form_id
                 ORDER BY s.submitted_at DESC
                 LIMIT :limit
                """)
                .param("limit", limit)
                .query((rs, n) -> new RecentSubmission(
                        rs.getString("reference"),
                        rs.getString("form_id"),
                        rs.getString("form_title"),
                        rs.getString("form_slug"),
                        FormRepository.readTimestamp(rs, "submitted_at")))
                .list();
    }

    private FormSubmission map(ResultSet rs) throws SQLException {
        Map<String, Object> data = json.readValue(rs.getString("data_json"), DATA_TYPE);
        return new FormSubmission(
                rs.getString("id"),
                rs.getString("reference"),
                rs.getString("form_id"),
                rs.getInt("form_version"),
                data == null ? Map.of() : data,
                FormRepository.readTimestamp(rs, "submitted_at"),
                rs.getString("ip_hash"),
                rs.getString("user_agent"));
    }
}
