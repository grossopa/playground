package com.jack.publicform.repo;

import java.util.Optional;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import com.jack.publicform.model.AdminUser;

@Repository
public class AdminUserRepository {

    private final JdbcClient jdbc;

    public AdminUserRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public Optional<AdminUser> findByUsername(String username) {
        return jdbc.sql("SELECT * FROM admin_user WHERE username = :username")
                .param("username", username)
                .query((rs, n) -> new AdminUser(
                        rs.getString("id"),
                        rs.getString("username"),
                        rs.getString("password_hash"),
                        rs.getString("display_name"),
                        rs.getBoolean("enabled"),
                        FormRepository.readTimestamp(rs, "created_at")))
                .optional();
    }

    public void insert(AdminUser u) {
        jdbc.sql("""
                INSERT INTO admin_user (id, username, password_hash, display_name, enabled, created_at)
                VALUES (:id, :username, :passwordHash, :displayName, :enabled, :createdAt)
                """)
                .param("id", u.id())
                .param("username", u.username())
                .param("passwordHash", u.passwordHash())
                .param("displayName", u.displayName())
                .param("enabled", u.enabled())
                .param("createdAt", u.createdAt())
                .update();
    }

    public void updateCredentials(String id, String passwordHash, String displayName) {
        jdbc.sql("UPDATE admin_user SET password_hash = :passwordHash, display_name = :displayName WHERE id = :id")
                .param("passwordHash", passwordHash)
                .param("displayName", displayName)
                .param("id", id)
                .update();
    }

    public long count() {
        return jdbc.sql("SELECT COUNT(*) FROM admin_user").query(Long.class).single();
    }
}
