package com.finguard.simulator;

import com.finguard.common.ApiFailure;
import com.finguard.finance.LedgerAccounts;
import com.finguard.finance.Money;
import com.finguard.security.SessionPrincipal;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.random.RandomGenerator;

@Service
public class VirtualBank {
    private final JdbcTemplate db;
    private final LedgerAccounts owners;

    public VirtualBank(JdbcTemplate db, LedgerAccounts owners) {
        this.db = db;
        this.owners = owners;
    }

    public enum Kind { CREDIT, DEBIT, UPI, CARD, TRANSFER }
    public enum Scenario {
        NORMAL_DEPOSIT(Kind.CREDIT, 25, 151),
        NORMAL_PURCHASE(Kind.CARD, 3, 41),
        SUSPICIOUS_SPIKE(Kind.UPI, 5000, 12001),
        SUSPICIOUS_TRANSFER(Kind.TRANSFER, 2500, 6001);

        final Kind kind;
        final int minimum;
        final int maximum;

        BigDecimal generateAmount(RandomGenerator random) {
            return BigDecimal.valueOf(random.nextInt(minimum, maximum));
        }

        Scenario(Kind kind, int minimum, int maximum) {
            this.kind = kind;
            this.minimum = minimum;
            this.maximum = maximum;
        }
    }

    record NewAccount(@NotBlank @Size(max = 80) String name, @NotNull @Pattern(regexp = "[A-Z]{3}") String currency) {}
    record Payment(@NotNull UUID accountId, UUID destinationId, Kind kind, String amount, Scenario scenario) {}
    public record Account(UUID id, String name, String currency, String balance) {}
    public record Operation(UUID id, Kind kind, UUID sourceId, UUID destinationId, String currency,
                            String amount, Scenario scenario, String status, String reason, Instant createdAt) {}
    public record Snapshot(List<Account> accounts, List<Operation> transactions) {}
    public record Overview(List<Account> accounts, List<Operation> transactions, boolean hasMore, boolean consistent) {}

    @Transactional
    public Account create(SessionPrincipal user, NewAccount input) {
        owners.lockOwner(user);
        UUID id = UUID.randomUUID();
        String balance = Money.format(BigDecimal.ZERO, input.currency());
        db.update("INSERT INTO virtual_accounts (owner_id,id,name,currency) VALUES (?,?,?,?)",
            user.userId(), id, input.name().strip(), input.currency());
        return new Account(id, input.name().strip(), input.currency(), balance);
    }

