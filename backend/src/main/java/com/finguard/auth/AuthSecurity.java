package com.finguard.auth;

import java.io.IOException;
import java.time.Clock;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.finguard.common.ApiProblems;
import jakarta.servlet.DispatcherType;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.AnonymousAuthenticationFilter;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.security.web.util.matcher.AndRequestMatcher;
import org.springframework.security.web.util.matcher.DispatcherTypeRequestMatcher;
import org.springframework.web.filter.OncePerRequestFilter;

@Configuration
@EnableScheduling
class AuthSecurity {
    @Bean
    Clock clock() {
        return Clock.systemUTC();
    }

    @Bean
    PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder(12);
    }

    @Bean
    SecurityFilterChain security(HttpSecurity http, AuthTokens tokens, IdentityService identity,
                                 ObjectMapper json) throws Exception {
        return http
            // Only refresh and logout accept cookies as credentials. Those endpoints enforce
            // exact Origin and a double-submit CSRF token in AuthHttp.
            .csrf(csrf -> csrf.disable())
            .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .requestCache(cache -> cache.disable())
            .authorizeHttpRequests(requests -> requests
                // Only the servlet's completion dispatch bypasses the request rule.
                // The initial stream request and its delivery loop check the live session.
                .requestMatchers(new AndRequestMatcher(new DispatcherTypeRequestMatcher(DispatcherType.ASYNC),
                    PathPatternRequestMatcher.withDefaults().matcher(HttpMethod.GET, "/api/v1/notifications/stream")))
                    .permitAll()
                .requestMatchers(HttpMethod.GET, "/api/v1/health/live", "/api/v1/health/ready",
                    "/api/v1/openapi", "/api/v1/openapi.yaml").permitAll()
                .requestMatchers(HttpMethod.POST, "/api/v1/auth/register", "/api/v1/auth/login",
                    "/api/v1/auth/refresh", "/api/v1/auth/logout",
                    "/api/v1/auth/password-reset/request", "/api/v1/auth/password-reset/confirm").permitAll()
                .requestMatchers("/api/v1/admin/**").hasRole("ADMIN")
                .requestMatchers("/api/v1/**").authenticated()
                .anyRequest().denyAll())
            .exceptionHandling(errors -> errors
                .authenticationEntryPoint((request, response, exception) ->
                    writeProblem(json, request, response, HttpStatus.UNAUTHORIZED,
                        "AUTH_REQUIRED", "Sign in to continue."))
                .accessDeniedHandler((request, response, exception) ->
                    writeProblem(json, request, response, HttpStatus.FORBIDDEN,
                        "FORBIDDEN", "This account does not have access.")))
            .addFilterBefore(new AccessFilter(tokens, identity, json), AnonymousAuthenticationFilter.class)
            .build();
    }

    private static void writeProblem(ObjectMapper json, HttpServletRequest request, HttpServletResponse response,
                                     HttpStatus status, String code, String detail) throws IOException {
        response.setStatus(status.value());
        response.setContentType("application/problem+json");
        json.writeValue(response.getOutputStream(), ApiProblems.create(request, response, status, code, detail));
    }

    private static final class AccessFilter extends OncePerRequestFilter {
        private final AuthTokens tokens;
        private final IdentityService identity;
        private final ObjectMapper json;

        private AccessFilter(AuthTokens tokens, IdentityService identity, ObjectMapper json) {
            this.tokens = tokens;
            this.identity = identity;
            this.json = json;
        }

        @Override
        protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
            String authorization = request.getHeader("Authorization");
            if (authorization != null && authorization.startsWith("Bearer ") && authorization.length() <= 4096) {
                try {
                    var principal = tokens.verify(authorization.substring(7));
                    var roles = identity.activeRoles(principal);
                    if (!roles.isEmpty()) {
                        var authorities = roles.stream().map(role -> new SimpleGrantedAuthority("ROLE_" + role)).toList();
                        var context = SecurityContextHolder.createEmptyContext();
                        context.setAuthentication(UsernamePasswordAuthenticationToken.authenticated(
                            principal, null, authorities));
                        SecurityContextHolder.setContext(context);
                    }
                } catch (JwtException | IllegalArgumentException invalid) {
                    // Continue anonymously so the configured access policy produces the response.
                } catch (org.springframework.dao.DataAccessException unavailable) {
                    writeProblem(json, request, response, HttpStatus.SERVICE_UNAVAILABLE,
                        "DEPENDENCY_UNAVAILABLE", "Identity storage is unavailable.");
                    return;
                }
            }
            chain.doFilter(request, response);
        }
    }
}
