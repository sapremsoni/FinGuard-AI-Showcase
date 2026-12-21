package com.finguard.assistant;

import java.time.Clock;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.Currency;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;

import com.finguard.analytics.AnalyticsService;
import com.finguard.analytics.AnalyticsWindow;
import com.finguard.forecast.ForecastRuns;
import com.finguard.fraud.FraudEvaluations;
import com.finguard.planning.Plans;
import com.finguard.planning.Recurring;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import static com.finguard.assistant.AssistantModels.*;

@Service
class AssistantFacts {
    private static final Map<Intent, Pattern> QUESTIONS = Map.of(
        Intent.SPENDING, Pattern.compile("spending|total spending|how much did i spend|show (my )?spending"),
        Intent.CATEGORY_CHANGES, Pattern.compile("category changes|show category changes|how (did|has) (my )?(category )?spending change(d)?"),
        Intent.BUDGETS, Pattern.compile("budgets|show (my )?budgets|how are my budgets doing"),
        Intent.SAVINGS, Pattern.compile("savings|savings goals|show (my )?savings( goals)?|how much did i save"),
        Intent.SUBSCRIPTIONS, Pattern.compile("subscriptions|show (my )?subscriptions|what subscriptions do i have"),
        Intent.FRAUD_ALERTS, Pattern.compile("(simulator )?fraud alerts|show (my |simulator )?fraud alerts"),
        Intent.FORECASTS, Pattern.compile("forecasts?|spending forecast|show (my )?forecasts?|what is my spending forecast")
    );

    private final AnalyticsService analytics;
    private final Plans plans;
    private final Recurring recurring;
    private final FraudEvaluations fraud;
    private final ForecastRuns forecasts;
    private final Clock clock;

    AssistantFacts(AnalyticsService analytics, Plans plans, Recurring recurring, FraudEvaluations fraud,
                   ForecastRuns forecasts, Clock clock) {
        this.analytics = analytics;
        this.plans = plans;
        this.recurring = recurring;
        this.fraud = fraud;
        this.forecasts = forecasts;
        this.clock = clock;
    }

