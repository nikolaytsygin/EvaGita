package com.eva.evagita.service;

import com.eva.evagita.model.User;
import com.eva.evagita.repository.UserRepository;
import com.eva.evagita.security.LoginRateLimiter;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.security.SecureRandom;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Base64;

@Service
public class EmailVerificationService {

    private final UserRepository users;
    private final JdbcTemplate jdbc;
    private final EmailOutbox mail;
    private final EmailVerificationRateLimiter rate;
    private final SecureRandom random = new SecureRandom();
    private final long ttl;

    public EmailVerificationService(UserRepository users, JdbcTemplate jdbc,
            EmailOutbox mail, EmailVerificationRateLimiter rate,
            @Value("${app.email-verification.ttl-seconds:1800}") long ttl) {
        if (ttl < 60 || ttl > 3600) {
            throw new IllegalArgumentException("Email verification TTL must be between 60 and 3600 seconds");
        }
        this.users = users;
        this.jdbc = jdbc;
        this.mail = mail;
        this.rate = rate;
        this.ttl = ttl;
    }

    @Transactional
    public void request(String username, boolean pending, String newEmail, String ip) {
        rate.acquire("issue-ip:" + ip, 20);
        User user = users.findByUsernameForUpdate(username)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED));
        if (newEmail != null) {
            String normalized = LoginRateLimiter.normalizeEmail(newEmail);
            if (normalized.equals(LoginRateLimiter.normalizeEmail(user.getEmail()))) {
                throw new ResponseStatusException(HttpStatus.CONFLICT);
            }
            user.setPendingEmail(normalized);
        }
        String target = pending ? user.getPendingEmail() : user.getEmail();
        if (target == null || (!pending && user.isEmailVerified())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT);
        }
        rate.acquire("account:" + user.getId(), 2);
        rate.acquire("address:" + EmailVerificationRateLimiter.digest(LoginRateLimiter.normalizeEmail(target)), 3);

        if (users.emailUsedByAnotherUser(target, user.getId())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT);
        }

        byte[] entropy = new byte[32];
        random.nextBytes(entropy);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(entropy);
        jdbc.update("""
                INSERT INTO email_verification_tokens (user_id, digest, target_email, changes_email, expires_at)
                VALUES (?, ?, ?, ?, ?)
                ON CONFLICT (user_id) DO UPDATE SET digest = EXCLUDED.digest,
                    target_email = EXCLUDED.target_email, changes_email = EXCLUDED.changes_email,
                    expires_at = EXCLUDED.expires_at
                """, user.getId(), EmailVerificationRateLimiter.digest(token), target,
                pending, OffsetDateTime.now(ZoneOffset.UTC).plusSeconds(ttl));
        // Only enqueue encrypted delivery material in this transaction; no network call.
        try {
            mail.send(target, token);
        } catch (RuntimeException failure) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE);
        }
    }

    @Transactional
    public void confirm(String token, String ip, String principal) {
        rate.acquire("confirm-ip:" + ip, 30);
        if (token == null || !token.matches("[A-Za-z0-9_-]{43}")) {
            throw invalidToken();
        }
        String digest = EmailVerificationRateLimiter.digest(token);
        Long owner = jdbc.query("SELECT user_id FROM email_verification_tokens WHERE digest = ?",
                (rs, i) -> rs.getLong(1), digest).stream().findFirst().orElseThrow(this::invalidToken);
        rate.acquire("confirm-account:" + owner, 10);
        User user = users.findByIdForUpdate(owner).orElseThrow(this::invalidToken);
        if (principal != null && !principal.equals(user.getUsername())) {
            throw invalidToken();
        }
        var record = jdbc.query("""
                SELECT target_email, changes_email FROM email_verification_tokens
                WHERE user_id = ? AND digest = ? AND expires_at > clock_timestamp()
                """, (rs, index) -> new Candidate(rs.getString(1), rs.getBoolean(2)), owner, digest)
                .stream().findFirst().orElseThrow(this::invalidToken);
        String expected = record.change() ? user.getPendingEmail() : user.getEmail();
        if (!record.email().equals(expected)) {
            throw invalidToken();
        }
        if (users.emailUsedByAnotherUser(record.email(), owner)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT);
        }
        if (record.change()) {
            user.setEmail(record.email());
            user.setPendingEmail(null);
            user.revokeTokens();
        }
        user.setEmailVerified(true);
        users.saveAndFlush(user);
        jdbc.update("DELETE FROM email_verification_tokens WHERE user_id = ? AND digest = ?", owner, digest);
    }

    private ResponseStatusException invalidToken() {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST);
    }

    private record Candidate(String email, boolean change) {}
}
