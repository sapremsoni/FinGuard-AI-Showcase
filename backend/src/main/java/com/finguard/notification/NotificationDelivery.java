package com.finguard.notification;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class NotificationDelivery {
    private final JdbcTemplate db;

    NotificationDelivery(JdbcTemplate db) {
        this.db = db;
    }

    List<Long> pending() {
        return db.queryForList("""
            SELECT id FROM notification_outbox WHERE processed_at IS NULL AND available_at <= clock_timestamp()
            ORDER BY available_at,id LIMIT 30
            """, Long.class);
    }

    @Transactional
    public void deliver(long id) {
        // Account deletion takes the owner lock before it cascades to outbox rows.
        var owners = db.queryForList("""
            SELECT u.id FROM users u JOIN notification_outbox o ON o.owner_id=u.id
            WHERE o.id=? AND o.processed_at IS NULL FOR KEY SHARE OF u SKIP LOCKED
            """, UUID.class, id);
        if (owners.isEmpty()) return;
        var rows = db.query("""
            SELECT owner_id,kind,source_id,event_code,due_on FROM notification_outbox
            WHERE id=? AND processed_at IS NULL AND available_at <= clock_timestamp() FOR UPDATE SKIP LOCKED
            """, (row, index) -> new Event(row.getObject("owner_id", UUID.class), row.getString("kind"),
                row.getObject("source_id", UUID.class), row.getString("event_code"), row.getObject("due_on", LocalDate.class)), id);
        if (rows.isEmpty()) return;
        var event = rows.getFirst();
        boolean enabled = Boolean.TRUE.equals(db.queryForObject("""
            SELECT NOT EXISTS (SELECT 1 FROM notification_preferences WHERE owner_id=? AND kind=? AND NOT enabled)
            """, Boolean.class, event.owner(), event.kind()));
        if (enabled) {
            long sequence = db.queryForObject("""
                INSERT INTO notification_delivery_state(owner_id,last_sequence) VALUES (?,1)
                ON CONFLICT (owner_id) DO UPDATE SET last_sequence=notification_delivery_state.last_sequence+1
                RETURNING last_sequence
                """, Long.class, event.owner());
            db.update("""
                INSERT INTO notifications(owner_id,sequence,kind,source_id,event_code,due_on) VALUES (?,?,?,?,?,?)
                """, event.owner(), sequence, event.kind(), event.source(), event.code(), event.due());
        }
        db.update("UPDATE notification_outbox SET processed_at=clock_timestamp() WHERE id=?", id);
    }

    void retry(long id) {
        db.update("""
            UPDATE notification_outbox SET attempts=least(attempts+1,30),
                available_at=clock_timestamp()+make_interval(secs => least(60,1<<least(attempts,6)))
            WHERE id=? AND processed_at IS NULL
            """, id);
    }

    private record Event(UUID owner, String kind, UUID source, String code, LocalDate due) {}
}
