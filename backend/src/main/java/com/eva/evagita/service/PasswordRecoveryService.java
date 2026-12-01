package com.eva.evagita.service;

import com.eva.evagita.repository.UserRepository;
import com.eva.evagita.security.LoginRateLimiter;
import com.eva.evagita.security.PasswordHashService;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

import java.security.SecureRandom;
import java.util.Base64;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;

import static com.eva.evagita.service.EmailVerificationRateLimiter.digest;

@Service
public class PasswordRecoveryService {

    private final UserRepository users;
    private final JdbcTemplate jdbc;
    private final PasswordHashService passwords;
    private final EmailOutbox mail;
    private final EmailVerificationRateLimiter rate;
    private final TransactionTemplate transaction;
    private final SecureRandom random = new SecureRandom();
    private final Semaphore admissions = new Semaphore(32);
    private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(PasswordRecoveryService.class);

    public PasswordRecoveryService(UserRepository users, JdbcTemplate jdbc, PasswordHashService passwords,
            EmailOutbox mail, EmailVerificationRateLimiter rate, PlatformTransactionManager manager) {
        this.users = users;
        this.jdbc = jdbc;
        this.passwords = passwords;
        this.mail = mail;
        this.rate = rate;
        this.transaction = new TransactionTemplate(manager);
    }

    public void request(String email, String ip) {
        rate.acquire("recovery-issue-ip:" + ip, 15);
        if (email == null || email.length() > 255) return;
        String normalized = LoginRateLimiter.normalizeEmail(email);
        rate.acquire("recovery-issue-email:" + digest(normalized), 3);
        if (!admissions.tryAcquire()) throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS);
        long started = System.nanoTime();
        // A bounded response floor reduces ordinary account-existence timing differences.
        // It is not a constant-time guarantee under database contention or overload.
        long floor = TimeUnit.MILLISECONDS.toNanos(250 + random.nextInt(51));
        try {
            mail.validateKey(); // Fail common configuration before checking account eligibility.
            if (isEmail(normalized)) issue(normalized);
        } catch (RuntimeException failure) {
            log.warn("Password recovery admission could not be completed");
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE);
        } finally {
            try {
                long remaining = floor - (System.nanoTime() - started);
                if (remaining > 0) TimeUnit.NANOSECONDS.sleep(remaining);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
            } finally {
                admissions.release();
            }
        }
    }

    private boolean isEmail(String email) {
        try {
            var address = new jakarta.mail.internet.InternetAddress(email, true);
            address.validate();
            return !address.isGroup() && address.getPersonal() == null && email.equals(address.getAddress());
        } catch (jakarta.mail.internet.AddressException invalidAddress) {
            return false;
        }
    }

    private void issue(String email) {
        byte[] entropy = new byte[32];
        random.nextBytes(entropy);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(entropy);
        String hash = digest(token);
        transaction.executeWithoutResult(status -> {
            var user = users.findByEmailForUpdate(email).orElse(null);
            if (user == null || !user.isEmailVerified()) return;
            jdbc.update("""
                    INSERT INTO password_recovery_tokens
                        (user_id, digest, target_email, token_version, expires_at)
                    VALUES (?, ?, ?, ?, CURRENT_TIMESTAMP + interval '30 minutes')
                    ON CONFLICT (user_id) DO UPDATE SET digest = EXCLUDED.digest,
                        target_email = EXCLUDED.target_email, token_version = EXCLUDED.token_version,
                        created_at = EXCLUDED.created_at, expires_at = EXCLUDED.expires_at
                    """, user.getId(), hash, user.getEmail(), user.getTokenVersion());
            mail.sendRecovery(user.getEmail(), token);
        });
    }

    @Transactional
    public void reset(String token, String password, String confirmation, String ip) {
        rate.acquire("recovery-reset-ip:" + ip, 25);
        if (token == null || !token.matches("[A-Za-z0-9_-]{43}")) throw invalid();
        if (password == null || password.isBlank() || !password.equals(confirmation)) throw invalid();
        String hash = digest(token);
        rate.acquire("recovery-reset-token:" + hash, 5);
        Long owner = jdbc.query("SELECT user_id FROM password_recovery_tokens WHERE digest = ?",
                (rs, row) -> rs.getLong(1), hash).stream().findFirst().orElseThrow(this::invalid);
        var user = users.findByIdForUpdate(owner).orElseThrow(this::invalid);
        if (!user.isEmailVerified()) throw invalid();
        int consumed = jdbc.update("""
                DELETE FROM password_recovery_tokens
                WHERE user_id = ? AND digest = ? AND target_email = ? AND token_version = ?
                    AND expires_at > clock_timestamp()
                """, owner, hash, user.getEmail(), user.getTokenVersion());
        if (consumed != 1) throw invalid();
        try {
            user.setPassword(passwords.encode(password));
        } catch (IllegalArgumentException unsupportedPassword) {
            throw invalid();
        }
        user.revokeTokens();
    }

    private ResponseStatusException invalid() {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST);
    }

}
