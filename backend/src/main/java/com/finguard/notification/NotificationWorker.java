package com.finguard.notification;

import java.time.Clock;
import java.time.LocalDate;
import java.util.UUID;

import com.finguard.planning.Recurring;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
class NotificationWorker {
    private static final Logger LOG = LoggerFactory.getLogger(NotificationWorker.class);
    private final NotificationDelivery delivery;
    private final JdbcTemplate db;
    private final Recurring recurring;
    private final Clock clock;
    private UUID afterOwner;

    NotificationWorker(NotificationDelivery delivery, JdbcTemplate db, Recurring recurring, Clock clock) {
        this.delivery = delivery;
        this.db = db;
        this.recurring = recurring;
        this.clock = clock;
    }

    @Scheduled(fixedDelay = 500)
    void deliver() {
        try {
            for (long id : delivery.pending()) {
                try {
                    delivery.deliver(id);
                } catch (DataAccessException retryable) {
                    delivery.retry(id);
                }
            }
        } catch (DataAccessException unavailable) {
            LOG.debug("Notification delivery storage unavailable");
        }
    }

    @Scheduled(fixedDelay = 3000)
    void recurringReminders() {
        try {
            var owners = db.queryForList("""
                SELECT DISTINCT owner_id FROM subscription_reviews
                WHERE state='CONFIRMED' AND (?::uuid IS NULL OR owner_id>?) ORDER BY owner_id LIMIT 20
                """, UUID.class, afterOwner, afterOwner);
            var today = LocalDate.now(clock);
            for (var owner : owners) {
                for (var subscription : recurring.list(owner, Recurring.State.CONFIRMED)) {
                    var due = subscription.nextPayment();
                    if ("NONE".equals(subscription.reminder()) || due.isBefore(today.minusDays(7))) continue;
                    db.update("""
                        INSERT INTO notification_outbox(owner_id,kind,event_key,source_id,event_code,due_on)
                        SELECT owner_id,'RECURRING',?,id,'PAYMENT_DUE',? FROM subscription_reviews
                        WHERE owner_id=? AND id=? AND state='CONFIRMED' AND revision=?
                        ON CONFLICT (owner_id,kind,event_key) DO NOTHING
                        """, subscription.id() + ":" + due, due, owner, subscription.id(), subscription.revision());
                }
                afterOwner = owner;
            }
            if (owners.size() < 20) afterOwner = null;
        } catch (DataAccessException unavailable) {
            LOG.debug("Recurring notification storage unavailable");
        }
    }
}
