package com.finguard.analytics;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import com.finguard.common.ApiFailure;
import com.finguard.finance.Money;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import static com.finguard.analytics.AnalyticsModels.*;

@Service
@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
public class AnalyticsService {
    private static final int SPENDING_LIMIT = 8;

    private static final String LEDGER_JOIN = """
        FROM transactions t
        JOIN financial_accounts a ON a.owner_id = t.owner_id AND a.id = t.account_id
        """;
    private static final String CATEGORY_JOIN = """
        LEFT JOIN transaction_categories c ON c.owner_id = t.owner_id AND c.id = t.category_id
        """;
    private static final String LEDGER_FILTER = """
        WHERE t.owner_id = :owner AND t.deleted_at IS NULL AND a.currency = :currency
          AND (CAST(:account AS uuid) IS NULL OR t.account_id = :account)
        """;
    private static final String PERIOD = """
          AND t.posted_on >= :from AND t.posted_on < :to
        """;

    private final NamedParameterJdbcTemplate db;

    AnalyticsService(NamedParameterJdbcTemplate db) {
        this.db = db;
    }

    Dashboard dashboard(UUID owner, AnalyticsWindow window, UUID account, String currency) {
        Scope scope = scope(owner, window, account, currency);
        if (scope.currency() == null) {
            return new Dashboard(scope, null, List.of(), List.of(), List.of(), List.of(), List.of());
        }
        return new Dashboard(scope, summary(owner, scope), trends(owner, scope),
            breakdown(owner, scope, Grouping.CATEGORY), breakdown(owner, scope, Grouping.MERCHANT),
            balances(owner, scope), recent(owner, scope));
    }

    public SummaryResult summary(UUID owner, AnalyticsWindow window, UUID account, String currency) {
        Scope scope = scope(owner, window, account, currency);
        return scope.currency() == null ? new SummaryResult(scope, null, List.of())
            : new SummaryResult(scope, summary(owner, scope), balances(owner, scope));
    }

    TrendResult trends(UUID owner, AnalyticsWindow window, UUID account, String currency) {
        Scope scope = scope(owner, window, account, currency);
        return new TrendResult(scope, scope.currency() == null ? List.of() : trends(owner, scope));
    }

    BreakdownResult breakdown(UUID owner, AnalyticsWindow window, UUID account, String currency, Grouping group) {
        Scope scope = scope(owner, window, account, currency);
        return new BreakdownResult(scope, group, scope.currency() == null ? List.of() : breakdown(owner, scope, group));
    }

    public record CategoryChange(String label, String previous, String current, String change) {}
    public record CategoryComparison(String currency, List<CategoryChange> items) {}

    public CategoryComparison categoryChanges(UUID owner, AnalyticsWindow window, String currency) {
        Scope scope = scope(owner, window, null, currency);
        if (scope.currency() == null) return new CategoryComparison(null, List.of());
        var changes = db.query("""
            SELECT coalesce(c.name, 'Uncategorized') AS label,
                   coalesce(sum(t.amount) FILTER (WHERE t.posted_on < :from), 0) AS previous,
                   coalesce(sum(t.amount) FILTER (WHERE t.posted_on >= :from), 0) AS current
            """ + LEDGER_JOIN + CATEGORY_JOIN + LEDGER_FILTER + """
              AND t.direction = 'EXPENSE' AND t.posted_on >= :previous AND t.posted_on < :to
            GROUP BY c.id, c.name
            ORDER BY abs(coalesce(sum(t.amount) FILTER (WHERE t.posted_on >= :from), 0)
                - coalesce(sum(t.amount) FILTER (WHERE t.posted_on < :from), 0)) DESC, label, c.id
            LIMIT 25
            """, params(owner, scope), (row, index) -> {
                var previous = row.getBigDecimal("previous");
                var current = row.getBigDecimal("current");
                return new CategoryChange(row.getString("label"), money(previous, scope), money(current, scope),
                    money(current.subtract(previous), scope));
            });
        return new CategoryComparison(scope.currency(), changes);
    }

