package com.finguard.finance;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import com.finguard.security.SessionPrincipal;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import static com.finguard.finance.LedgerModels.*;

@Service
public class LedgerAccounts {
    private static final String ACCOUNTS = """
        SELECT a.id, a.name, a.currency, a.type, a.opening_amount, a.opening_date, a.revision,
               a.archived_at IS NOT NULL AS archived,
               sums.income, sums.expense, sums.transaction_count
          FROM financial_accounts a
          CROSS JOIN LATERAL (
              SELECT COALESCE(sum(amount) FILTER (WHERE direction = 'INCOME'), 0) AS income,
                     COALESCE(sum(amount) FILTER (WHERE direction = 'EXPENSE'), 0) AS expense,
                     count(*) AS transaction_count
                FROM transactions
               WHERE owner_id = a.owner_id AND account_id = a.id AND deleted_at IS NULL
          ) sums
         WHERE a.owner_id = ?
        """;
    private static final String CATEGORIES = """
        SELECT id, name, scope, revision, archived_at IS NOT NULL AS archived
          FROM transaction_categories WHERE owner_id = ?
        """;
    private final JdbcTemplate db;

    LedgerAccounts(JdbcTemplate db) {
        this.db = db;
    }

    public void seedCategories(UUID owner) {
        db.update("""
            INSERT INTO transaction_categories (id, owner_id, name, scope)
            SELECT gen_random_uuid(), ?, name, scope FROM finance_category_templates
            """, owner);
    }

    List<Account> accounts(UUID owner, boolean includeArchived) {
        return db.query(ACCOUNTS + """
             AND (? OR a.archived_at IS NULL) ORDER BY lower(a.name), a.id
            """, LedgerAccounts::accountRow, owner, includeArchived);
    }

    Account account(UUID owner, UUID id) {
        return db.query(ACCOUNTS + " AND a.id = ?", LedgerAccounts::accountRow, owner, id)
            .stream().findFirst().orElseThrow(LedgerFailure::missing);
    }

    @Transactional
    Account createAccount(SessionPrincipal principal, AccountCreate input) {
        lockOwner(principal);
        var opening = Money.parse(input.openingAmount(), input.currency(), false);
        UUID id = UUID.randomUUID();
        try {
            db.update("""
                INSERT INTO financial_accounts (id, owner_id, name, currency, type, opening_amount, opening_date)
                VALUES (?, ?, ?, ?, ?, ?, ?)
                """, id, principal.userId(), input.name().strip(), input.currency(), input.type().name(), opening,
                validDate(input.openingDate()));
        } catch (DuplicateKeyException duplicate) {
            throw duplicateName("account");
        }
        return account(principal.userId(), id);
    }

    @Transactional
    Account editAccount(SessionPrincipal principal, UUID id, long revision, AccountEdit input) {
        lockOwner(principal);
        Account previous = account(principal.userId(), id);
        checkRevision(previous.revision(), revision);
        if (previous.archived()) throw LedgerFailure.conflict("ACCOUNT_ARCHIVED", "Restore access by creating another account.");
        try {
            db.update("""
                UPDATE financial_accounts SET name = ?, type = ?, revision = revision + 1
                 WHERE owner_id = ? AND id = ?
                """, input.name().strip(), input.type().name(), principal.userId(), id);
        } catch (DuplicateKeyException duplicate) {
            throw duplicateName("account");
        }
        return account(principal.userId(), id);
    }

    @Transactional
    void archiveAccount(SessionPrincipal principal, UUID id, long revision) {
        lockOwner(principal);
        Account previous = account(principal.userId(), id);
        checkRevision(previous.revision(), revision);
        if (!previous.archived()) {
            db.update("""
                UPDATE financial_accounts SET archived_at = now(), revision = revision + 1 WHERE owner_id = ? AND id = ?
                """, principal.userId(), id);
        }
    }

    List<Category> categories(UUID owner, boolean includeArchived) {
        return db.query(CATEGORIES + """
             AND (? OR archived_at IS NULL) ORDER BY lower(name), id
            """, LedgerAccounts::categoryRow, owner, includeArchived);
    }

    Category category(UUID owner, UUID id) {
        return db.query(CATEGORIES + " AND id = ?", LedgerAccounts::categoryRow, owner, id)
            .stream().findFirst().orElseThrow(LedgerFailure::missing);
    }

