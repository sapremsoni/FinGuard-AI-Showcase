package com.finguard.planning;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.*;

import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import com.finguard.finance.DecimalStringDeserializer;
import com.finguard.finance.LedgerAccounts;
import com.finguard.finance.Money;
import com.finguard.security.SessionPrincipal;
import jakarta.validation.constraints.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import static com.finguard.planning.PlanValues.*;

@Service
public class Recurring {
    public enum Cadence {
        WEEKLY(6,8,52), MONTHLY(25,35,12), QUARTERLY(80,100,4), YEARLY(350,380,1);
        final int minimum, maximum, annual;
        Cadence(int minimum,int maximum,int annual) { this.minimum=minimum; this.maximum=maximum; this.annual=annual; }
        boolean fits(long gap) { return gap >= minimum && gap <= maximum; }
        LocalDate next(LocalDate date) {
            return switch (this) {
                case WEEKLY -> date.plusWeeks(1);
                case MONTHLY -> date.plusMonths(1);
                case QUARTERLY -> date.plusMonths(3);
                case YEARLY -> date.plusYears(1);
            };
        }
    }
    public enum State { CANDIDATE, CONFIRMED, DISMISSED }

    private final JdbcTemplate db;
    private final LedgerAccounts ledger;
    private final Clock clock;
    Recurring(JdbcTemplate db, LedgerAccounts ledger, Clock clock) {
        this.db=db; this.ledger=ledger; this.clock=clock;
    }

    LocalDate today() { return LocalDate.now(clock); }

    @Transactional(readOnly=true,isolation=org.springframework.transaction.annotation.Isolation.REPEATABLE_READ)
    public List<Subscription> list(UUID owner, State state) {
        return find(owner).stream().filter(row -> state == null || row.state() == state).toList();
    }

    @Transactional
    Subscription review(SessionPrincipal user, UUID id, long expected, Review input) {
        ledger.lockOwner(user);
        UUID owner=user.userId();
        var existing=find(owner).stream().filter(row -> row.id().equals(id)).findFirst().orElseThrow(PlanValues::missing);
        revision(existing.revision(),expected);
        if (input.state()==State.CANDIDATE) throw invalid("Choose confirmed or dismissed.");
        if (input.nextDue()!=null && (input.nextDue().getYear()<1 || input.nextDue().getYear()>9998)) {
            throw invalid("Choose a supported payment date.");
        }
        BigDecimal cost=amount(input.amount(),existing.currency());
        db.update("""
            INSERT INTO subscription_reviews(id,owner_id,merchant_key,currency,name,state,cadence,amount,last_seen,
                due_override,reminder_days,revision)
            VALUES (?,?,?,?,?,?,?,?,?,?,?,1)
            ON CONFLICT (id) DO UPDATE SET name=excluded.name,state=excluded.state,cadence=excluded.cadence,
                amount=excluded.amount,last_seen=excluded.last_seen,due_override=excluded.due_override,
                reminder_days=excluded.reminder_days,revision=subscription_reviews.revision+1
            WHERE subscription_reviews.owner_id=excluded.owner_id
            """,id,owner,existing.merchantKey(),existing.currency(),input.name().strip(),input.state().name(),
            input.cadence().name(),cost,existing.lastPayment(),input.nextDue(),input.reminderDays());
        return find(owner).stream().filter(row -> row.id().equals(id)).findFirst().orElseThrow(PlanValues::missing);
    }

    private List<Subscription> find(UUID owner) {
        LocalDate now=today();
        var series=payments(owner,now.minusMonths(38),now,null);
        var reviews=db.query("""
            SELECT * FROM subscription_reviews WHERE owner_id=?
            """,(rs,i) -> new Stored(rs.getObject("id",UUID.class),new Key(rs.getString("merchant_key"),rs.getString("currency")),
            rs.getString("name"),State.valueOf(rs.getString("state")),Cadence.valueOf(rs.getString("cadence")),
            rs.getBigDecimal("amount"),rs.getObject("last_seen",LocalDate.class),rs.getObject("due_override",LocalDate.class),
            rs.getInt("reminder_days"),rs.getLong("revision")),owner);
        var result=new ArrayList<Subscription>();
        for (var row:reviews) {
            var history=series.remove(row.key());
            if(history==null) history=List.of();
            LocalDate last=history.isEmpty() ? row.last() : history.getFirst().date();
            LocalDate override=row.override();
            if (override!=null && last.isAfter(row.last()) && !last.isBefore(override)) override=null;
            result.add(view(row.id(),row.key(),row.name(),row.state(),row.cadence(),row.amount(),last,override,row.reminder(),row.revision(),history,now));
        }
        for (var item:series.entrySet()) {
            var history=item.getValue();
            Cadence cadence=detect(history);
            if(cadence==null) continue;
            var latest=history.getFirst();
            var key=item.getKey();
            UUID id=UUID.nameUUIDFromBytes((owner+"\n"+key.currency()+"\n"+key.merchant()).getBytes(StandardCharsets.UTF_8));
            result.add(view(id,key,latest.merchant(),State.CANDIDATE,cadence,latest.amount(),latest.date(),null,3,0,history,now));
        }
        return result.stream().sorted(Comparator.comparing(Subscription::state).thenComparing(Subscription::nextPayment)
            .thenComparing(Subscription::id)).toList();
    }