    public Scope scope(UUID owner, AnalyticsWindow window, UUID account, String requested) {
        var accounts = db.query("""
            SELECT id, name, currency, archived_at IS NOT NULL AS archived
            FROM financial_accounts WHERE owner_id = :owner ORDER BY lower(name), id
            """, new MapSqlParameterSource("owner", owner), (row, index) ->
                new AccountOption(row.getObject("id", UUID.class), row.getString("name"), row.getString("currency"),
                    row.getBoolean("archived")));
        if (account != null && accounts.stream().noneMatch(option -> option.id().equals(account))) {
            throw new ApiFailure(HttpStatus.NOT_FOUND, "RESOURCE_NOT_FOUND", "Financial account not found.");
        }
        List<String> currencies = accounts.stream().filter(option -> account == null || option.id().equals(account))
            .map(AccountOption::currency).distinct().sorted().toList();
        if (requested != null && !currencies.contains(requested)) {
            throw new ApiFailure(HttpStatus.BAD_REQUEST, "INVALID_ANALYTICS_CURRENCY",
                "Choose a currency available for the selected account filter.");
        }
        String currency = requested == null ? currencies.stream().findFirst().orElse(null) : requested;
        return new Scope(window, account, currency, currencies, accounts);
    }

    private Summary summary(UUID owner, Scope scope) {
        return db.queryForObject("""
            SELECT
                coalesce(sum(t.amount) FILTER (WHERE t.direction = 'INCOME' AND t.posted_on >= :from), 0) AS income,
                coalesce(sum(t.amount) FILTER (WHERE t.direction = 'EXPENSE' AND t.posted_on >= :from), 0) AS expenses,
                coalesce(sum(t.amount) FILTER (WHERE t.direction = 'EXPENSE' AND t.posted_on < :from), 0) AS previous,
                count(*) FILTER (WHERE t.posted_on >= :from) AS activity
            """ + LEDGER_JOIN + LEDGER_FILTER + " AND t.posted_on >= :previous AND t.posted_on < :to", params(owner, scope),
            (row, index) -> {
                BigDecimal income = row.getBigDecimal("income");
                BigDecimal expenses = row.getBigDecimal("expenses");
                BigDecimal previous = row.getBigDecimal("previous");
                BigDecimal net = income.subtract(expenses);
                BigDecimal change = expenses.subtract(previous);
                long count = row.getLong("activity");
                return new Summary(money(income, scope), money(expenses, scope), money(net, scope), count,
                    money(previous, scope), money(change, scope), AnalyticsMetrics.percentage(change, previous),
                    AnalyticsMetrics.percentage(net, income), AnalyticsMetrics.flowState(count, net));
            });
    }

    private List<Month> trends(UUID owner, Scope scope) {
        var data = db.query("""
            SELECT date_trunc('month', t.posted_on)::date AS month,
                   coalesce(sum(t.amount) FILTER (WHERE t.direction = 'INCOME'), 0) AS income,
                   coalesce(sum(t.amount) FILTER (WHERE t.direction = 'EXPENSE'), 0) AS expenses
            """ + LEDGER_JOIN + LEDGER_FILTER + PERIOD + " GROUP BY 1 ORDER BY 1", params(owner, scope),
            (row, index) -> new Month(YearMonth.from(row.getObject("month", LocalDate.class)).toString(),
                money(row.getBigDecimal("income"), scope), money(row.getBigDecimal("expenses"), scope)));
        var byMonth = new java.util.HashMap<String, Month>();
        for (Month month : data) byMonth.put(month.month(), month);
        var result = new ArrayList<Month>();
        var end = YearMonth.from(scope.period().to().minusDays(1));
        String zero = money(BigDecimal.ZERO, scope);
        for (var month = YearMonth.from(scope.period().from()); !month.isAfter(end); month = month.plusMonths(1)) {
            String key = month.toString();
            result.add(byMonth.getOrDefault(key, new Month(key, zero, zero)));
        }
        return result;
    }