    @Transactional
    public Operation post(SessionPrincipal user, UUID key, Payment input) {
        owners.lockOwner(user);
        UUID owner = user.userId();
        Scenario scenario = input.scenario();
        if ((scenario == null && (input.kind() == null || input.amount() == null))
                || (scenario != null && (input.kind() != null || input.amount() != null))) {
            throw invalid("Choose a payment with an amount or a generated scenario.");
        }
        Kind kind = scenario == null ? input.kind() : scenario.kind;
        UUID source = kind == Kind.CREDIT ? null : input.accountId();
        UUID destination = kind == Kind.CREDIT ? input.accountId() : input.destinationId();
        if ((kind == Kind.TRANSFER && (destination == null || destination.equals(source)))
                || (kind != Kind.TRANSFER && input.destinationId() != null)) {
            throw invalid("Transfers require a different destination account.");
        }

        Account account = ownedAccount(owner, input.accountId());
        String currency = account.currency();
        BigDecimal amount = scenario == null ? Money.parse(input.amount(), currency, true) : null;
        var existing = db.query("SELECT * FROM virtual_operations WHERE owner_id=? AND request_key=?",
            VirtualBank::operation, owner, key);
        if (!existing.isEmpty()) {
            Operation prior = existing.getFirst();
            if (prior.kind() == kind && java.util.Objects.equals(prior.sourceId(), source)
                    && java.util.Objects.equals(prior.destinationId(), destination) && prior.scenario() == scenario
                    && (amount == null || prior.amount().equals(Money.format(amount, currency)))) {
                return prior;
            }
            throw new ApiFailure(HttpStatus.CONFLICT, "IDEMPOTENCY_CONFLICT", "This key already identifies another simulation.");
        }
        if (kind == Kind.TRANSFER && !currency.equals(ownedAccount(owner, destination).currency())) {
            throw invalid("Transfer accounts must use the same currency.");
        }
        if (scenario != null) {
            amount = scenario.generateAmount(ThreadLocalRandom.current());
        }
        String status = source != null && amount.compareTo(new BigDecimal(account.balance())) > 0 ? "DECLINED" : "POSTED";
        return db.queryForObject("""
            INSERT INTO virtual_operations (owner_id,id,request_key,currency,kind,source_id,destination_id,amount,scenario,status)
            VALUES (?,?,?,?,?,?,?,?,?,?) RETURNING *
            """, VirtualBank::operation, owner, UUID.randomUUID(), key, currency, kind.name(), source, destination,
            amount, scenario == null ? null : scenario.name(), status);
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Overview overview(UUID owner, int page) {
        if (page < 0 || page > Integer.MAX_VALUE / 50) throw invalid("Choose a valid history page.");
        List<Account> accounts = accounts(owner);
        List<Operation> operations = db.query("""
            SELECT * FROM virtual_operations WHERE owner_id=? ORDER BY created_at DESC,id DESC LIMIT 51 OFFSET ?
            """, VirtualBank::operation, owner, page * 50);
        boolean hasMore = operations.size() > 50;
        boolean balanced = Boolean.TRUE.equals(db.queryForObject("""
            SELECT NOT EXISTS (
                SELECT o.id FROM virtual_operations o LEFT JOIN virtual_entries e
                  ON o.owner_id=e.owner_id AND o.id=e.operation_id
                WHERE o.owner_id=? GROUP BY o.id,o.status
                HAVING count(e.operation_id) <> CASE WHEN o.status='POSTED' THEN 2 ELSE 0 END
                    OR coalesce(sum(e.delta),0) <> 0
            )
            """, Boolean.class, owner));
        return new Overview(accounts, operations.subList(0, Math.min(50, operations.size())), hasMore,
            balanced && accounts.stream().noneMatch(account -> new BigDecimal(account.balance()).signum() < 0));
    }

    public Snapshot snapshot(UUID owner) {
        return new Snapshot(accounts(owner), db.query("""
            SELECT * FROM virtual_operations WHERE owner_id=? ORDER BY created_at DESC,id DESC
            """, VirtualBank::operation, owner));
    }

    private List<Account> accounts(UUID owner) {
        return db.query("""
            SELECT a.*, coalesce(b.balance,0) AS balance FROM virtual_accounts a LEFT JOIN (
                SELECT account_id,sum(delta) AS balance FROM virtual_entries WHERE owner_id=? GROUP BY account_id
            ) b ON a.id=b.account_id WHERE a.owner_id=? ORDER BY a.created_at,a.id
            """, VirtualBank::account, owner, owner);
    }

    private Account ownedAccount(UUID owner, UUID id) {
        return db.query("""
            SELECT a.*, (SELECT coalesce(sum(delta),0) FROM virtual_entries e
                WHERE e.owner_id=a.owner_id AND e.account_id=a.id) AS balance
            FROM virtual_accounts a WHERE a.owner_id=? AND a.id=?
            """, VirtualBank::account, owner, id).stream().findFirst().orElseThrow(() ->
                new ApiFailure(HttpStatus.NOT_FOUND, "RESOURCE_NOT_FOUND", "Virtual account not found."));
    }

    private static Account account(ResultSet row, int index) throws SQLException {
        String currency = row.getString("currency");
        return new Account(row.getObject("id", UUID.class), row.getString("name"), currency,
            Money.format(row.getBigDecimal("balance"), currency));
    }

    private static Operation operation(ResultSet row, int index) throws SQLException {
        String currency = row.getString("currency");
        String scenario = row.getString("scenario");
        String status = row.getString("status");
        return new Operation(row.getObject("id", UUID.class), Kind.valueOf(row.getString("kind")),
            row.getObject("source_id", UUID.class), row.getObject("destination_id", UUID.class),
            currency, Money.format(row.getBigDecimal("amount"), currency),
            scenario == null ? null : Scenario.valueOf(scenario), status,
            status.equals("DECLINED") ? "INSUFFICIENT_FUNDS" : null, row.getTimestamp("created_at").toInstant());
    }

    private static ApiFailure invalid(String detail) {
        return new ApiFailure(HttpStatus.BAD_REQUEST, "INVALID_REQUEST", detail);
    }
}