    private Map<Key,List<Payment>> payments(UUID owner, LocalDate from, LocalDate to, String currency) {
        var payments=db.query("""
            SELECT * FROM (
              SELECT t.id,t.merchant,t.amount,t.posted_on,a.currency,lower(btrim(t.merchant)) AS merchant_key,
                     row_number() OVER (PARTITION BY lower(btrim(t.merchant)),a.currency ORDER BY t.posted_on DESC,t.id DESC) AS rank
                FROM transactions t JOIN financial_accounts a ON a.owner_id=t.owner_id AND a.id=t.account_id
               WHERE t.owner_id=? AND t.deleted_at IS NULL AND t.direction='EXPENSE'
                 AND t.posted_on BETWEEN ? AND ? AND a.currency = COALESCE(?, a.currency)
            ) recent WHERE rank<=8 ORDER BY merchant_key,currency,rank
            """,(rs,i) -> new Payment(rs.getObject("id",UUID.class),rs.getString("merchant"),rs.getBigDecimal("amount"),
            rs.getObject("posted_on",LocalDate.class),new Key(rs.getString("merchant_key"),rs.getString("currency"))),
            owner,from,to,currency);
        var series=new LinkedHashMap<Key,List<Payment>>();
        for (var item:payments) series.computeIfAbsent(item.key(),ignored -> new ArrayList<>()).add(item);
        return series;
    }

    public record Estimate(String name, String cadence, LocalDate lastPayment, LocalDate nextPayment,
                           String monthlyCost) {}

    /** Historical estimates use only postings available before the cutoff. */
    public List<Estimate> estimates(UUID owner, String currency, LocalDate cutoff) {
        var result = new ArrayList<Estimate>();
        for (var entry : payments(owner, cutoff.minusMonths(38), cutoff.minusDays(1), currency).values()) {
            Cadence cadence = detect(entry);
            if (cadence == null) continue;
            var latest = entry.getFirst();
            LocalDate due = cadence.next(latest.date());
            if (ChronoUnit.DAYS.between(due, cutoff) > cadence.maximum - cadence.minimum) continue;
            BigDecimal monthly = latest.amount().multiply(BigDecimal.valueOf(cadence.annual))
                .divide(BigDecimal.valueOf(12), Money.scale(currency), RoundingMode.HALF_UP);
            result.add(new Estimate(latest.merchant(), cadence.name(), latest.date(), due, monthly.toPlainString()));
        }
        return result.stream().sorted(Comparator.comparing(Estimate::nextPayment).thenComparing(Estimate::name))
            .limit(25).toList();
    }

    static Cadence detect(List<Payment> history) {
        if (history.size()<3) return null;
        var first=history.get(0);
        var second=history.get(1);
        var third=history.get(2);
        if(first.amount().compareTo(second.amount())!=0 || first.amount().compareTo(third.amount())!=0) return null;
        long newer=ChronoUnit.DAYS.between(second.date(),first.date());
        long older=ChronoUnit.DAYS.between(third.date(),second.date());
        for (var cadence:Cadence.values()) if(cadence.fits(newer) && cadence.fits(older)) return cadence;
        return null;
    }

    private static Subscription view(UUID id,Key key,String name,State state,Cadence cadence,BigDecimal amount,
            LocalDate last,LocalDate override,int reminders,long revision,List<Payment> history,LocalDate today) {
        LocalDate due=override==null ? cadence.next(last) : override;
        long days=ChronoUnit.DAYS.between(today,due);
        String reminder=state!=State.CONFIRMED ? "NONE" : days<0 ? "OVERDUE" : days<=reminders ? "UPCOMING" : "NONE";
        String currency=key.currency();
        BigDecimal annual=amount.multiply(BigDecimal.valueOf(cadence.annual));
        BigDecimal monthly=annual.divide(BigDecimal.valueOf(12),Money.scale(currency),RoundingMode.HALF_UP);
        return new Subscription(id,key.merchant(),currency,name,state,cadence,money(amount,currency),last,due,override,
            money(monthly,currency),money(annual,currency),reminders,reminder,revision,
            history.stream().map(p -> new Occurrence(p.id(),p.date(),money(p.amount(),currency))).toList());
    }
    record Key(String merchant,String currency) {}
    record Payment(UUID id,String merchant,BigDecimal amount,LocalDate date,Key key) {}
    public record Occurrence(UUID transactionId,LocalDate date,String amount) {}
    public record Subscription(UUID id,String merchantKey,String currency,String name,State state,Cadence cadence,String amount,
        LocalDate lastPayment,LocalDate nextPayment,LocalDate nextDueOverride,String monthlyCost,String annualCost,
        int reminderDays,String reminder,long revision,List<Occurrence> history) {}
    record Review(@NotBlank @Size(max=160) String name,@NotNull State state,@NotNull Cadence cadence,
        @NotBlank @Size(max=20) @JsonDeserialize(using=DecimalStringDeserializer.class) String amount,
        LocalDate nextDue,@NotNull @Min(0) @Max(30) Integer reminderDays) {}
    private record Stored(UUID id,Key key,String name,State state,Cadence cadence,BigDecimal amount,LocalDate last,
        LocalDate override,int reminder,long revision) {}
}
