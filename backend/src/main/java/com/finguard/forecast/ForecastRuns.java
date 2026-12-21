package com.finguard.forecast;

import java.io.IOException;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Clock;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.JsonToken;
import com.fasterxml.jackson.databind.DeserializationContext;
import com.fasterxml.jackson.databind.JsonDeserializer;
import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.finguard.common.ApiFailure;
import com.finguard.finance.LedgerAccounts;
import com.finguard.finance.Money;
import com.finguard.planning.Recurring;
import com.finguard.security.SessionPrincipal;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ForecastRuns {
    public enum Target { MONTHLY, CATEGORY }
    record Input(Target target, UUID categoryId, String currency, LocalDate cutoff,
                 @JsonDeserialize(using = HorizonDeserializer.class) Integer horizon) {}

    static class HorizonDeserializer extends JsonDeserializer<Integer> {
        @Override
        public Integer deserialize(JsonParser parser, DeserializationContext context) throws IOException {
            if (!parser.hasToken(JsonToken.VALUE_NUMBER_INT)) {
                return context.reportInputMismatch(Integer.class, "Forecast horizon must be an integer");
            }
            return parser.getIntValue();
        }
    }
    record Actual(LocalDate month, String amount) {}
    public record Point(LocalDate month, String estimate, String lower, String upper, String model) {}
    public record Summary(UUID id, Target target, UUID categoryId, String categoryName, String currency,
                   LocalDate cutoff, int horizon, String status, OffsetDateTime createdAt) {}
    public record Detail(Summary run, JsonNode actuals, JsonNode recurring, String modelVersion,
                  List<Point> points, JsonNode evaluation) {}
    record History(List<Summary> items, boolean hasMore) {}

    private final JdbcTemplate db;
    private final ObjectMapper json;
    private final Clock clock;
    private final LedgerAccounts ledger;
    private final Recurring recurring;
    private final ForecastInference inference;

    ForecastRuns(JdbcTemplate db, ObjectMapper json, Clock clock, LedgerAccounts ledger, Recurring recurring,
                 ForecastInference inference) {
        this.db = db;
        this.json = json;
        this.clock = clock;
        this.ledger = ledger;
        this.recurring = recurring;
        this.inference = inference;
    }

    @Transactional
    Summary enqueue(SessionPrincipal principal, Input input) {
        if (input == null || input.target() == null || (input.target() == Target.CATEGORY) != (input.categoryId() != null)
                || input.currency() == null || !input.currency().matches("[A-Z]{3}")
                || input.cutoff() == null || input.cutoff().getDayOfMonth() != 1 || input.cutoff().getYear() < 1903
                || input.cutoff().isAfter(LocalDate.now(clock).withDayOfMonth(1))
                || input.horizon() == null || input.horizon() < 1 || input.horizon() > 3) {
            throw invalid("Choose a target, currency, completed-month cutoff and a horizon from one to three months.");
        }
        Money.scale(input.currency());
        // Ledger mutations already serialize on this owner row.
        ledger.lockOwner(principal);
        UUID owner = principal.userId();
        if (!Boolean.TRUE.equals(db.queryForObject("""
                SELECT EXISTS (SELECT 1 FROM financial_accounts WHERE owner_id=? AND currency=?)
                """, Boolean.class, owner, input.currency()))) throw invalid("Choose a currency from your accounts.");
        String categoryName = input.categoryId() == null ? null : db.query("""
            SELECT name FROM transaction_categories WHERE owner_id=? AND id=? AND scope != 'INCOME'
            """, (rs, row) -> rs.getString(1), owner, input.categoryId()).stream().findFirst()
            .orElseThrow(ForecastRuns::missing);
        UUID id = UUID.randomUUID();
        List<Actual> actuals = actuals(owner, input);
        var estimates = recurring.estimates(owner, input.currency(), input.cutoff());
        return db.query("""
            INSERT INTO forecasts (id,owner_id,target,category_id,category_name,currency,cutoff,horizon,status,actuals,recurring)
            VALUES (?,?,?,?,?,?,?,?,'queued',?::jsonb,?::jsonb)
            ON CONFLICT (owner_id) WHERE status='queued' DO NOTHING RETURNING *
            """, (rs, row) -> summary(rs), id, owner, input.target().name(), input.categoryId(), categoryName,
            input.currency(), input.cutoff(), input.horizon(), encode(actuals), encode(estimates))
            .stream().findFirst().orElseThrow(() -> new ApiFailure(HttpStatus.CONFLICT, "FORECAST_PENDING",
                "Wait for your pending forecast to finish."));
    }

    private List<Actual> actuals(UUID owner, Input input) {
        return db.query("""
            WITH monthly AS (
                SELECT date_trunc('month', t.posted_on::timestamp)::date AS month,
                       COALESCE(sum(t.amount) FILTER (WHERE t.direction='EXPENSE'
                           AND (?::uuid IS NULL OR t.category_id=?)),0) AS amount
                FROM transactions t
                JOIN financial_accounts a ON a.owner_id=t.owner_id AND a.id=t.account_id
                WHERE t.owner_id=? AND a.currency=? AND t.deleted_at IS NULL
                    AND t.posted_on >= ? AND t.posted_on < ?
                GROUP BY 1
            )
            SELECT series.month::date,COALESCE(monthly.amount,0) AS amount
            FROM generate_series((SELECT min(month) FROM monthly)::timestamp,
                 ?::date - INTERVAL '1 month', INTERVAL '1 month') AS series(month)
            LEFT JOIN monthly ON monthly.month=series.month::date
            ORDER BY series.month
            """, (rs, row) -> new Actual(rs.getObject(1, LocalDate.class), Money.format(rs.getBigDecimal(2), input.currency())),
            input.categoryId(), input.categoryId(), owner, input.currency(), input.cutoff().minusMonths(36),
            input.cutoff(), input.cutoff());
    }

    History list(UUID owner, int page) {
        if (page < 0 || page > Integer.MAX_VALUE / 25) throw invalid("Choose a valid forecast page.");
        var rows = db.query("""
            SELECT * FROM forecasts WHERE owner_id=? ORDER BY cutoff DESC,created_at DESC,id DESC LIMIT 26 OFFSET ?
            """, (rs, row) -> summary(rs), owner, page * 25);
        return new History(rows.size() > 25 ? rows.subList(0, 25) : rows, rows.size() > 25);
    }

    public java.util.Optional<Summary> latestMonthly(UUID owner, String currency, LocalDate from, LocalDate to) {
        return db.query("""
            SELECT * FROM forecasts WHERE owner_id=? AND target='MONTHLY' AND currency=?
              AND cutoff>=? AND cutoff<? ORDER BY cutoff DESC,created_at DESC,id DESC LIMIT 1
            """, (rs, row) -> summary(rs), owner, currency, from, to).stream().findFirst();
    }

    @Transactional(readOnly = true, isolation = org.springframework.transaction.annotation.Isolation.REPEATABLE_READ)
    public Detail detail(UUID owner, UUID id) {
        return db.query("SELECT * FROM forecasts WHERE owner_id=? AND id=?", (rs, row) -> {
            var run = summary(rs);
            var points = db.query("""
                SELECT p.* FROM forecast_points p JOIN forecasts f ON f.id=p.forecast_id
                WHERE f.owner_id=? AND f.id=? ORDER BY p.horizon
                """, (point, index) -> new Point(point.getObject("month", LocalDate.class),
                Money.format(point.getBigDecimal("estimate"), run.currency()),
                Money.format(point.getBigDecimal("lower_bound"), run.currency()),
                Money.format(point.getBigDecimal("upper_bound"), run.currency()), point.getString("model")), owner, id);
            return new Detail(run, decode(rs.getString("actuals")), decode(rs.getString("recurring")),
                rs.getString("model_version"), points, decode(rs.getString("evaluation")));
        }, owner, id).stream().findFirst().orElseThrow(ForecastRuns::missing);
    }

    @Transactional
    public void evaluateNext() {
        var jobs = db.query("""
            SELECT * FROM forecasts WHERE status='queued' ORDER BY created_at,id LIMIT 1 FOR UPDATE SKIP LOCKED
            """, (rs, row) -> new Job(summary(rs), decode(rs.getString("actuals"))));
        if (jobs.isEmpty()) return;
        var job = jobs.getFirst();
        var run = job.run();
        var amounts = new ArrayList<String>();
        job.actuals().forEach(actual -> amounts.add(actual.path("amount").asText()));
        var result = inference.request(run.cutoff(), amounts, run.horizon(), Money.scale(run.currency()));
        if (result.isEmpty()) {
            db.update("UPDATE forecasts SET status='unavailable' WHERE id=?", run.id());
            return;
        }
        var response = result.get();
        int horizon = 0;
        for (var point : response.path("points")) {
            db.update("""
                INSERT INTO forecast_points (forecast_id,horizon,month,model,estimate,lower_bound,upper_bound)
                VALUES (?,?,?,?,?::numeric,?::numeric,?::numeric)
                """, run.id(), ++horizon, LocalDate.parse(point.path("month").asText()), point.path("model").asText(),
                point.path("estimate").asText(), point.path("lower").asText(), point.path("upper").asText());
        }
        db.update("""
            UPDATE forecasts SET status=?, model_version=?, evaluation=?::jsonb WHERE id=?
            """, response.path("status").asText(), response.path("modelVersion").asText(),
            encode(response.path("evaluation")), run.id());
    }

    private record Job(Summary run, JsonNode actuals) {}

    private static Summary summary(ResultSet rs) throws SQLException {
        return new Summary(rs.getObject("id", UUID.class), Target.valueOf(rs.getString("target")),
            rs.getObject("category_id", UUID.class), rs.getString("category_name"), rs.getString("currency"),
            rs.getObject("cutoff", LocalDate.class), rs.getInt("horizon"), rs.getString("status"),
            rs.getObject("created_at", OffsetDateTime.class));
    }

    private String encode(Object value) {
        try {
            return json.writeValueAsString(value);
        } catch (JsonProcessingException failure) {
            throw new IllegalStateException("Could not encode forecast snapshot", failure);
        }
    }

    private JsonNode decode(String value) {
        if (value == null) return null;
        try {
            return json.readTree(value);
        } catch (JsonProcessingException failure) {
            throw new IllegalStateException("Could not decode forecast snapshot", failure);
        }
    }

    static ApiFailure invalid(String detail) {
        return new ApiFailure(HttpStatus.BAD_REQUEST, "INVALID_FORECAST", detail);
    }

    private static ApiFailure missing() {
        return new ApiFailure(HttpStatus.NOT_FOUND, "RESOURCE_NOT_FOUND", "Forecast or category not found.");
    }
}
