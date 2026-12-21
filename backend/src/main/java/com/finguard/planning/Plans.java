package com.finguard.planning;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import com.finguard.finance.DecimalStringDeserializer;
import com.finguard.finance.LedgerAccounts;
import com.finguard.security.SessionPrincipal;
import jakarta.validation.constraints.*;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import static com.finguard.planning.PlanValues.*;

@Service
public class Plans {
    private static final String BUDGET = """
        SELECT b.*, c.name AS category, spend.current, spend.prior
        FROM budgets b LEFT JOIN transaction_categories c ON c.owner_id=b.owner_id AND c.id=b.category_id
        CROSS JOIN LATERAL (
          SELECT coalesce(sum(t.amount) FILTER (WHERE t.posted_on >= b.month),0) AS current,
                 coalesce(sum(t.amount) FILTER (WHERE t.posted_on < b.month),0) AS prior
          FROM transactions t JOIN financial_accounts a ON a.owner_id=t.owner_id AND a.id=t.account_id
          WHERE t.owner_id=b.owner_id AND t.deleted_at IS NULL AND t.direction='EXPENSE'
            AND a.currency=b.currency AND (b.category_id IS NULL OR t.category_id=b.category_id)
            AND t.posted_on >= b.month - interval '1 month' AND t.posted_on < b.month + interval '1 month'
        ) spend WHERE b.owner_id=?
        """;
    private static final String CONTRIBUTIONS = """
        WITH allocations AS (
          SELECT c.id,c.goal_id,c.transaction_id,c.amount,t.merchant,t.posted_on,
                 CASE WHEN t.deleted_at IS NULL AND t.direction='INCOME' AND a.currency=g.currency
                      THEN greatest(0,least(c.amount,t.amount-coalesce(sum(c.amount)
                           FILTER (WHERE a.currency=g.currency) OVER (PARTITION BY t.id ORDER BY c.created_at,c.id
                           ROWS BETWEEN UNBOUNDED PRECEDING AND 1 PRECEDING),0))) ELSE 0 END AS effective
          FROM savings_contributions c
          JOIN savings_goals g ON g.owner_id=c.owner_id AND g.id=c.goal_id
          JOIN transactions t ON t.owner_id=c.owner_id AND t.id=c.transaction_id
          JOIN financial_accounts a ON a.owner_id=t.owner_id AND a.id=t.account_id
          WHERE c.owner_id=?
        )
        """;
    private final JdbcTemplate db;
    private final LedgerAccounts ledger;

    Plans(JdbcTemplate db, LedgerAccounts ledger) { this.db = db; this.ledger = ledger; }

    public List<Budget> budgets(UUID owner, String selected) {
        return selected == null
            ? db.query(BUDGET + " ORDER BY b.month DESC,b.currency,c.name NULLS FIRST", Plans::budget, owner)
            : db.query(BUDGET + " AND b.month=? ORDER BY b.currency,c.name NULLS FIRST", Plans::budget, owner, month(selected));
    }

    @Transactional
    Budget saveBudget(SessionPrincipal user, UUID id, long expected, BudgetInput input) {
        ledger.lockOwner(user);
        UUID owner = user.userId();
        if (id != null) revision(getBudget(owner, id).revision(), expected);
        if (input.categoryId() != null && db.queryForList("""
            SELECT id FROM transaction_categories WHERE owner_id=? AND id=? AND scope IN ('EXPENSE','BOTH')
            """, UUID.class, owner, input.categoryId()).isEmpty()) throw missing();
        LocalDate date = month(input.month());
        BigDecimal limit = amount(input.amount(), input.currency());
        UUID target = id == null ? UUID.randomUUID() : id;
        try {
            if (id == null) {
                db.update("INSERT INTO budgets(id,owner_id,month,currency,category_id,amount,threshold) VALUES (?,?,?,?,?,?,?)",
                    target, owner, date, input.currency(), input.categoryId(), limit, input.threshold());
            } else {
                db.update("""
                    UPDATE budgets SET month=?,currency=?,category_id=?,amount=?,threshold=?,revision=revision+1
                     WHERE owner_id=? AND id=?
                    """, date, input.currency(), input.categoryId(), limit, input.threshold(), owner, id);
            }
        } catch (DuplicateKeyException duplicate) {
            throw conflict("A budget already exists for this month, currency and category.");
        }
        return getBudget(owner, target);
    }

