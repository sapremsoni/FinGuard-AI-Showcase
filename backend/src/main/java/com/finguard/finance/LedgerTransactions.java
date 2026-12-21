package com.finguard.finance;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.finguard.security.SessionPrincipal;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import static com.finguard.finance.LedgerModels.*;

@Service
public class LedgerTransactions {
    private static final String SELECT = """
        SELECT t.*, a.name AS account_name, a.currency, c.name AS category_name
          FROM transactions t
          JOIN financial_accounts a ON a.owner_id = t.owner_id AND a.id = t.account_id
          LEFT JOIN transaction_categories c ON c.owner_id = t.owner_id AND c.id = t.category_id
        """;

    private final JdbcTemplate db;
    private final NamedParameterJdbcTemplate named;
    private final LedgerAccounts accounts;
    private final ObjectMapper json;

    LedgerTransactions(JdbcTemplate db, NamedParameterJdbcTemplate named, LedgerAccounts accounts, ObjectMapper json) {
        this.db = db;
        this.named = named;
        this.accounts = accounts;
        this.json = json;
    }

    @Transactional
    Transaction create(SessionPrincipal principal, String key, TransactionInput input) {
        if (key == null || !key.matches("[A-Za-z0-9._:-]{1,128}")) {
            throw LedgerFailure.invalid("Provide a valid Idempotency-Key for transaction creation.");
        }
        accounts.lockOwner(principal);
        UUID owner = principal.userId();
        TransactionInput normalized = normalize(input);
        String fingerprint = digest(serialize(normalized));
        var earlier = db.query("""
            SELECT payload_hash, response::text FROM transaction_create_requests
             WHERE owner_id = ? AND request_key = ?
            """, (row, index) -> new Replay(row.getString(1), row.getString(2)), owner, key);
        if (!earlier.isEmpty()) {
            Replay replay = earlier.getFirst();
            if (!fingerprint.equals(replay.hash())) {
                throw LedgerFailure.conflict("IDEMPOTENCY_CONFLICT", "This request key already belongs to another transaction payload.");
            }
            return deserialize(replay.response());
        }

        BigDecimal amount = validate(owner, normalized, null);
        rejectDuplicate(owner, normalized, amount, null);
        Transaction result = insert(owner, normalized.accountId(), normalized.categoryId(), normalized.postedOn(),
            normalized.direction().name(), amount, normalized.merchant(), "MANUAL", normalized.sourceRef(), null);
        String snapshot = serialize(result);
        db.update("""
            INSERT INTO transaction_create_requests (owner_id, request_key, payload_hash, response)
            VALUES (?, ?, ?, CAST(? AS jsonb))
            """, owner, key, fingerprint, snapshot);
        return result;
    }

    Transaction insert(UUID owner, UUID accountId, UUID categoryId, LocalDate postedOn, String direction,
                       BigDecimal amount, String merchant, String source, String reference, UUID importRowId) {
        UUID id = UUID.randomUUID();
        try {
            db.update("""
                INSERT INTO transactions (id, owner_id, account_id, category_id, posted_on, direction, amount,
                                          merchant, source, source_ref, import_row_id)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """, id, owner, accountId, categoryId, postedOn, direction, amount, merchant, source, reference, importRowId);
        } catch (DuplicateKeyException rejected) {
            throw sourceConflict();
        }
        Transaction result = get(owner, id);
        addRevision(owner, result, Action.CREATED, serialize(result));
        return result;
    }

    @Transactional
    Transaction update(SessionPrincipal principal, UUID id, long revision, TransactionInput input) {
        accounts.lockOwner(principal);
        UUID owner = principal.userId();
        Transaction previous = get(owner, id);
        LedgerAccounts.checkRevision(previous.revision(), revision);
        if (previous.deleted()) throw LedgerFailure.missing();
        TransactionInput normalized = normalize(input);
        BigDecimal amount = validate(owner, normalized, previous);
        if (changedDuplicateFields(previous, normalized, amount)) {
            rejectDuplicate(owner, normalized, amount, id);
        }
        try {
            db.update("""
                UPDATE transactions SET account_id = ?, category_id = ?, posted_on = ?, direction = ?, amount = ?,
                    merchant = ?, source_ref = ?, revision = revision + 1, updated_at = now()
                 WHERE owner_id = ? AND id = ?
                """, normalized.accountId(), normalized.categoryId(), normalized.postedOn(), normalized.direction().name(),
                amount, normalized.merchant(), normalized.sourceRef(), owner, id);
        } catch (DuplicateKeyException rejected) {
            throw sourceConflict();
        }
        Transaction result = get(owner, id);
        addRevision(owner, result, Action.UPDATED, serialize(result));
        return result;
    }

    @Transactional
    void delete(SessionPrincipal principal, UUID id, long revision) {
        accounts.lockOwner(principal);
        UUID owner = principal.userId();
        Transaction previous = get(owner, id);
        LedgerAccounts.checkRevision(previous.revision(), revision);
        if (!previous.deleted()) {
            db.update("""
                UPDATE transactions SET deleted_at = now(), updated_at = now(), revision = revision + 1
                 WHERE owner_id = ? AND id = ?
                """, owner, id);
            Transaction deleted = get(owner, id);
            addRevision(owner, deleted, Action.DELETED, serialize(deleted));
        }
    }

