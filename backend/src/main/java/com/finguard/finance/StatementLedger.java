package com.finguard.finance;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Locale;
import java.util.UUID;
import java.util.regex.Pattern;

import com.finguard.security.SessionPrincipal;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

@Service
public class StatementLedger {
    private static final Pattern FOOD = Pattern.compile("\\b(grocery|groceries|cafe|coffee|restaurant|supermarket)\\b");
    private static final Pattern TRANSPORT = Pattern.compile("\\b(uber|ola|metro|taxi|railway|transit)\\b");
    private static final Pattern SALARY = Pattern.compile("\\b(salary|payroll)\\b");

    private final LedgerAccounts accounts;
    private final LedgerTransactions transactions;
    private final JdbcTemplate db;

    StatementLedger(LedgerAccounts accounts, LedgerTransactions transactions, JdbcTemplate db) {
        this.accounts = accounts;
        this.transactions = transactions;
        this.db = db;
    }

    public void lock(SessionPrincipal principal) {
        accounts.lockOwner(principal);
    }

    public Target target(UUID owner, UUID accountId) {
        var account = accounts.account(owner, accountId);
        if (account.archived()) throw LedgerFailure.conflict("ACCOUNT_ARCHIVED", "Choose an active account.");
        return new Target(account.id(), account.currency(), account.openingDate());
    }

    public Prepared prepare(UUID owner, Target target, String date, String direction, String amount,
                            String merchant, String reference, String statedCurrency) {
        if (statedCurrency != null && !target.currency().equals(statedCurrency)) throw new InvalidRow("CURRENCY_MISMATCH");
        LocalDate postedOn;
        try {
            postedOn = LedgerAccounts.validDate(LocalDate.parse(date));
        } catch (java.time.DateTimeException | LedgerFailure | NullPointerException invalid) {
            throw new InvalidRow("INVALID_DATE");
        }
        if (postedOn.isBefore(target.openingDate())) throw new InvalidRow("BEFORE_ACCOUNT_OPENING");
        if (!"INCOME".equals(direction) && !"EXPENSE".equals(direction)) throw new InvalidRow("INVALID_AMOUNT");
        if (merchant == null || merchant.isBlank() || merchant.length() > 160) throw new InvalidRow("INVALID_DESCRIPTION");
        if (reference != null && reference.length() > 120) throw new InvalidRow("INVALID_REFERENCE");
        BigDecimal parsed;
        try {
            parsed = Money.parse(amount, target.currency(), true);
        } catch (LedgerFailure invalid) {
            throw new InvalidRow("INVALID_AMOUNT");
        }
        return new Prepared(postedOn, direction, parsed, merchant.strip(), reference,
            category(owner, direction, merchant));
    }

    public boolean matches(UUID owner, UUID account, Prepared row) {
        return Boolean.TRUE.equals(db.queryForObject("""
            SELECT EXISTS (SELECT 1 FROM transactions WHERE owner_id = ? AND account_id = ?
                AND posted_on = ? AND direction = ? AND amount = ? AND deleted_at IS NULL
                AND (lower(merchant) = lower(?) OR (source = 'STATEMENT' AND source_ref = ?)))
            """, Boolean.class, owner, account, row.postedOn(), row.direction(), row.amount(), row.merchant(),
            row.reference()));
    }

    public Posted append(UUID owner, UUID account, UUID importRow, Prepared row) {
        UUID category = row.categoryId();
        if (category != null && !Boolean.TRUE.equals(db.queryForObject("""
            SELECT EXISTS (SELECT 1 FROM transaction_categories
             WHERE owner_id = ? AND id = ? AND (scope = 'BOTH' OR scope = ?) AND archived_at IS NULL)
            """, Boolean.class, owner, category, row.direction()))) {
            category = null;
        }
        UUID id = transactions.insert(owner, account, category, row.postedOn(), row.direction(), row.amount(),
            row.merchant(), "STATEMENT", row.reference(), importRow).id();
        return new Posted(id, category);
    }

    private UUID category(UUID owner, String direction, String merchant) {
        String text = merchant.toLowerCase(Locale.ROOT);
        String label = null;
        if ("INCOME".equals(direction) && SALARY.matcher(text).find()) label = "Salary";
        if ("EXPENSE".equals(direction)) {
            if (FOOD.matcher(text).find()) label = "Food & groceries";
            else if (TRANSPORT.matcher(text).find()) label = "Transport";
        }
        if (label == null) return null;
        return db.queryForList("""
            SELECT id FROM transaction_categories
             WHERE owner_id = ? AND lower(name) = lower(?) AND (scope = 'BOTH' OR scope = ?)
               AND archived_at IS NULL
            """, UUID.class, owner, label, direction).stream().findFirst().orElse(null);
    }

    public record Posted(UUID id, UUID categoryId) {}
    public record Target(UUID id, String currency, LocalDate openingDate) {}
    public record Prepared(LocalDate postedOn, String direction, BigDecimal amount, String merchant,
                           String reference, UUID categoryId) {}
    public static final class InvalidRow extends RuntimeException {
        public final String code;
        InvalidRow(String code) { this.code = code; }
    }
}
