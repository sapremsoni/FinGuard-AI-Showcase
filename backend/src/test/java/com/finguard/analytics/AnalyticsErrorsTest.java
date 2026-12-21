package com.finguard.analytics;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.finguard.security.SessionPrincipal;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.core.MethodParameter;
import org.springframework.transaction.CannotCreateTransactionException;
import org.springframework.web.bind.support.WebDataBinderFactory;
import org.springframework.web.context.request.NativeWebRequest;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.method.support.ModelAndViewContainer;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class AnalyticsErrorsTest {
    @Test
    void unavailableTransactionReturnsDependencyProblem() throws Exception {
        var user = new SessionPrincipal(UUID.randomUUID(), UUID.randomUUID());
        var service = mock(AnalyticsService.class);
        when(service.summary(eq(user.userId()), any(), any(), any()))
            .thenThrow(new CannotCreateTransactionException("Private database diagnostics"));
        var mvc = MockMvcBuilders.standaloneSetup(new AnalyticsController(service))
            .setControllerAdvice(new AnalyticsErrors())
            .setCustomArgumentResolvers(new HandlerMethodArgumentResolver() {
                @Override
                public boolean supportsParameter(MethodParameter parameter) {
                    return SessionPrincipal.class.equals(parameter.getParameterType());
                }

                @Override
                public Object resolveArgument(MethodParameter parameter, ModelAndViewContainer container,
                                              NativeWebRequest request, WebDataBinderFactory binderFactory) {
                    return user;
                }
            }).build();

        mvc.perform(get("/api/v1/analytics/summary")
                .param("from", "2024-01-01").param("to", "2024-12-31"))
            .andExpect(status().isServiceUnavailable())
            .andExpect(jsonPath("$.code").value("DEPENDENCY_UNAVAILABLE"))
            .andExpect(jsonPath("$.detail").value("Unable to load analytics. Try again."));
    }
}