    @Transactional
    void deleteBudget(SessionPrincipal user, UUID id, long expected) {
        ledger.lockOwner(user);
        revision(getBudget(user.userId(), id).revision(), expected);
        db.update("DELETE FROM budgets WHERE owner_id=? AND id=?", user.userId(), id);
    }

    private Budget getBudget(UUID owner, UUID id) {
        return db.query(BUDGET + " AND b.id=?", Plans::budget, owner, id).stream().findFirst().orElseThrow(PlanValues::missing);
    }

    private static Budget budget(ResultSet rs, int row) throws SQLException {
        String currency = rs.getString("currency");
        BigDecimal limit = rs.getBigDecimal("amount");
        BigDecimal spent = rs.getBigDecimal("current");
        BigDecimal prior = rs.getBigDecimal("prior");
        int threshold = rs.getInt("threshold");
        String state = spent.compareTo(limit) > 0 ? "OVERSPENT"
            : spent.movePointRight(2).compareTo(limit.multiply(BigDecimal.valueOf(threshold))) >= 0 ? "THRESHOLD" : "ON_TRACK";
        return new Budget(rs.getObject("id",UUID.class), rs.getObject("month",LocalDate.class).toString().substring(0,7),
            currency, rs.getObject("category_id",UUID.class), rs.getString("category"), money(limit,currency),
            threshold, money(spent,currency), money(limit.subtract(spent),currency), percent(spent,limit), state,
            money(prior,currency), money(spent.subtract(prior),currency), rs.getLong("revision"));
    }

    public List<Goal> goals(UUID owner) { return goalQuery(owner, null); }

    @Transactional
    Goal saveGoal(SessionPrincipal user, UUID id, long expected, GoalInput input) {
        ledger.lockOwner(user);
        UUID owner = user.userId();
        if (input.targetOn().getYear() < 1 || input.targetOn().getYear() > 9999) throw invalid("Choose a supported date.");
        BigDecimal target = amount(input.target(), input.currency());
        UUID record = id == null ? UUID.randomUUID() : id;
        if (id == null) {
            db.update("INSERT INTO savings_goals(id,owner_id,name,currency,target,target_on) VALUES (?,?,?,?,?,?)",
                record, owner, input.name().strip(), input.currency(), target, input.targetOn());
        } else {
            Goal old = goal(owner,id);
            revision(old.revision(),expected);
            if (!old.currency().equals(input.currency())) throw invalid("A savings goal keeps its original currency.");
            db.update("""
                UPDATE savings_goals SET name=?,target=?,target_on=?,revision=revision+1 WHERE owner_id=? AND id=?
                """,input.name().strip(),target,input.targetOn(),owner,id);
        }
        return goal(owner,record);
    }

    @Transactional
    void deleteGoal(SessionPrincipal user, UUID id, long expected) {
        ledger.lockOwner(user);
        revision(goal(user.userId(),id).revision(),expected);
        db.update("DELETE FROM savings_goals WHERE owner_id=? AND id=?",user.userId(),id);
    }

    @Transactional
    Goal contribute(SessionPrincipal user, UUID goalId, long expected, ContributionInput input) {
        ledger.lockOwner(user);
        UUID owner = user.userId();
        Goal goal = goal(owner,goalId);
        revision(goal.revision(),expected);
        BigDecimal allocation = amount(input.amount(),goal.currency());
        var sources = db.query("""
            SELECT t.amount,a.currency,t.direction,t.deleted_at IS NOT NULL AS deleted
              FROM transactions t JOIN financial_accounts a ON a.id=t.account_id AND a.owner_id=t.owner_id
             WHERE t.owner_id=? AND t.id=?
            """, (rs,i) -> new Income(rs.getBigDecimal(1),rs.getString(2),rs.getString(3),rs.getBoolean(4)),
            owner,input.transactionId());
        Income source = sources.stream().findFirst().orElseThrow(PlanValues::missing);
        if (source.deleted() || !"INCOME".equals(source.direction()) || !goal.currency().equals(source.currency())) {
            throw invalid("Choose an active income transaction in the goal currency.");
        }
        BigDecimal allocated = db.queryForObject("""
            SELECT coalesce(sum(c.amount),0) FROM savings_contributions c
              JOIN savings_goals g ON g.owner_id=c.owner_id AND g.id=c.goal_id
             WHERE c.owner_id=? AND c.transaction_id=? AND g.currency=?
            """,BigDecimal.class,owner,input.transactionId(),goal.currency());
        if (allocated.add(allocation).compareTo(source.amount()) > 0) {
            throw conflict("This amount exceeds the unallocated income from that transaction.");
        }
        try {
            db.update("INSERT INTO savings_contributions(id,owner_id,goal_id,transaction_id,amount) VALUES (?,?,?,?,?)",
                UUID.randomUUID(),owner,goalId,input.transactionId(),allocation);
        } catch (DuplicateKeyException duplicate) {
            throw conflict("This transaction is already allocated to this goal.");
        }
        bumpGoal(owner,goalId);
        return goal(owner,goalId);
    }