    Transaction get(UUID owner, UUID id) {
        return db.query(SELECT + " WHERE t.owner_id = ? AND t.id = ?", LedgerTransactions::transactionRow, owner, id)
            .stream().findFirst().orElseThrow(LedgerFailure::missing);
    }

    Page<Transaction> search(UUID owner, TransactionQuery query) {
        int limit = query.limit() == null ? 25 : query.limit();
        if (limit < 1 || limit > 100) throw LedgerFailure.invalid("Page size must be between 1 and 100.");
        if (query.from() != null) LedgerAccounts.validDate(query.from());
        if (query.to() != null) LedgerAccounts.validDate(query.to());
        if (query.from() != null && query.to() != null && !query.from().isBefore(query.to())) {
            throw LedgerFailure.invalid("The start date must precede the exclusive end date.");
        }
        if (query.accountId() != null) accounts.account(owner, query.accountId());
        if (query.categoryId() != null) accounts.category(owner, query.categoryId());
        var sort = TransactionCursor.Sort.from(query.sort());
        if (sort.usesAmount() && query.accountId() == null) {
            throw LedgerFailure.invalid("Select an account before sorting by amount.");
        }
        String search = query.search() == null ? "" : query.search().strip().toLowerCase(Locale.ROOT);
        if (search.length() > 120) throw LedgerFailure.invalid("Search must be 120 characters or fewer.");
        String scope = digest(serialize(new FilterScope(owner, query.accountId(), query.categoryId(), query.direction(),
            query.from(), query.to(), search, sort, query.includeDeleted())));

        var parameters = new MapSqlParameterSource("owner", owner).addValue("limit", limit + 1);
        var sql = new StringBuilder(SELECT + " WHERE t.owner_id = :owner");
        if (!query.includeDeleted()) sql.append(" AND t.deleted_at IS NULL");
        addFilter(sql, parameters, " AND t.account_id = :account", "account", query.accountId());
        addFilter(sql, parameters, " AND t.category_id = :category", "category", query.categoryId());
        addFilter(sql, parameters, " AND t.direction = :direction", "direction",
            query.direction() == null ? null : query.direction().name());
        addFilter(sql, parameters, " AND t.posted_on >= :from", "from", query.from());
        addFilter(sql, parameters, " AND t.posted_on < :to", "to", query.to());
        if (!search.isEmpty()) {
            sql.append(" AND strpos(lower(concat_ws(' ', t.merchant, a.name, c.name, t.source_ref)), :search) > 0");
            parameters.addValue("search", search);
        }
        if (query.cursor() != null) {
            var anchor = TransactionCursor.decode(query.cursor(), scope, sort);
            sql.append(" AND (t.").append(sort.column).append(", t.id) ").append(sort.comparison)
                .append(" (:anchor, :anchorId)");
            parameters.addValue("anchor", anchor.value()).addValue("anchorId", anchor.id());
        }
        sql.append(" ORDER BY t.").append(sort.column).append(" ").append(sort.order)
            .append(", t.id ").append(sort.order).append(" LIMIT :limit");
        var records = named.query(sql.toString(), parameters, LedgerTransactions::transactionRow);
        if (records.size() <= limit) return new Page<>(records, null);
        var page = records.subList(0, limit);
        return new Page<>(page, TransactionCursor.encode(scope, sort, page.getLast()));
    }

    List<History> history(UUID owner, UUID id, Long before, int limit) {
        if (limit < 1 || limit > 100 || (before != null && before <= 0)) {
            throw LedgerFailure.invalid("Choose a valid history page.");
        }
        get(owner, id);
        return db.query("""
            SELECT revision, action, occurred_at, snapshot::text FROM transaction_revisions
             WHERE owner_id = ? AND transaction_id = ? AND revision < ?
             ORDER BY revision DESC LIMIT ?
            """, (row, index) -> historyRow(row), owner, id, before == null ? Long.MAX_VALUE : before, limit);
    }

    public Export export(UUID owner) {
        var transactions = db.query(SELECT + " WHERE t.owner_id = ? ORDER BY t.posted_on DESC, t.id DESC",
            LedgerTransactions::transactionRow, owner);
        var history = db.query("""
            SELECT revision, action, occurred_at, snapshot::text FROM transaction_revisions
             WHERE owner_id = ? ORDER BY occurred_at DESC, transaction_id, revision DESC
            """, (row, index) -> historyRow(row), owner);
        return new Export(accounts.accounts(owner, true), accounts.categories(owner, true), transactions, history);
    }

