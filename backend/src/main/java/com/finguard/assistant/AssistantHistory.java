package com.finguard.assistant;

import java.nio.charset.StandardCharsets;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.DateTimeException;
import java.time.OffsetDateTime;
import java.util.Base64;
import java.util.List;
import java.util.UUID;
import java.util.function.Function;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.finguard.common.ApiFailure;
import org.springframework.dao.DataRetrievalFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import static com.finguard.assistant.AssistantModels.*;

@Service
class AssistantHistory {
    private final JdbcTemplate db;
    private final ObjectMapper json;

    AssistantHistory(JdbcTemplate db, ObjectMapper json) {
        this.db = db;
        this.json = json;
    }

    Conversation create(UUID owner, String title) {
        return db.queryForObject("""
            INSERT INTO assistant_conversations(owner_id,id,title) VALUES (?,?,?) RETURNING id,title,created_at
            """, (row, index) -> conversation(row), owner, UUID.randomUUID(), title.strip());
    }

    Page<Conversation> conversations(UUID owner, String cursor, int limit) {
        String scope = owner.toString();
        var anchor = anchor(cursor, scope);
        var items = db.query("""
            SELECT id,title,created_at FROM assistant_conversations WHERE owner_id=?
              AND (?::timestamptz IS NULL OR (created_at,id) < (?::timestamptz,?::uuid))
            ORDER BY created_at DESC,id DESC LIMIT ?
            """, (row, index) -> conversation(row), owner, anchor.time(), anchor.time(), anchor.id(), limit + 1);
        return page(items, limit, scope, Conversation::id, Conversation::createdAt);
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Page<Message> messages(UUID owner, UUID conversation, String cursor, int limit) {
        require(owner, conversation, false);
        String scope = owner + "/" + conversation;
        var anchor = anchor(cursor, scope);
        var items = db.query("""
            SELECT id,question,answer,created_at FROM assistant_messages WHERE owner_id=? AND conversation_id=?
              AND (?::timestamptz IS NULL OR (created_at,id) < (?::timestamptz,?::uuid))
            ORDER BY created_at DESC,id DESC LIMIT ?
            """, (row, index) -> message(row), owner, conversation, anchor.time(), anchor.time(), anchor.id(), limit + 1);
        return page(items, limit, scope, Message::id, Message::createdAt);
    }

    void require(UUID owner, UUID conversation, boolean lock) {
        var rows = db.query("""
            SELECT id FROM assistant_conversations WHERE owner_id=? AND id=?
            """ + (lock ? " FOR KEY SHARE" : ""), (row, index) -> row.getObject(1, UUID.class), owner, conversation);
        if (rows.isEmpty()) throw missing();
    }

    @Transactional
    public Message save(UUID owner, UUID conversation, String question, Answer answer) {
        require(owner, conversation, true);
        String encoded;
        try {
            encoded = json.writeValueAsString(answer);
        } catch (JsonProcessingException invalid) {
            throw new DataRetrievalFailureException("Unable to encode assistant answer.", invalid);
        }
        return db.queryForObject("""
            INSERT INTO assistant_messages(owner_id,conversation_id,id,question,answer)
            VALUES (?,?,?,?,?::jsonb) RETURNING id,question,answer,created_at
            """, (row, index) -> message(row), owner, conversation, UUID.randomUUID(), question.strip(), encoded);
    }

    void delete(UUID owner, UUID conversation) {
        if (db.update("DELETE FROM assistant_conversations WHERE owner_id=? AND id=?", owner, conversation) == 0) {
            throw missing();
        }
    }

    private static Conversation conversation(ResultSet data) throws SQLException {
        return new Conversation(data.getObject("id", UUID.class), data.getString("title"),
            data.getObject("created_at", OffsetDateTime.class));
    }

    private Message message(ResultSet data) throws SQLException {
        try {
            return new Message(data.getObject("id", UUID.class), data.getString("question"),
                json.readValue(data.getString("answer"), Answer.class), data.getObject("created_at", OffsetDateTime.class));
        } catch (JsonProcessingException invalid) {
            throw new DataRetrievalFailureException("Unable to read assistant answer.", invalid);
        }
    }

    private record Anchor(OffsetDateTime time, UUID id) {}

    private static Anchor anchor(String cursor, String scope) {
        if (cursor == null) return new Anchor(null, null);
        if (!cursor.matches("[A-Za-z0-9_-]{1,220}")) throw AssistantController.invalid("Invalid cursor.");
        try {
            String[] fields = new String(Base64.getUrlDecoder().decode(cursor), StandardCharsets.US_ASCII).split("\\|", -1);
            if (fields.length != 3 || !scope.equals(fields[0])) throw new IllegalArgumentException();
            var time = OffsetDateTime.parse(fields[1]);
            if (time.getYear() < 1 || time.getYear() > 9999) throw new IllegalArgumentException();
            return new Anchor(time, UUID.fromString(fields[2]));
        } catch (IllegalArgumentException | DateTimeException invalid) {
            throw AssistantController.invalid("Invalid cursor for this collection.");
        }
    }

    private static <T> Page<T> page(List<T> items, int limit, String scope, Function<T, UUID> id,
                                    Function<T, OffsetDateTime> time) {
        if (items.size() <= limit) return new Page<>(items, null);
        var last = items.get(limit - 1);
        String key = scope + "|" + time.apply(last) + "|" + id.apply(last);
        String next = Base64.getUrlEncoder().withoutPadding().encodeToString(key.getBytes(StandardCharsets.US_ASCII));
        return new Page<>(items.subList(0, limit), next);
    }

    private static ApiFailure missing() {
        return new ApiFailure(HttpStatus.NOT_FOUND, "RESOURCE_NOT_FOUND", "Conversation not found.");
    }
}
