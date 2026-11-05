package com.example.ai_mail.repository;

import com.example.ai_mail.model.Email;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

/**
 * Persistence boundary for the emails table. Keeping SQL here prevents web
 * and integration code from depending directly on database details.
 */
@Repository
public class EmailRepository {
    private final JdbcTemplate jdbc;

    public EmailRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public List<Email> findAll() {
        return jdbc.query("""
                SELECT id, zoho_message_id, sender_email, subject, body, tone, summary, reply, created_at
                FROM emails ORDER BY created_at DESC
                """, this::mapRow);
    }

    public Optional<Email> findById(long id) {
        return jdbc.query("""
                SELECT id, zoho_message_id, sender_email, subject, body, tone, summary, reply, created_at
                FROM emails WHERE id = ?
                """, this::mapRow, id).stream().findFirst();
    }

    public void saveAnalysis(long id, String tone, String summary, String reply) {
        jdbc.update("UPDATE emails SET tone = ?, summary = ?, reply = ? WHERE id = ?",
                tone, summary, reply, id);
    }

    public void upsert(String messageId, String sender, String subject, String body) {
        // The unique Zoho message ID makes synchronization safe to repeat.
        jdbc.update("""
                INSERT INTO emails (zoho_message_id, sender_email, subject, body)
                VALUES (?, ?, ?, ?)
                ON DUPLICATE KEY UPDATE sender_email = VALUES(sender_email),
                    subject = VALUES(subject), body = VALUES(body)
                """, messageId, sender, subject, body);
    }

    private Email mapRow(java.sql.ResultSet row, int rowNumber) throws java.sql.SQLException {
        return new Email(
                row.getLong("id"),
                row.getString("zoho_message_id"),
                row.getString("sender_email"),
                row.getString("subject"),
                row.getString("body"),
                row.getString("tone"),
                row.getString("summary"),
                row.getString("reply"),
                row.getTimestamp("created_at").toLocalDateTime());
    }
}
