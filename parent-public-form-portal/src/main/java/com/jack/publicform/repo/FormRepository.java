package com.jack.publicform.repo;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import com.jack.publicform.model.FormDefinition;
import com.jack.publicform.model.FormSchema;
import com.jack.publicform.model.FormSettings;
import com.jack.publicform.model.FormStatus;

import tools.jackson.databind.json.JsonMapper;

@Repository
public class FormRepository {

    private final JdbcClient jdbc;
    private final JsonMapper json;

    public FormRepository(JdbcClient jdbc, JsonMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    public void insert(FormDefinition f) {
        jdbc.sql("""
                INSERT INTO form_def (id, slug, title, description, status, schema_json, settings_json,
                                      version, created_by, created_at, updated_at, published_at, closed_at)
                VALUES (:id, :slug, :title, :description, :status, :schemaJson, :settingsJson,
                        :version, :createdBy, :createdAt, :updatedAt, :publishedAt, :closedAt)
                """)
                .param("id", f.id())
                .param("slug", f.slug())
                .param("title", f.title())
                .param("description", f.description())
                .param("status", f.status().name())
                .param("schemaJson", json.writeValueAsString(f.schema()))
                .param("settingsJson", json.writeValueAsString(f.settings()))
                .param("version", f.version())
                .param("createdBy", f.createdBy())
                .param("createdAt", f.createdAt())
                .param("updatedAt", f.updatedAt())
                .param("publishedAt", f.publishedAt())
                .param("closedAt", f.closedAt())
                .update();
    }

    public boolean update(FormDefinition f, int expectedVersion) {
        int rows = jdbc.sql("""
                UPDATE form_def
                   SET slug = :slug, title = :title, description = :description, status = :status,
                       schema_json = :schemaJson, settings_json = :settingsJson, version = :version,
                       updated_at = :updatedAt, published_at = :publishedAt, closed_at = :closedAt
                 WHERE id = :id AND version = :expectedVersion
                """)
                .param("id", f.id())
                .param("slug", f.slug())
                .param("title", f.title())
                .param("description", f.description())
                .param("status", f.status().name())
                .param("schemaJson", json.writeValueAsString(f.schema()))
                .param("settingsJson", json.writeValueAsString(f.settings()))
                .param("version", f.version())
                .param("updatedAt", f.updatedAt())
                .param("publishedAt", f.publishedAt())
                .param("closedAt", f.closedAt())
                .param("expectedVersion", expectedVersion)
                .update();
        return rows == 1;
    }

    public Optional<FormDefinition> findById(String id) {
        return jdbc.sql("SELECT * FROM form_def WHERE id = :id")
                .param("id", id)
                .query((rs, n) -> map(rs))
                .optional();
    }

    public Optional<FormDefinition> findBySlug(String slug) {
        return jdbc.sql("SELECT * FROM form_def WHERE slug = :slug")
                .param("slug", slug)
                .query((rs, n) -> map(rs))
                .optional();
    }

    public List<FormDefinition> findPage(int limit, int offset) {
        return jdbc.sql("""
                SELECT * FROM form_def
                 ORDER BY updated_at DESC, id DESC
                 LIMIT :limit OFFSET :offset
                """)
                .param("limit", limit)
                .param("offset", offset)
                .query((rs, n) -> map(rs))
                .list();
    }

    public List<FormDefinition> findRecent(int limit) {
        return jdbc.sql("SELECT * FROM form_def ORDER BY updated_at DESC, id DESC LIMIT :limit")
                .param("limit", limit)
                .query((rs, n) -> map(rs))
                .list();
    }

    public long count() {
        return jdbc.sql("SELECT COUNT(*) FROM form_def").query(Long.class).single();
    }

    public Map<FormStatus, Long> countByStatus() {
        Map<FormStatus, Long> counts = new EnumMap<>(FormStatus.class);
        jdbc.sql("SELECT status, COUNT(*) AS cnt FROM form_def GROUP BY status")
                .query(rs -> {
                    counts.put(FormStatus.valueOf(rs.getString("status")), rs.getLong("cnt"));
                });
        return counts;
    }

    public List<String> findAllSchemaJson() {
        return jdbc.sql("SELECT schema_json FROM form_def").query(String.class).list();
    }

    public List<FormDefinition> findPublished() {
        return jdbc.sql("SELECT * FROM form_def WHERE status = 'PUBLISHED' ORDER BY published_at DESC")
                .query((rs, n) -> map(rs))
                .list();
    }

    public boolean slugExists(String slug) {
        return jdbc.sql("SELECT COUNT(*) FROM form_def WHERE slug = :slug")
                .param("slug", slug)
                .query(Long.class)
                .single() > 0;
    }

    public boolean deleteDraft(String id, int version) {
        int rows = jdbc.sql("DELETE FROM form_def WHERE id = :id AND status = 'DRAFT' AND version = :version")
                .param("id", id)
                .param("version", version)
                .update();
        return rows == 1;
    }

    private FormDefinition map(ResultSet rs) throws SQLException {
        return new FormDefinition(
                rs.getString("id"),
                rs.getString("slug"),
                rs.getString("title"),
                rs.getString("description"),
                FormStatus.valueOf(rs.getString("status")),
                json.readValue(rs.getString("schema_json"), FormSchema.class),
                json.readValue(rs.getString("settings_json"), FormSettings.class),
                rs.getInt("version"),
                rs.getString("created_by"),
                readTimestamp(rs, "created_at"),
                readTimestamp(rs, "updated_at"),
                readTimestamp(rs, "published_at"),
                readTimestamp(rs, "closed_at"));
    }

    static OffsetDateTime readTimestamp(ResultSet rs, String column) throws SQLException {
        Object value = rs.getObject(column);
        if (value == null) {
            return null;
        }
        if (value instanceof OffsetDateTime odt) {
            return odt;
        }
        if (value instanceof Timestamp ts) {
            return ts.toInstant().atOffset(ZoneOffset.UTC);
        }
        if (value instanceof Instant instant) {
            return instant.atOffset(ZoneOffset.UTC);
        }
        throw new SQLException("Unsupported timestamp type for column " + column + ": " + value.getClass());
    }
}
