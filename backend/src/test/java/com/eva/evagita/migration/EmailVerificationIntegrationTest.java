package com.eva.evagita.migration;

import com.eva.evagita.config.FlywayPostgresTestConfiguration;
import com.eva.evagita.model.User;
import com.eva.evagita.repository.UserRepository;
import com.eva.evagita.security.JwtService;
import com.eva.evagita.service.EmailVerificationMail;
import com.eva.evagita.service.EmailVerificationService;
import com.eva.evagita.service.AuthenticationService;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.RabbitMQContainer;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;

import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import java.util.UUID;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@SpringBootTest
@ActiveProfiles("migration-test")
class EmailVerificationIntegrationTest extends FlywayPostgresTestConfiguration {

    private static final RabbitMQContainer broker = new RabbitMQContainer("rabbitmq:4-management");

    @DynamicPropertySource
    static void verificationBroker(DynamicPropertyRegistry registry) {
        broker.start();
        registry.add("spring.rabbitmq.host", broker::getHost);
        registry.add("spring.rabbitmq.port", broker::getAmqpPort);
        registry.add("spring.rabbitmq.username", broker::getAdminUsername);
        registry.add("spring.rabbitmq.password", broker::getAdminPassword);
        registry.add("outbox.dispatch-enabled", () -> "false");
    }

    @Autowired EmailVerificationService verification;
    @Autowired com.eva.evagita.service.PasswordRecoveryService recovery;
    @Autowired PasswordEncoder passwordEncoder;
    @Autowired JwtService jwtService;
    @Autowired AuthenticationService authentication;
    @Autowired UserRepository users;
    @Autowired JdbcTemplate jdbc;
    @Autowired WebApplicationContext web;
    @MockitoBean com.eva.evagita.service.EmailOutbox mail;

    @Autowired private com.eva.evagita.security.SmartCaptchaProperties captchaProperties;
    @MockitoBean private com.eva.evagita.security.SmartCaptchaVerifier captchaVerifier;

    @Test
    void recoveryCaptchaGuardsAdmissionAndPreservesCsrf() throws Exception {
        var account = createAccount();
        account.setEmailVerified(true);
        users.saveAndFlush(account);
        var mvc = MockMvcBuilders.webAppContextSetup(web).apply(springSecurity()).build();
        long before = jdbc.queryForObject("SELECT count(*) FROM email_outbox", Long.class);
        boolean previous = captchaProperties.isRecoveryEnabled();
        captchaProperties.setRecoveryEnabled(true);
        String body = "{\"email\":\"" + account.getEmail() + "\",\"captchaToken\":\"fixture-token\"}";
        try {
            mvc.perform(post("/api/auth/forgot-password").contentType("application/json").content(body)).andExpect(status().isForbidden());
            mvc.perform(post("/api/auth/forgot-password").with(csrf()).contentType("application/json").content("{\"email\":\""+account.getEmail()+"\"}")).andExpect(status().is(428));
            when(captchaVerifier.verify(eq("fixture-token"), anyString())).thenReturn(com.eva.evagita.security.SmartCaptchaVerificationStatus.REJECTED);
            mvc.perform(post("/api/auth/forgot-password").with(csrf()).contentType("application/json").content(body)).andExpect(status().isBadRequest());
            when(captchaVerifier.verify(eq("fixture-token"), anyString())).thenReturn(com.eva.evagita.security.SmartCaptchaVerificationStatus.UNAVAILABLE);
            mvc.perform(post("/api/auth/forgot-password").with(csrf()).contentType("application/json").content(body)).andExpect(status().isServiceUnavailable());
            assertThat(jdbc.queryForObject("SELECT count(*) FROM email_outbox", Long.class)).isEqualTo(before);
            verify(mail, never()).sendRecovery(anyString(), anyString());
            assertThat(jdbc.queryForObject("SELECT count(*) FROM password_recovery_tokens WHERE user_id = ?", Long.class, account.getId())).isZero();
            when(captchaVerifier.verify(eq("fixture-token"), anyString())).thenReturn(com.eva.evagita.security.SmartCaptchaVerificationStatus.VERIFIED);
            mvc.perform(post("/api/auth/forgot-password").with(csrf()).contentType("application/json").content(body)).andExpect(status().isAccepted());
            verify(mail).sendRecovery(eq(account.getEmail()), anyString());
            assertThat(jdbc.queryForObject("SELECT count(*) FROM password_recovery_tokens WHERE user_id = ?", Long.class, account.getId())).isEqualTo(1L);
        } finally {
            captchaProperties.setRecoveryEnabled(previous);
        }
    }

