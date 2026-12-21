package com.finguard.notification;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

import com.finguard.common.ApiFailure;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
class NotificationInbox {
    enum Kind { FRAUD, BUDGET, IMPORT, RECURRING }
    record Item(UUID id, String sequence, Kind kind, String eventCode, UUID sourceId, LocalDate dueOn,
                OffsetDateTime createdAt, boolean read) {}
    record Page(List<Item> items, String nextCursor, long unreadCount, String lastEventId) {}
    record Preference(Kind kind, boolean enabled) {}

    private static final String COLUMNS = "id, sequence, kind, event_code, source_id, due_on, created_at, read_at";
    private final JdbcTemplate db;

    NotificationInbox(JdbcTemplate db) {
        this.db = db;
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Page list(UUID owner, boolean unread, Long before, int limit) {
        var items = db.query("SELECT " + COLUMNS + " " + """
            FROM notifications WHERE owner_id=? AND (NOT ? OR read_at IS NULL)
              AND (?::bigint IS NULL OR sequence < ?)
            ORDER BY sequence DESC LIMIT ?
            """, (row, index) -> item(row), owner, unread, before, before, limit + 1);
        String next = items.size() > limit ? items.get(limit - 1).sequence() : null;
        Long count = db.queryForObject("SELECT count(*) FROM notifications WHERE owner_id=? AND read_at IS NULL",
            Long.class, owner);
        return new Page(next == null ? items : items.subList(0, limit), next, count, Long.toString(head(owner)));
    }

    Item read(UUID owner, UUID id, boolean read) {
        return db.query("""
            UPDATE notifications SET read_at=CASE WHEN ? THEN coalesce(read_at,clock_timestamp()) ELSE NULL END
            WHERE owner_id=? AND id=? RETURNING
            """ + COLUMNS, (row, index) -> item(row), read, owner, id).stream().findFirst().orElseThrow(() ->
                new ApiFailure(HttpStatus.NOT_FOUND, "RESOURCE_NOT_FOUND", "Notification not found."));
    }

    List<Preference> preferences(UUID owner) {
        var disabled = db.queryForList("SELECT kind FROM notification_preferences WHERE owner_id=? AND NOT enabled",
            String.class, owner);
        return Arrays.stream(Kind.values()).map(kind -> new Preference(kind, !disabled.contains(kind.name()))).toList();
    }

    Preference preference(UUID owner, Kind kind, boolean enabled) {
        db.update("""
            INSERT INTO notification_preferences(owner_id,kind,enabled) VALUES (?,?,?)
            ON CONFLICT (owner_id,kind) DO UPDATE SET enabled=excluded.enabled
            """, owner, kind.name(), enabled);
        return new Preference(kind, enabled);
    }

    long head(UUID owner) {
        return db.queryForObject("""
            SELECT coalesce((SELECT last_sequence FROM notification_delivery_state WHERE owner_id=?),0)
            """, Long.class, owner);
    }

    List<Item> after(UUID owner, long cursor) {
        return db.query("SELECT " + COLUMNS + " " + """
            FROM notifications WHERE owner_id=? AND sequence>? ORDER BY sequence LIMIT 50
            """, (row, index) -> item(row), owner, cursor);
    }

    private static Item item(ResultSet row) throws SQLException {
        return new Item(row.getObject("id", UUID.class), Long.toString(row.getLong("sequence")), Kind.valueOf(row.getString("kind")), row.getString("event_code"),
            row.getObject("source_id", UUID.class), row.getObject("due_on", LocalDate.class),
            row.getObject("created_at", OffsetDateTime.class), row.getObject("read_at") != null);
    }
}