    @Transactional
    void removeContribution(SessionPrincipal user, UUID goal, UUID id, long expected) {
        ledger.lockOwner(user);
        revision(goal(user.userId(),goal).revision(),expected);
        if (db.update("DELETE FROM savings_contributions WHERE owner_id=? AND goal_id=? AND id=?",user.userId(),goal,id)==0) {
            throw missing();
        }
        bumpGoal(user.userId(),goal);
    }

    List<Contribution> contributions(UUID owner, UUID goalId) {
        Goal found = goal(owner,goalId);
        return db.query(CONTRIBUTIONS + "SELECT * FROM allocations WHERE goal_id=? ORDER BY posted_on DESC,id",
            (rs,i) -> new Contribution(rs.getObject("id",UUID.class),rs.getObject("transaction_id",UUID.class),
                rs.getString("merchant"),rs.getObject("posted_on",LocalDate.class),
                money(rs.getBigDecimal("amount"),found.currency()),money(rs.getBigDecimal("effective"),found.currency())),
            owner,goalId);
    }

    private void bumpGoal(UUID owner, UUID id) {
        db.update("UPDATE savings_goals SET revision=revision+1 WHERE owner_id=? AND id=?",owner,id);
    }

    private Goal goal(UUID owner, UUID id) {
        return goalQuery(owner,id).stream().findFirst().orElseThrow(PlanValues::missing);
    }

    private List<Goal> goalQuery(UUID owner, UUID id) {
        String query = CONTRIBUTIONS + """
            SELECT g.*,coalesce(saved.total,0) AS saved
              FROM savings_goals g LEFT JOIN (SELECT goal_id,sum(effective) AS total FROM allocations GROUP BY goal_id) saved
              ON saved.goal_id=g.id WHERE g.owner_id=?
            """ + (id == null ? "" : " AND g.id=?") + " ORDER BY g.target_on,g.id";
        return db.query(query,(rs,i) -> {
            String currency = rs.getString("currency");
            BigDecimal target = rs.getBigDecimal("target");
            BigDecimal saved = rs.getBigDecimal("saved");
            return new Goal(rs.getObject("id",UUID.class),rs.getString("name"),currency,money(target,currency),
                rs.getObject("target_on",LocalDate.class),money(saved,currency),
                money(target.subtract(saved).max(BigDecimal.ZERO),currency),percent(saved,target),rs.getLong("revision"));
        }, id == null ? new Object[]{owner, owner} : new Object[]{owner, owner, id});
    }

    record BudgetInput(@NotBlank String month,@Pattern(regexp="[A-Z]{3}") @NotNull String currency,UUID categoryId,
                       @NotBlank @Size(max=20) @JsonDeserialize(using=DecimalStringDeserializer.class) String amount,
                       @NotNull @Min(1) @Max(100) Integer threshold) {}
    public record Budget(UUID id,String month,String currency,UUID categoryId,String category,String amount,int threshold,
                  String spent,String remaining,String utilization,String alert,String previousSpending,String spendingChange,long revision) {}
    record GoalInput(@NotBlank @Size(max=100) String name,@NotNull @Pattern(regexp="[A-Z]{3}") String currency,
                     @NotBlank @Size(max=20) @JsonDeserialize(using=DecimalStringDeserializer.class) String target,
                     @NotNull LocalDate targetOn) {}
    public record Goal(UUID id,String name,String currency,String target,LocalDate targetOn,String saved,String remaining,String progress,long revision) {}
    record ContributionInput(@NotNull UUID transactionId,
                             @NotBlank @Size(max=20) @JsonDeserialize(using=DecimalStringDeserializer.class) String amount) {}
    record Contribution(UUID id,UUID transactionId,String merchant,LocalDate postedOn,String amount,String effective) {}
    private record Income(BigDecimal amount,String currency,String direction,boolean deleted) {}
}
