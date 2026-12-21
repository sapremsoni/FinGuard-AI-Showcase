package com.finguard.health;

import java.util.UUID;
import java.util.regex.Pattern;

import org.springframework.dao.DataAccessException;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/health")
public class HealthController {
    private static final String CORRELATION = "X-Correlation-ID";
    private static final Pattern ID_FORMAT = Pattern.compile("[A-Za-z0-9._-]{1,64}");

    private final JdbcTemplate database;
    private final MlHealthClient ml;

    HealthController(JdbcTemplate database, MlHealthClient ml) {
        this.database = database;
        this.ml = ml;
    }

    @GetMapping("/live")
    ResponseEntity<LiveStatus> live(@RequestHeader(value = CORRELATION, required = false) String requestId) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
            .header(CORRELATION, correlationId(requestId)).body(new LiveStatus("live"));
    }

    @GetMapping("/ready")
    ResponseEntity<Readiness> ready(@RequestHeader(value = CORRELATION, required = false) String requestId) {
        String correlationId = correlationId(requestId);
        var status = snapshot(correlationId);
        return ResponseEntity.status("ready".equals(status.database()) ? 200 : 503)
            .cacheControl(CacheControl.noStore()).header(CORRELATION, correlationId).body(status);
    }

    public Readiness snapshot(String correlationId) {
        boolean databaseReady = databaseReady();
        boolean mlReady = ml.isAvailable(correlationId);
        return new Readiness(
            databaseReady ? "ready" : "unavailable",
            databaseReady ? "ready" : "unavailable",
            mlReady ? "ready" : "unavailable"
        );
    }

    private boolean databaseReady() {
        try {
            return Boolean.TRUE.equals(database.queryForObject(
                "SELECT EXISTS (SELECT 1 FROM platform_schema_state WHERE id = 1)", Boolean.class));
        } catch (DataAccessException unavailable) {
            return false;
        }
    }

    private static String correlationId(String candidate) {
        return candidate != null && ID_FORMAT.matcher(candidate).matches()
            ? candidate : UUID.randomUUID().toString();
    }

    record LiveStatus(String status) {}
    public record Readiness(String status, String database, String ml) {}
}
