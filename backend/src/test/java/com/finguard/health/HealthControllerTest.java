package com.finguard.health;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.CannotGetJdbcConnectionException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class HealthControllerTest {
    private final JdbcTemplate database = mock(JdbcTemplate.class);
    private final MlHealthClient ml = mock(MlHealthClient.class);
    private final MockMvc mvc = MockMvcBuilders.standaloneSetup(new HealthController(database, ml)).build();

    @BeforeEach
    void databaseReady() {
        when(database.queryForObject(anyString(), eq(Boolean.class))).thenReturn(true);
    }

    @Test
    void liveDoesNotCallDependencies() throws Exception {
        mvc.perform(get("/api/v1/health/live"))
            .andExpect(status().isOk())
            .andExpect(header().exists("X-Correlation-ID"))
            .andExpect(jsonPath("$.status").value("live"));
        verifyNoInteractions(database, ml);
    }

    @Test
    void readyReportsBothDependencies() throws Exception {
        when(ml.isAvailable("probe-1")).thenReturn(true);
        mvc.perform(get("/api/v1/health/ready").header("X-Correlation-ID", "probe-1"))
            .andExpect(status().isOk())
            .andExpect(header().string("X-Correlation-ID", "probe-1"))
            .andExpect(jsonPath("$.database").value("ready"))
            .andExpect(jsonPath("$.ml").value("ready"));
    }

    @Test
    void mlFailureKeepsDatabaseBackedApiReady() throws Exception {
        mvc.perform(get("/api/v1/health/ready"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.ml").value("unavailable"));
    }

    @Test
    void databaseFailureReturns503() throws Exception {
        when(database.queryForObject(anyString(), eq(Boolean.class)))
            .thenThrow(new CannotGetJdbcConnectionException("offline"));
        mvc.perform(get("/api/v1/health/ready"))
            .andExpect(status().isServiceUnavailable())
            .andExpect(jsonPath("$.database").value("unavailable"));
    }
}