    static Intent intent(String question) {
        String normalized = question.strip().toLowerCase(Locale.ROOT).replaceFirst("[?.!]$", "").strip();
        return QUESTIONS.entrySet().stream().filter(entry -> entry.getValue().matcher(normalized).matches())
            .map(Map.Entry::getKey).findFirst().orElse(null);
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Answer answer(UUID owner, Ask request) {
        var today = LocalDate.now(clock);
        if ((request.from() == null) != (request.to() == null)) {
            throw AssistantController.invalid("Provide both date bounds or leave both empty.");
        }
        var window = request.from() == null
            ? AnalyticsWindow.of(today.withDayOfMonth(1), today.withDayOfMonth(1).plusMonths(1))
            : AnalyticsWindow.of(request.from(), request.to());
        if (request.currency() != null) {
            try {
                Currency.getInstance(request.currency());
            } catch (IllegalArgumentException invalid) {
                throw AssistantController.invalid("Choose an ISO currency code.");
            }
        }
        var intent = intent(request.question());
        boolean simulatorQuestion = request.question().toLowerCase(Locale.ROOT).contains("simulator");
        var ledger = simulatorQuestion || request.ledger() == Ledger.SIMULATOR ? Ledger.SIMULATOR : Ledger.FINANCIAL;
        if (intent == null || (ledger == Ledger.SIMULATOR && intent != Intent.FRAUD_ALERTS)) {
            return new Answer(intent, Status.UNSUPPORTED,
                "Try spending, category changes, budgets, savings, subscriptions, fraud alerts or forecasts. Simulator questions support fraud alerts.",
                new Source("No data queried", ledger, request.currency(), window.from(), window.to(), null, null),
                List.of(), null);
        }
        String currency = request.currency();
        var scope = ledger == Ledger.FINANCIAL ? analytics.scope(owner, window, null, null) : null;
        if (currency == null && scope != null) currency = scope.currency();
        var source = new Source(sourceName(intent, ledger), ledger, currency, window.from(), window.to(), null, null);
        if (ledger == Ledger.SIMULATOR && currency == null) {
            return result(intent, source, "Select a currency to check simulator fraud alerts.", List.of());
        }
        if (currency == null) return result(intent, source, "Select a currency or add a financial account.", List.of());
        return switch (intent) {
            case SPENDING, SAVINGS -> {
                if (intent == Intent.SAVINGS && request.question().toLowerCase(Locale.ROOT).contains("goals")) {
                    var snapshot = new Source("Savings goals and effective contributions", ledger, currency,
                        null, null, null, today);
                    var goals = plans.goals(owner).stream().filter(goal -> source.currency().equals(goal.currency()))
                        .limit(25).map(goal -> new Fact(goal.name(), goal.saved() + " saved of " + goal.target()
                            + " (target " + goal.targetOn() + ")")).toList();
                    yield result(intent, snapshot, goals.isEmpty() ? "No savings goals in this currency."
                        : "Current savings goal progress, up to 25 goals.", goals);
                }
                var scoped = scope.currencies().contains(currency) ? analytics.summary(owner, window, null, currency) : null;
                var totals = scoped == null ? null : scoped.summary();
                var facts = totals == null || totals.transactionCount() == 0 ? List.<Fact>of()
                    : intent == Intent.SPENDING ? List.of(new Fact("Total spending", totals.expenses()),
                        new Fact("Previous spending", totals.previousExpenses()), new Fact("Spending change", totals.expenseChange()))
                    : List.of(new Fact("Income", totals.income()), new Fact("Expenses", totals.expenses()),
                              new Fact("Net savings", totals.netSavings()));
                var provenance = intent == Intent.SPENDING ? new Source(source.name(), ledger, source.currency(),
                    window.from(), window.to(), window.previousFrom(), null) : source;
                yield result(intent, provenance, facts.isEmpty() ? "No financial activity in this period."
                    : "Calculated from posted financial activity.", facts);
            }
            case CATEGORY_CHANGES -> {
                var comparison = new Source(source.name(), ledger, currency, window.from(), window.to(),
                    window.previousFrom(), null);
                var facts = scope.currencies().contains(currency)
                    ? analytics.categoryChanges(owner, window, currency).items().stream()
                        .map(item -> new Fact(item.label(), item.previous() + " → " + item.current()
                            + " (change " + item.change() + ")")).toList()
                    : List.<Fact>of();
                yield result(intent, comparison, facts.isEmpty() ? "No categorized spending in either period."
                    : "Largest changes against the preceding period of equal length, up to 25 categories.", facts);
            }
            case BUDGETS -> budgets(owner, source);
            case SUBSCRIPTIONS -> subscriptions(owner, source, today);
            case FRAUD_ALERTS -> {
                var counts = fraud.counts(owner, ledger == Ledger.SIMULATOR, window.from(), window.to(), currency);
                boolean assessed = counts.review() + counts.regular() > 0;
                var facts = List.of(new Fact("Review alerts", Long.toString(counts.review())),
                    new Fact("Regular assessments", Long.toString(counts.regular())),
                    new Fact("Unable to evaluate", Long.toString(counts.unable())),
                    new Fact("Pending", Long.toString(counts.pending())));
                yield new Answer(intent, assessed ? Status.ANSWERED : Status.INSUFFICIENT_DATA,
                    assessed ? "Current assessments for activity in this period." : "No completed risk classification in this period.",
                    source, facts, null);
            }
            case FORECASTS -> forecast(owner, source);
        };
    }

    private Answer budgets(UUID owner, Source source) {
        var month = YearMonth.from(source.from());
        var period = new Source(source.name(), source.ledger(), source.currency(), month.atDay(1),
            month.plusMonths(1).atDay(1), null, null);
        var facts = plans.budgets(owner, month.toString()).stream()
            .filter(item -> source.currency().equals(item.currency())).limit(25)
            .map(item -> new Fact(item.category() == null ? "Overall budget" : item.category(),
                item.spent() + " spent of " + item.amount() + " (" + item.remaining() + " remaining)")).toList();
        return result(Intent.BUDGETS, period, facts.isEmpty() ? "No budgets for this month and currency."
            : "Budget utilization for the month containing the start date, up to 25 budgets.", facts);
    }

    private Answer subscriptions(UUID owner, Source source, LocalDate today) {
        var snapshot = new Source(source.name(), source.ledger(), source.currency(), source.from(), source.to(), null, today);
        var facts = recurring.list(owner, Recurring.State.CONFIRMED).stream()
            .filter(item -> source.currency().equals(item.currency()) && item.nextPayment() != null
                && !item.nextPayment().isBefore(source.from()) && item.nextPayment().isBefore(source.to()))
            .limit(25).map(item -> new Fact(item.name(), item.monthlyCost() + " estimated per month, next "
                + item.nextPayment())).toList();
        return result(Intent.SUBSCRIPTIONS, snapshot, facts.isEmpty() ? "No confirmed subscriptions due in this period."
            : "Confirmed subscriptions with an estimated next payment in this period, up to 25 items.", facts);
    }

    private Answer forecast(UUID owner, Source source) {
        var latest = forecasts.latestMonthly(owner, source.currency(), source.from(), source.to());
        if (latest.isEmpty()) return result(Intent.FORECASTS, source, "No monthly forecast with a cutoff in this period.", List.of());
        var run = latest.get();
        var horizon = new Source(source.name(), source.ledger(), source.currency(), run.cutoff(),
            run.cutoff().plusMonths(run.horizon()), null, run.cutoff());
        if (!"complete".equals(run.status())) {
            return result(Intent.FORECASTS, horizon, "The latest monthly forecast is " + run.status().replace('_', ' ') + ".", List.of());
        }
        var facts = forecasts.detail(owner, run.id()).points().stream()
            .map(point -> new Fact(point.month().toString(), point.estimate() + " (80% range "
                + point.lower() + " to " + point.upper() + ")")).toList();
        return result(Intent.FORECASTS, horizon, "Stored monthly forecast estimates.", facts);
    }

    private static Answer result(Intent intent, Source source, String summary, List<Fact> facts) {
        return new Answer(intent, facts.isEmpty() ? Status.INSUFFICIENT_DATA : Status.ANSWERED, summary, source, facts, null);
    }

    private static String sourceName(Intent intent, Ledger ledger) {
        return switch (intent) {
            case SPENDING, CATEGORY_CHANGES, SAVINGS -> "Financial ledger analytics";
            case BUDGETS -> "Budget utilization and financial ledger";
            case SUBSCRIPTIONS -> "Confirmed recurring financial payments";
            case FRAUD_ALERTS -> ledger == Ledger.SIMULATOR ? "Simulator fraud assessments" : "Financial fraud assessments";
            case FORECASTS -> "Saved monthly forecast runs";
        };
    }
}