    @Test
    void unverifiedUserCanLogInAndVerifyOnlyOnce() {
        User user = createAccount();
        assertThat(authentication.authenticate(user.getEmail(), "synthetic password")).isPresent();
        verification.request(user.getUsername(), false, null, user.getUsername());
        String token = lastToken(user.getEmail(), 1);

        String stored = jdbc.queryForObject(
                "SELECT digest FROM email_verification_tokens WHERE user_id = ?", String.class, user.getId());
        assertThat(stored).matches("[0-9a-f]{64}").isNotEqualTo(token);
        assertThat(current(user).isEmailVerified()).isFalse();
        assertThatThrownBy(() -> verification.confirm(token, "other", "other-user"))
                .isInstanceOf(ResponseStatusException.class);
        verification.confirm(token, "valid", null);
        assertThat(current(user).isEmailVerified()).isTrue();
        assertThat(current(user).getTokenVersion()).isEqualTo(user.getTokenVersion());
        assertThatThrownBy(() -> verification.confirm(token, "replay", null))
                .isInstanceOf(ResponseStatusException.class);
    }

    @Test
    void changingPendingAddressReplacesOldTokenAndPromotesNewAddress() throws Exception {
        User user = createAccount();
        verification.request(user.getUsername(), true, address(), user.getUsername());
        ArgumentCaptor<String> token = ArgumentCaptor.forClass(String.class);
        verify(mail).send(anyString(), token.capture());
        String old = token.getValue();

        String target = address();
        verification.request(user.getUsername(), true, target.toUpperCase(java.util.Locale.ROOT),
                user.getUsername());
        String latest = lastToken(target, 1);
        assertThat(current(user).getEmail()).isEqualTo(user.getEmail());
        assertThat(current(user).getPendingEmail()).isEqualTo(target);
        assertThatThrownBy(() -> verification.confirm(old, "old", null))
                .isInstanceOf(ResponseStatusException.class);
        var mvc = MockMvcBuilders.webAppContextSetup(web).apply(springSecurity()).build();
        String originalJwt = "Bearer " + jwtService.generateToken(current(user));
        mvc.perform(get("/api/auth/me").header("Authorization", originalJwt)).andExpect(status().isOk());
        verification.confirm(latest, "latest", null);
        mvc.perform(get("/api/auth/me").header("Authorization", originalJwt)).andExpect(status().isUnauthorized());
        assertThat(authentication.authenticate(user.getEmail(), "synthetic password")).isEmpty();
        assertThat(authentication.authenticate(target, "synthetic password")).isPresent();
        User confirmed = current(user);
        assertThat(confirmed.getEmail()).isEqualTo(target);
        assertThat(confirmed.getPendingEmail()).isNull();
        assertThat(confirmed.isEmailVerified()).isTrue();
        assertThat(confirmed.getTokenVersion()).isEqualTo(user.getTokenVersion() + 1);
    }

