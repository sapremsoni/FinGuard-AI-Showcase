package com.finguard.notification;

import java.io.IOException;
import java.time.Clock;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import com.finguard.auth.IdentityService;
import com.finguard.common.ApiFailure;
import com.finguard.security.SessionPrincipal;
import jakarta.annotation.PreDestroy;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

@Component
class NotificationStream {
    static final int REPLAY_WINDOW = 250;
    private final NotificationInbox inbox;
    private final IdentityService identity;
    private final Clock clock;
    private final Map<UUID, Integer> perOwner = new HashMap<>();
    private final java.util.concurrent.ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();
    private int open;

    NotificationStream(NotificationInbox inbox, IdentityService identity, Clock clock) {
        this.inbox = inbox;
        this.identity = identity;
        this.clock = clock;
    }

    SseEmitter connect(SessionPrincipal user, Long cursor) {
        acquire(user.userId());
        var emitter = new SseEmitter(20_000L);
        var closed = new java.util.concurrent.atomic.AtomicBoolean();
        emitter.onCompletion(() -> closed.set(true));
        emitter.onTimeout(() -> closed.set(true));
        emitter.onError(error -> closed.set(true));
        executor.execute(() -> {
            try {
                if (active(user)) deliver(emitter, user, cursor, closed);
            } catch (IOException | IllegalStateException | DataAccessException disconnected) {
                // The client reconnects from its last acknowledged event.
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
            } finally {
                release(user.userId());
                emitter.complete();
            }
        });
        return emitter;
    }

    private void deliver(SseEmitter emitter, SessionPrincipal user, Long cursor,
                         java.util.concurrent.atomic.AtomicBoolean closed) throws IOException, InterruptedException {
        long head = inbox.head(user.userId());
        long last = cursor == null ? head : cursor;
        if (stale(last, head)) {
            emitter.send(SseEmitter.event().name("resync").data(Map.of("lastEventId", Long.toString(head))));
            return;
        }
        emitter.send(SseEmitter.event().comment("connected").reconnectTime(1000));
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(17);
        long heartbeat = System.nanoTime() + TimeUnit.SECONDS.toNanos(3);
        while (!closed.get() && System.nanoTime() < deadline && active(user)) {
            var rows = inbox.after(user.userId(), last);
            for (var item : rows) {
                emitter.send(SseEmitter.event().id(item.sequence()).name("notification").data(item));
                last = Long.parseLong(item.sequence());
            }
            if (System.nanoTime() >= heartbeat) {
                emitter.send(SseEmitter.event().comment("heartbeat"));
                heartbeat = System.nanoTime() + TimeUnit.SECONDS.toNanos(3);
            }
            if (rows.size() < 50) Thread.sleep(500);
        }
    }

    private boolean active(SessionPrincipal user) {
        return user.accessExpiresAt() != null && clock.instant().isBefore(user.accessExpiresAt())
            && !identity.activeRoles(user).isEmpty();
    }

    static boolean stale(long last, long head) {
        return last > head || head - last > REPLAY_WINDOW;
    }

    private synchronized void acquire(UUID owner) {
        if (open >= 32 || perOwner.getOrDefault(owner, 0) >= 3) {
            throw new ApiFailure(HttpStatus.TOO_MANY_REQUESTS, "RATE_LIMITED", "Too many open notification streams.");
        }
        open++;
        perOwner.merge(owner, 1, Integer::sum);
    }

    private synchronized void release(UUID owner) {
        open--;
        perOwner.computeIfPresent(owner, (id, count) -> count == 1 ? null : count - 1);
    }

    @PreDestroy
    void stop() {
        executor.shutdownNow();
    }
}
