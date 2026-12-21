package com.finguard.analytics;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

public final class AnalyticsModels {
    private AnalyticsModels() {}

    enum Grouping { CATEGORY, MERCHANT }

    public record Scope(AnalyticsWindow period, UUID accountId, String currency, List<String> currencies,
                 List<AccountOption> availableAccounts) {}
    public record AccountOption(UUID id, String name, String currency, boolean archived) {}
    public record Summary(String income, String expenses, String netSavings, long transactionCount,
                   String previousExpenses, String expenseChange, String expenseChangePercent,
                   String savingsRate, String flowState) {}
    record Month(String month, String income, String expenses) {}
    record Spending(String key, String label, String amount) {}
    public record Balance(UUID accountId, String name, String currency, boolean archived, String balance) {}
    record Recent(UUID id, LocalDate postedOn, String merchant, String direction, String amount,
                  UUID accountId, String accountName, String categoryName) {}
    record Dashboard(Scope scope, Summary summary, List<Month> trends, List<Spending> categories,
                     List<Spending> merchants, List<Balance> balances, List<Recent> recent) {}
    public record SummaryResult(Scope scope, Summary summary, List<Balance> balances) {}
    record TrendResult(Scope scope, List<Month> items) {}
    record BreakdownResult(Scope scope, Grouping group, List<Spending> items) {}
}