    @Test
    void expiredTokenAndFailedDeliveryLeaveEmailUnverified() {
        User user = createAccount();
        verification.request(user.getUsername(), false, null, user.getUsername());
        String token = lastToken(user.getEmail(), 1);
        jdbc.update("UPDATE email_verification_tokens SET expires_at = now() - interval '1 second' WHERE user_id = ?",
                user.getId());
        assertThatThrownBy(() -> verification.confirm(token, "expiry", null))
                .isInstanceOf(ResponseStatusException.class);
        doThrow(new IllegalStateException()).when(mail).send(eq(user.getEmail()), anyString());
        assertThatThrownBy(() -> verification.request(user.getUsername(), false, null, user.getUsername()))
                .isInstanceOf(ResponseStatusException.class);
        assertThat(current(user).isEmailVerified()).isFalse();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM email_verification_tokens WHERE user_id = ?",
                Integer.class, user.getId())).isEqualTo(1);
    }

    @Test
    void concurrentConfirmationsConsumeATokenOnlyOnce() throws Exception {
        User user = createAccount();
        verification.request(user.getUsername(), false, null, user.getUsername());
        String token = lastToken(user.getEmail(), 1);
        try (var executor = Executors.newFixedThreadPool(2)) {
            Callable<Boolean> confirm = () -> {
                try {
                    verification.confirm(token, "concurrent", null);
                    return true;
                } catch (ResponseStatusException failure) {
                    assertThat(failure.getStatusCode().value()).isEqualTo(400);
                    return false;
                }
            };
            var outcomes = executor.invokeAll(java.util.List.of(confirm, confirm));
            assertThat(java.util.List.of(outcomes.get(0).get(), outcomes.get(1).get()))
                    .containsExactlyInAnyOrder(true, false);
        }
    }

    @Test
    void twoPendingRequestsCannotBothClaimTheSameAddress() throws Exception {
        User first = createAccount();
        User second = createAccount();
        String target = address();
        verification.request(first.getUsername(), true, target, first.getUsername());
        verification.request(second.getUsername(), true, target, second.getUsername());
        var tokens = ArgumentCaptor.forClass(String.class);
        verify(mail, times(2)).send(eq(target), tokens.capture());
        try (var executor = Executors.newFixedThreadPool(2)) {
            java.util.List<Callable<Boolean>> requests = tokens.getAllValues().stream()
                    .map(token -> (Callable<Boolean>) () -> {
                        try {
                            verification.confirm(token, "same-address", null);
                            return true;
                        } catch (ResponseStatusException | org.springframework.dao.DataIntegrityViolationException conflict) {
                            return false;
                        }
                    }).toList();
            var outcomes = executor.invokeAll(requests);
            assertThat(java.util.List.of(outcomes.get(0).get(), outcomes.get(1).get()))
                    .containsExactlyInAnyOrder(true, false);
        }
        assertThat(jdbc.queryForObject("SELECT count(*) FROM users WHERE email = ? AND email_verified",
                Integer.class, target)).isEqualTo(1);
    }

    @Test
    void resendIsBoundedAndSupersedesPriorToken() {
        User user = createAccount();
        verification.request(user.getUsername(), false, null, user.getUsername());
        verification.request(user.getUsername(), false, null, user.getUsername());
        var tokens = ArgumentCaptor.forClass(String.class);
        verify(mail, times(2)).send(eq(user.getEmail()), tokens.capture());
        assertThatThrownBy(() -> verification.request(user.getUsername(), false, null, user.getUsername()))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        failure -> assertThat(failure.getStatusCode().value()).isEqualTo(429));
        assertThatThrownBy(() -> verification.confirm(tokens.getAllValues().getFirst(), "resend", null))
                .isInstanceOf(ResponseStatusException.class);
        verification.confirm(tokens.getAllValues().getLast(), "resend", null);
    }

    @Test
    void httpRequiresAuthenticationForIssueAndReturnsNoToken() throws Exception {
        User account = createAccount();
        var mvc = MockMvcBuilders.webAppContextSetup(web).apply(springSecurity()).build();
        String issue = "/api/users/me/email-verification";
        String confirm = "/api/auth/verify-email";
        mvc.perform(post(issue).with(csrf())).andExpect(status().isUnauthorized());
        mvc.perform(post(issue).with(user(account.getUsername())).with(csrf()))
                .andExpect(status().isNoContent()).andExpect(content().string(""));
        String body = "{\"token\":\"" + lastToken(account.getEmail(), 1) + "\"}";
        mvc.perform(post(confirm).contentType("application/json").content(body))
                .andExpect(status().isForbidden());
        mvc.perform(post(confirm).with(csrf()).contentType("application/json").content(body))
                .andExpect(status().isNoContent()).andExpect(content().string(""));
        mvc.perform(post(confirm).with(csrf()).contentType("application/json").content(body))
                .andExpect(status().isBadRequest()).andExpect(content().string(""));
    }

    @Test
    void recoveryIsPrivateAndConsumesExactlyOnce() throws Exception {
        User account = createAccount();
        String pending = address();
        account.setPendingEmail(pending);
        users.saveAndFlush(account);
        var mvc = MockMvcBuilders.webAppContextSetup(web).apply(springSecurity()).build();
        String path = "/api/auth/forgot-password";
        mvc.perform(post(path).contentType("application/json").content("{\"email\":\"invalid\"}"))
                .andExpect(status().isForbidden());
        for (String email : java.util.List.of(account.getEmail(), pending, address(), "invalid")) {
            mvc.perform(post(path).with(csrf()).contentType("application/json")
                    .content("{\"email\":\"" + email + "\"}"))
                    .andExpect(status().isAccepted()).andExpect(content().string(""));
        }
        // A subsequent delivery on the single worker is a barrier for the preceding requests.
        User eligible = createAccount();
        eligible.setEmailVerified(true);
        users.saveAndFlush(eligible);
        var deliveries = new java.util.concurrent.LinkedBlockingQueue<String>();
        doAnswer(invocation -> {
            String token = invocation.getArgument(1);
            assertThat(jdbc.queryForObject("SELECT count(*) FROM password_recovery_tokens WHERE digest = ?",
                    Integer.class, sha256(token))).isEqualTo(1);
            deliveries.add(token);
            return null;
        }).when(mail).sendRecovery(eq(eligible.getEmail()), anyString());
        recovery.request(eligible.getEmail(), "recovery-issue");
        String previous = deliveries.poll(10, java.util.concurrent.TimeUnit.SECONDS);
        assertThat(previous).matches("[A-Za-z0-9_-]{43}");
        verify(mail, never()).sendRecovery(eq(account.getEmail()), anyString());
        verify(mail, never()).sendRecovery(eq(pending), anyString());
        recovery.request(eligible.getEmail(), "recovery-issue");
        String active = deliveries.poll(10, java.util.concurrent.TimeUnit.SECONDS);
        assertThat(active).isNotNull().isNotEqualTo(previous);
        assertThatThrownBy(() -> recovery.reset(previous, "new secret", "new secret", "recovery-reset"))
                .isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(() -> verification.confirm(active, "cross-use", null))
                .isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(() -> recovery.reset(active, "new secret", "mismatch", "recovery-reset"))
                .isInstanceOf(ResponseStatusException.class);

        String jwt = "Bearer " + jwtService.generateToken(current(eligible));
        Callable<Boolean> reset = () -> {
            try {
                recovery.reset(active, "new secret", "new secret", "recovery-reset");
                return true;
            } catch (ResponseStatusException rejected) {
                assertThat(rejected.getStatusCode().value()).isEqualTo(400);
                return false;
            }
        };
        try (var executor = Executors.newFixedThreadPool(2)) {
            var outcomes = executor.invokeAll(java.util.List.of(reset, reset));
            assertThat(java.util.List.of(outcomes.get(0).get(), outcomes.get(1).get()))
                    .containsExactlyInAnyOrder(true, false);
        }
        assertThat(current(eligible).getTokenVersion()).isEqualTo(eligible.getTokenVersion() + 1);
        assertThat(current(eligible).isEmailVerified()).isTrue();
        assertThat(authentication.authenticate(eligible.getEmail(), "synthetic password")).isEmpty();
        assertThat(authentication.authenticate(eligible.getEmail(), "new secret")).isPresent();
        mvc.perform(get("/api/auth/me").header("Authorization", jwt)).andExpect(status().isUnauthorized());

        for (int attempt = 0; attempt < 3; attempt++) recovery.request("limit@example.invalid", "limit-ip");
        assertThatThrownBy(() -> recovery.request("limit@example.invalid", "limit-ip"))
                .isInstanceOfSatisfying(ResponseStatusException.class, failure ->
                        assertThat(failure.getStatusCode().value()).isEqualTo(429));
    }

    @Test
    void recoveryRejectsChangedAddressAndCleansFailureAfterCommit() throws Exception {
        User account = createAccount();
        account.setEmailVerified(true);
        users.saveAndFlush(account);
        var deliveries = new java.util.concurrent.LinkedBlockingQueue<String>();
        doAnswer(invocation -> {
            deliveries.add(invocation.getArgument(1));
            return null;
        }).when(mail).sendRecovery(eq(account.getEmail()), anyString());
        recovery.request(account.getEmail(), "recovery-changed");
        String token = deliveries.poll(10, java.util.concurrent.TimeUnit.SECONDS);
        assertThat(token).isNotNull();
        jdbc.update("UPDATE users SET email = ? WHERE id = ?", address(), account.getId());
        assertThatThrownBy(() -> recovery.reset(token, "replacement", "replacement", "recovery-changed"))
                .isInstanceOf(ResponseStatusException.class);

        User failed = createAccount();
        failed.setEmailVerified(true);
        users.saveAndFlush(failed);
        doThrow(new IllegalStateException()).when(mail).sendRecovery(eq(failed.getEmail()), anyString());
        assertThatThrownBy(() -> recovery.request(failed.getEmail(), "recovery-failed"))
                .isInstanceOfSatisfying(ResponseStatusException.class, failure ->
                        assertThat(failure.getStatusCode().value()).isEqualTo(503));
        recovery.request(account.getEmail(), "recovery-barrier");
        // Failed admission has rolled back before the next request.
        recovery.request(current(account).getEmail(), "recovery-barrier");
        var changed = current(account);
        verify(mail, timeout(10_000)).sendRecovery(eq(changed.getEmail()), anyString());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM password_recovery_tokens WHERE user_id = ?",
                Integer.class, failed.getId())).isZero();
    }

    @Test
    void recoveryRejectsExpiryAndVerificationTokensAndLimitsResetRetries() throws Exception {
        User account = createAccount();
        verification.request(account.getUsername(), false, null, "verify-exclusive");
        String verificationToken = lastToken(account.getEmail(), 1);
        assertThatThrownBy(() -> recovery.reset(verificationToken, "replacement", "replacement", "exclusive"))
                .isInstanceOf(ResponseStatusException.class);
        verification.confirm(verificationToken, "verify-exclusive", null);

        var deliveries = new java.util.concurrent.LinkedBlockingQueue<String>();
        doAnswer(call -> {
            deliveries.add(call.getArgument(1));
            return null;
        }).when(mail).sendRecovery(eq(account.getEmail()), anyString());
        recovery.request(account.getEmail(), "expiry-issue");
        String expired = deliveries.poll(10, java.util.concurrent.TimeUnit.SECONDS);
        assertThat(expired).isNotNull();
        jdbc.update("""
                UPDATE password_recovery_tokens SET created_at = now() - interval '31 minutes',
                    expires_at = now() - interval '1 minute' WHERE user_id = ?
                """, account.getId());
        for (int attempt = 0; attempt < 5; attempt++) {
            assertThatThrownBy(() -> recovery.reset(expired, "replacement", "replacement", "expired"))
                    .isInstanceOfSatisfying(ResponseStatusException.class, failure ->
                            assertThat(failure.getStatusCode().value()).isEqualTo(400));
        }
        assertThatThrownBy(() -> recovery.reset(expired, "replacement", "replacement", "expired"))
                .isInstanceOfSatisfying(ResponseStatusException.class, failure ->
                        assertThat(failure.getStatusCode().value()).isEqualTo(429));
        assertThat(authentication.authenticate(account.getEmail(), "synthetic password")).isPresent();
    }

    @Test
    void recoveryMessageUsesConfiguredHttpsOriginAndFragment() throws Exception {
        var provider = mock(org.springframework.beans.factory.ObjectProvider.class);
        var sender = mock(org.springframework.mail.javamail.JavaMailSender.class);
        var message = new jakarta.mail.internet.MimeMessage(jakarta.mail.Session.getInstance(new java.util.Properties()));
        when(provider.getIfAvailable()).thenReturn(sender);
        when(sender.createMimeMessage()).thenReturn(message);
        @SuppressWarnings("unchecked")
        var delivery = new EmailVerificationMail(provider, "sender@example.invalid", "EvaGita", "https://app.example.invalid");
        String token = "z".repeat(43);
        delivery.sendRecovery("recipient@example.invalid", token);
        verify(sender).send(message);
        assertThat(message.getAllRecipients()[0].toString()).isEqualTo("recipient@example.invalid");
        assertThat(message.getContent().toString())
                .contains("30 минут", "https://app.example.invalid/reset-password#" + token);
        @SuppressWarnings("unchecked")
        var insecure = new EmailVerificationMail(provider, "sender@example.invalid", "EvaGita", "http://app.example.invalid");
        assertThatThrownBy(() -> insecure.sendRecovery("recipient@example.invalid", token))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void boundedAdmissionDoesNotAcknowledgeBeforeCommit() throws Exception {
        User account = createAccount();
        account.setEmailVerified(true);
        users.saveAndFlush(account);
        var entered = new java.util.concurrent.CountDownLatch(1);
        var release = new java.util.concurrent.CountDownLatch(1);
        doAnswer(call -> {
            entered.countDown();
            assertThat(release.await(10, java.util.concurrent.TimeUnit.SECONDS)).isTrue();
            return null;
        }).when(mail).sendRecovery(eq(account.getEmail()), anyString());
        try (var callers = java.util.concurrent.Executors.newSingleThreadExecutor()) {
            var request = callers.submit(() -> recovery.request(account.getEmail(), "commit-boundary"));
            try {
                assertThat(entered.await(10, java.util.concurrent.TimeUnit.SECONDS)).isTrue();
                assertThat(request.isDone()).isFalse();
                assertThat(jdbc.queryForObject("SELECT count(*) FROM password_recovery_tokens WHERE user_id=?",
                        Integer.class, account.getId())).isZero();
                var permits = (java.util.concurrent.Semaphore) org.springframework.test.util.ReflectionTestUtils
                        .getField(recovery, "admissions");
                assertThat(permits.tryAcquire(31)).isTrue();
                try {
                    assertThatThrownBy(() -> recovery.request("unknown@example.invalid", "saturation"))
                            .isInstanceOfSatisfying(ResponseStatusException.class, failure ->
                                    assertThat(failure.getStatusCode().value()).isEqualTo(429));
                } finally { permits.release(31); }
            } finally { release.countDown(); }
            request.get(10, java.util.concurrent.TimeUnit.SECONDS);
        }
        assertThat(jdbc.queryForObject("SELECT count(*) FROM password_recovery_tokens WHERE user_id=?",
                Integer.class, account.getId())).isEqualTo(1);
    }

    @Test
    void missingSmtpSenderFailsWithoutSending() {
        @SuppressWarnings("unchecked")
        org.springframework.beans.factory.ObjectProvider<org.springframework.mail.javamail.JavaMailSender> provider =
                mock(org.springframework.beans.factory.ObjectProvider.class);
        var unavailable = new EmailVerificationMail(provider, "sender@example.invalid", "EvaGita", "https://app.example.invalid");
        assertThatThrownBy(() -> unavailable.sendRecovery("recipient@example.invalid", "x".repeat(43)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("Email verification transport unavailable");
    }

    private String sha256(String value) throws Exception {
        return java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256")
                .digest(value.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
    }

    private String lastToken(String email, int deliveries) {
        var token = ArgumentCaptor.forClass(String.class);
        verify(mail, times(deliveries)).send(eq(email), token.capture());
        return token.getValue();
    }

    private User createAccount() {
        return users.saveAndFlush(new User("verify-" + UUID.randomUUID(), address(),
                passwordEncoder.encode("synthetic password")));
    }

    private String address() {
        return UUID.randomUUID() + "@example.invalid";
    }

    private User current(User user) {
        return users.findById(user.getId()).orElseThrow();
    }
}
