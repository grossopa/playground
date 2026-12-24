package com.jack.publicform.repo;

import java.util.List;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import com.jack.publicform.model.AuditEntry;

@Repository
public class AuditRepository {

    private final JdbcClient jdbc;

    public AuditRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public void insert(AuditEntry e) {
        jdbc.sql("""
                INSERT INTO audit_log (id, actor, action, target_type, target_id, detail, ip_hash, created_at)
                VALUES (:id, :actor, :action, :targetType, :targetId, :detail, :ipHash, :createdAt)
                """)
                .param("id", e.id())
                .param("actor", e.actor())
                .param("action", e.action())
                .param("targetType", e.targetType())
                .param("targetId", e.targetId())
                .param("detail", e.detail())
                .param("ipHash", e.ipHash())
                .param("createdAt", e.createdAt())
                .update();
    }

    public List<AuditEntry> findRecent(int limit) {
        return jdbc.sql("SELECT * FROM audit_log ORDER BY created_at DESC, id DESC LIMIT :limit")
                .param("limit", limit)
                .query((rs, n) -> new AuditEntry(
                        rs.getString("id"),
                        rs.getString("actor"),
                        rs.getString("action"),
                        rs.getString("target_type"),
                        rs.getString("target_id"),
                        rs.getString("detail"),
                        rs.getString("ip_hash"),
                        FormRepository.readTimestamp(rs, "created_at")))
                .list();
    }
}