    @Transactional
    Category createCategory(SessionPrincipal principal, CategoryInput input) {
        lockOwner(principal);
        UUID id = UUID.randomUUID();
        try {
            db.update("INSERT INTO transaction_categories (id, owner_id, name, scope) VALUES (?, ?, ?, ?)",
                id, principal.userId(), input.name().strip(), input.scope().name());
        } catch (DuplicateKeyException duplicate) {
            throw duplicateName("category");
        }
        return category(principal.userId(), id);
    }

    @Transactional
    Category editCategory(SessionPrincipal principal, UUID id, long revision, CategoryInput input) {
        lockOwner(principal);
        Category previous = category(principal.userId(), id);
        checkRevision(previous.revision(), revision);
        if (previous.archived()) throw LedgerFailure.conflict("CATEGORY_ARCHIVED", "Create an active category to use this name.");
        if (input.scope() != Scope.BOTH && input.scope() != previous.scope() &&
            Boolean.TRUE.equals(db.queryForObject("""
                SELECT EXISTS (SELECT 1 FROM transactions WHERE owner_id = ? AND category_id = ?
                 AND direction <> ? AND deleted_at IS NULL)
                """, Boolean.class, principal.userId(), id, input.scope().name()))) {
            throw LedgerFailure.conflict("CATEGORY_IN_USE", "Existing transactions use the other direction.");
        }
        try {
            db.update("""
                UPDATE transaction_categories SET name = ?, scope = ?, revision = revision + 1
                 WHERE owner_id = ? AND id = ?
                """, input.name().strip(), input.scope().name(), principal.userId(), id);
        } catch (DuplicateKeyException duplicate) {
            throw duplicateName("category");
        }
        return category(principal.userId(), id);
    }

    @Transactional
    void archiveCategory(SessionPrincipal principal, UUID id, long revision) {
        lockOwner(principal);
        Category previous = category(principal.userId(), id);
        checkRevision(previous.revision(), revision);
        if (!previous.archived()) {
            db.update("""
                UPDATE transaction_categories SET archived_at = now(), revision = revision + 1 WHERE owner_id = ? AND id = ?
                """, principal.userId(), id);
        }
    }

    public void lockOwner(SessionPrincipal principal) {
        var owner = db.queryForList("SELECT id FROM users WHERE id = ? FOR UPDATE", UUID.class, principal.userId());
        if (owner.isEmpty() || !Boolean.TRUE.equals(db.queryForObject("""
            SELECT EXISTS (SELECT 1 FROM sessions WHERE user_id = ? AND id = ?
                AND revoked_at IS NULL AND expires_at > now())
            """, Boolean.class, principal.userId(), principal.sessionId()))) {
            throw new LedgerFailure(HttpStatus.UNAUTHORIZED, "AUTH_REQUIRED", "Sign in to continue.");
        }
    }

    static void checkRevision(long current, long expected) {
        if (current != expected) throw LedgerFailure.stale();
    }

    static LocalDate validDate(LocalDate date) {
        if (date.getYear() < 1 || date.getYear() > 9999) throw LedgerFailure.invalid("Use a year from 0001 through 9999.");
        return date;
    }

    private static LedgerFailure duplicateName(String kind) {
        return LedgerFailure.conflict("DUPLICATE_NAME", "An active " + kind + " already uses this name.");
    }

    private static Account accountRow(ResultSet row, int index) throws SQLException {
        String currency = row.getString("currency");
        var opening = row.getBigDecimal("opening_amount");
        var income = row.getBigDecimal("income");
        var expense = row.getBigDecimal("expense");
        return new Account(row.getObject("id", UUID.class), row.getString("name"), currency,
            AccountType.valueOf(row.getString("type")), Money.format(opening, currency),
            row.getObject("opening_date", LocalDate.class), Money.format(opening.add(income).subtract(expense), currency),
            Money.format(income, currency), Money.format(expense, currency), row.getLong("transaction_count"),
            row.getLong("revision"), row.getBoolean("archived"));
    }

    private static Category categoryRow(ResultSet row, int index) throws SQLException {
        return new Category(row.getObject("id", UUID.class), row.getString("name"),
            Scope.valueOf(row.getString("scope")), row.getLong("revision"), row.getBoolean("archived"));
    }
}