    private List<Spending> breakdown(UUID owner, Scope scope, Grouping grouping) {
        // Expressions are selected from fixed SQL, never copied from a request.
        boolean category = grouping == Grouping.CATEGORY;
        String select = category
            ? "SELECT coalesce(c.id::text, 'uncategorized') AS id, coalesce(c.name, 'Uncategorized') AS label, sum(t.amount) AS amount "
            : "SELECT lower(btrim(t.merchant)) AS id, min(t.merchant) AS label, sum(t.amount) AS amount ";
        String groupBy = category ? " GROUP BY 1, 2" : " GROUP BY 1";
        var top = db.query("WITH included AS (" + select + LEDGER_JOIN + (category ? CATEGORY_JOIN : "") +
            LEDGER_FILTER + PERIOD + " AND t.direction = 'EXPENSE'" + groupBy + """
            )
            SELECT id, label, amount, sum(amount) OVER () AS total
            FROM included ORDER BY amount DESC, label, id LIMIT :limit
            """,
            params(owner, scope).addValue("limit", SPENDING_LIMIT),
            (row, index) -> new SpendRow(row.getString("id"), row.getString("label"), row.getBigDecimal("amount"),
                row.getBigDecimal("total")));
        if (top.isEmpty()) return List.of();
        var result = new ArrayList<Spending>();
        BigDecimal remaining = top.getFirst().total();
        for (var item : top) {
            result.add(new Spending("group:" + item.id(), item.label(), money(item.amount(), scope)));
            remaining = remaining.subtract(item.amount());
        }
        if (remaining.signum() > 0) {
            result.add(new Spending("other", grouping == Grouping.CATEGORY ? "Other categories" : "Other merchants",
                money(remaining, scope)));
        }
        return result;
    }

    private List<Balance> balances(UUID owner, Scope scope) {
        return db.query("""
            SELECT a.id, a.name, a.currency, a.archived_at IS NOT NULL AS archived,
                   a.opening_amount + coalesce(sum(CASE WHEN t.direction = 'INCOME' THEN t.amount ELSE -t.amount END), 0) AS balance
            FROM financial_accounts a
            LEFT JOIN transactions t ON t.owner_id = a.owner_id AND t.account_id = a.id
               AND t.deleted_at IS NULL AND t.posted_on < :to
            WHERE a.owner_id = :owner AND a.currency = :currency AND a.opening_date < :to
               AND (CAST(:account AS uuid) IS NULL OR a.id = :account)
            GROUP BY a.id ORDER BY lower(a.name), a.id
            """, params(owner, scope), (row, index) ->
                new Balance(row.getObject("id", UUID.class), row.getString("name"), row.getString("currency"),
                    row.getBoolean("archived"), money(row.getBigDecimal("balance"), scope)));
    }

    private List<Recent> recent(UUID owner, Scope scope) {
        return db.query("""
            SELECT t.id, t.posted_on, t.merchant, t.direction, t.amount, t.account_id,
                   a.name AS account_name, c.name AS category_name
            """ + LEDGER_JOIN + CATEGORY_JOIN + LEDGER_FILTER + PERIOD + " ORDER BY t.posted_on DESC, t.id DESC LIMIT 8", params(owner, scope),
            (row, index) -> recentRow(row, scope));
    }

    private static Recent recentRow(ResultSet row, Scope scope) throws SQLException {
        return new Recent(row.getObject("id", UUID.class), row.getObject("posted_on", LocalDate.class),
            row.getString("merchant"), row.getString("direction"), money(row.getBigDecimal("amount"), scope),
            row.getObject("account_id", UUID.class), row.getString("account_name"), row.getString("category_name"));
    }

    private static MapSqlParameterSource params(UUID owner, Scope scope) {
        return new MapSqlParameterSource("owner", owner).addValue("currency", scope.currency())
            .addValue("account", scope.accountId(), java.sql.Types.OTHER)
            .addValue("from", scope.period().from()).addValue("to", scope.period().to())
            .addValue("previous", scope.period().previousFrom());
    }

    private static String money(BigDecimal value, Scope scope) {
        return Money.format(value, scope.currency());
    }

    private record SpendRow(String id, String label, BigDecimal amount, BigDecimal total) {}
}