    private BigDecimal validate(UUID owner, TransactionInput input, Transaction previous) {
        Account account = accounts.account(owner, input.accountId());
        if (account.archived() && (previous == null || !account.id().equals(previous.accountId()))) {
            throw LedgerFailure.conflict("ACCOUNT_ARCHIVED", "Choose an active account.");
        }
        if (LedgerAccounts.validDate(input.postedOn()).isBefore(account.openingDate())) {
            throw LedgerFailure.invalid("The posting date cannot precede the account opening date.");
        }
        if (input.categoryId() != null) {
            Category category = accounts.category(owner, input.categoryId());
            if (category.archived() && (previous == null || !category.id().equals(previous.categoryId()))) {
                throw LedgerFailure.conflict("CATEGORY_ARCHIVED", "Choose an active category.");
            }
            if (category.scope() != Scope.BOTH && !category.scope().name().equals(input.direction().name())) {
                throw LedgerFailure.invalid("Choose a category compatible with the transaction direction.");
            }
        }
        return Money.parse(input.amount(), account.currency(), true);
    }

    private void rejectDuplicate(UUID owner, TransactionInput value, BigDecimal amount, UUID skip) {
        if (!value.allowDuplicate() && Boolean.TRUE.equals(db.queryForObject("""
            SELECT EXISTS (SELECT 1 FROM transactions WHERE owner_id = ? AND account_id = ? AND posted_on = ?
                AND direction = ? AND amount = ? AND lower(merchant) = lower(?) AND deleted_at IS NULL
                AND (CAST(? AS uuid) IS NULL OR id <> ?))
            """, Boolean.class, owner, value.accountId(), value.postedOn(), value.direction().name(), amount,
            value.merchant(), skip, skip))) {
            throw LedgerFailure.conflict("POSSIBLE_DUPLICATE", "A matching transaction exists. Review it before saving a separate entry.");
        }
    }

    private static boolean changedDuplicateFields(Transaction old, TransactionInput next, BigDecimal amount) {
        return !old.accountId().equals(next.accountId()) || !old.postedOn().equals(next.postedOn()) ||
            old.direction() != next.direction() || !old.merchant().equalsIgnoreCase(next.merchant()) ||
            new BigDecimal(old.amount()).compareTo(amount) != 0;
    }

    private void addRevision(UUID owner, Transaction result, Action action, String snapshot) {
        db.update("""
            INSERT INTO transaction_revisions (owner_id, transaction_id, revision, action, snapshot)
            VALUES (?, ?, ?, ?, CAST(? AS jsonb))
            """, owner, result.id(), result.revision(), action.name(), snapshot);
    }

    private static TransactionInput normalize(TransactionInput value) {
        String sourceRef = value.sourceRef() == null ? null : value.sourceRef().strip();
        return new TransactionInput(value.accountId(), value.categoryId(), value.postedOn(), value.direction(),
            value.amount(), value.merchant().strip(), sourceRef == null || sourceRef.isEmpty() ? null : sourceRef,
            value.allowDuplicate());
    }

    private static void addFilter(StringBuilder sql, MapSqlParameterSource parameters, String condition,
                                  String name, Object value) {
        if (value != null) {
            sql.append(condition);
            parameters.addValue(name, value);
        }
    }

    private History historyRow(ResultSet row) throws SQLException {
        return new History(row.getLong("revision"), Action.valueOf(row.getString("action")),
            instant(row, "occurred_at"), deserialize(row.getString("snapshot")));
    }

    private static Transaction transactionRow(ResultSet row, int index) throws SQLException {
        String currency = row.getString("currency");
        return new Transaction(row.getObject("id", UUID.class), row.getObject("account_id", UUID.class),
            row.getString("account_name"), currency, row.getObject("category_id", UUID.class),
            row.getString("category_name"), row.getObject("posted_on", LocalDate.class),
            Direction.valueOf(row.getString("direction")), Money.format(row.getBigDecimal("amount"), currency),
            row.getString("merchant"), row.getString("source"), row.getString("source_ref"), row.getLong("revision"),
            instant(row, "created_at"), instant(row, "updated_at"), row.getObject("deleted_at") != null);
    }

    private static Instant instant(ResultSet row, String name) throws SQLException {
        return row.getObject(name, OffsetDateTime.class).toInstant();
    }

    private String serialize(Object value) {
        try {
            return json.writeValueAsString(value);
        } catch (JsonProcessingException invalid) {
            throw new IllegalStateException("Unable to serialize financial record", invalid);
        }
    }

    private Transaction deserialize(String value) {
        try {
            return json.readValue(value, Transaction.class);
        } catch (JsonProcessingException invalid) {
            throw new IllegalStateException("Unable to read stored transaction snapshot", invalid);
        }
    }

    private static String digest(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException unavailable) {
            throw new IllegalStateException("SHA-256 is unavailable", unavailable);
        }
    }

    private static LedgerFailure sourceConflict() {
        return LedgerFailure.conflict("SOURCE_REFERENCE_EXISTS", "This source reference already exists in the selected account.");
    }

    public record Export(List<Account> accounts, List<Category> categories, List<Transaction> transactions,
                         List<History> history) {}
    private record Replay(String hash, String response) {}
    private record FilterScope(UUID owner, UUID accountId, UUID categoryId, Direction direction, LocalDate from,
                               LocalDate to, String search, TransactionCursor.Sort sort, boolean includeDeleted) {}
}
