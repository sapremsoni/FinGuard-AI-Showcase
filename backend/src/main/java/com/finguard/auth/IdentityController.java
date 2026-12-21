package com.finguard.auth;

import com.finguard.security.SessionPrincipal;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;


@RestController
@RequestMapping("/api/v1")
class IdentityController {
    private final IdentityService identity;
    private final AuthTokens tokens;
    private final AuthHttp http;
    private final AuthLimits limits;
    private final ResetMailer mailer;

    IdentityController(IdentityService identity, AuthTokens tokens, AuthHttp http, AuthLimits limits,
                       ResetMailer mailer) {
        this.identity = identity;
        this.tokens = tokens;
        this.http = http;
        this.limits = limits;
        this.mailer = mailer;
    }

    @PostMapping("/auth/register")
    ResponseEntity<IdentityService.Profile> register(@Valid @RequestBody Registration body, HttpServletRequest req) {
        http.requireOrigin(req);
        limits.check("register-ip", AuthHttp.clientAddress(req), 20, 900);
        var profile = identity.register(body.email(), body.displayName(), body.password());
        return ResponseEntity.status(HttpStatus.CREATED).body(profile);
    }

    @PostMapping("/auth/login")
    ResponseEntity<AuthTokens.Access> login(@Valid @RequestBody Login body, HttpServletRequest req) {
        http.requireOrigin(req);
        limits.check("login-ip", AuthHttp.clientAddress(req), 80, 60);
        limits.check("login-email", IdentityService.normalizeEmail(body.email()), 8, 60);
        return grant(identity.login(body.email(), body.password()), AuthTokens.randomToken());
    }

    @PostMapping("/auth/refresh")
    ResponseEntity<AuthTokens.Access> refresh(HttpServletRequest req) {
        http.requireCsrf(req);
        limits.check("refresh-ip", AuthHttp.clientAddress(req), 240, 60);
        String value = http.refreshCookie(req);
        if (!AuthHttp.validToken(value)) throw AuthFailure.invalidCredentials();
        var refreshed = identity.refresh(value);
        if (refreshed.isEmpty()) throw AuthFailure.invalidCredentials();
        return grant(refreshed.get(), req.getHeader("X-CSRF-Token"));
    }

    @PostMapping("/auth/logout")
    ResponseEntity<Void> logout(HttpServletRequest req) {
        http.requireCsrf(req);
        limits.check("logout-ip", AuthHttp.clientAddress(req), 120, 60);
        String value = http.refreshCookie(req);
        if (AuthHttp.validToken(value)) identity.logout(value);
        return cleared();
    }

    @PostMapping("/auth/password-reset/request")
    ResponseEntity<Void> requestReset(@Valid @RequestBody ResetRequest body, HttpServletRequest req) {
        http.requireOrigin(req);
        limits.check("reset-ip", AuthHttp.clientAddress(req), 20, 3600);
        // Give the same response whether this address exists or has used its reset quota.
        try {
            limits.check("reset-email", IdentityService.normalizeEmail(body.email()), 3, 3600);
            identity.requestReset(body.email()).ifPresent(mailer::deliver);
        } catch (AuthLimits.RateLimited ignored) {
            // The account-specific cooldown is intentionally private.
        }
        return ResponseEntity.accepted().build();
    }

    @PostMapping("/auth/password-reset/confirm")
    ResponseEntity<Void> confirmReset(@Valid @RequestBody ResetConfirmation body, HttpServletRequest req) {
        http.requireOrigin(req);
        limits.check("reset-confirm-ip", AuthHttp.clientAddress(req), 40, 3600);
        identity.confirmReset(body.token(), body.newPassword());
        return cleared();
    }

    @GetMapping("/users/me")
    ResponseEntity<IdentityService.Profile> profile(@AuthenticationPrincipal SessionPrincipal principal) {
        return profileResponse(identity.profile(principal.userId()));
    }

    @PatchMapping("/users/me")
    ResponseEntity<IdentityService.Profile> update(@AuthenticationPrincipal SessionPrincipal principal,
            @RequestHeader(name = HttpHeaders.IF_MATCH, required = false) String etag,
            @Valid @RequestBody ProfileUpdate body) {
        if (etag == null || !etag.matches("\"[0-9]{1,18}\"")) {
            throw new AuthFailure(HttpStatus.PRECONDITION_REQUIRED, "REVISION_REQUIRED", "Send the current profile ETag.");
        }
        long revision = Long.parseLong(etag.substring(1, etag.length() - 1));
        return profileResponse(identity.updateProfile(principal, body.displayName(), revision));
    }

    @GetMapping("/users/me/sessions")
    Map<String, List<IdentityService.SessionSummary>> sessions(@AuthenticationPrincipal SessionPrincipal principal) {
        return Map.of("items", identity.sessions(principal));
    }

    @DeleteMapping("/users/me/sessions/{id}")
    ResponseEntity<Void> revoke(@AuthenticationPrincipal SessionPrincipal principal, @PathVariable UUID id) {
        identity.revokeSession(principal, id);
        return id.equals(principal.sessionId()) ? cleared() : ResponseEntity.noContent().build();
    }

    @GetMapping("/users/me/export")
    ResponseEntity<IdentityService.Export> export(@AuthenticationPrincipal SessionPrincipal principal) {
        return ResponseEntity.ok()
            .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"finguard-export.json\"")
            .body(identity.export(principal));
    }

    @DeleteMapping("/users/me")
    ResponseEntity<Void> delete(@AuthenticationPrincipal SessionPrincipal principal,
            @Valid @RequestBody DeleteConfirmation body) {
        limits.check("delete-user", principal.userId().toString(), 5, 60);
        identity.delete(principal, body.password());
        return cleared();
    }

    @GetMapping("/admin/access")
    Map<String, String> adminAccess() {
        return Map.of("role", "ADMIN");
    }

    private static ResponseEntity<IdentityService.Profile> profileResponse(IdentityService.Profile profile) {
        return ResponseEntity.ok().eTag("\"" + profile.revision() + "\"").body(profile);
    }

    private ResponseEntity<AuthTokens.Access> grant(IdentityService.SessionGrant grant, String csrf) {
        var headers = new HttpHeaders();
        http.setCookies(headers, grant, csrf);
        return ResponseEntity.ok().headers(headers).body(tokens.issue(grant.principal().userId(),
            grant.principal().sessionId()));
    }

    private ResponseEntity<Void> cleared() {
        var headers = new HttpHeaders();
        http.clearCookies(headers);
        return ResponseEntity.noContent().headers(headers).build();
    }

    record Registration(@NotBlank @Email @Size(max = 254) String email,
                        @NotBlank @Size(max = 100) String displayName,
                        @NotBlank @Size(max = 72) String password) {}
    record Login(@NotBlank @Email @Size(max = 254) String email, @NotBlank @Size(max = 72) String password) {}
    record ResetRequest(@NotBlank @Email @Size(max = 254) String email) {}
    record ResetConfirmation(@NotBlank @Pattern(regexp = "[A-Za-z0-9_-]{43}") String token,
                             @NotBlank @Size(max = 72) String newPassword) {}
    record ProfileUpdate(@NotBlank @Size(max = 100) String displayName) {}
    record DeleteConfirmation(@NotBlank @Size(max = 72) String password) {}
}
