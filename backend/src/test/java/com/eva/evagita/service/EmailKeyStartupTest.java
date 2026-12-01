package com.eva.evagita.service;

import com.eva.evagita.SyntheticEmailKeys;
import com.eva.evagita.repository.UserRepository;
import com.eva.evagita.security.PasswordHashService;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.util.Base64;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.LazyInitializationBeanFactoryPostProcessor;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

@ExtendWith(OutputCaptureExtension.class)
class EmailKeyStartupTest {
    final String key = Base64.getEncoder().encodeToString(new java.security.SecureRandom().generateSeed(32));
    final String reference = SyntheticEmailKeys.fingerprint(key);

    ApplicationContextRunner runner(String candidate, String expected, boolean enabled, boolean lazy,
                                    JdbcTemplate jdbc, AtomicInteger writers) {
        return new ApplicationContextRunner().withUserConfiguration(Writers.class)
            .withBean(JdbcTemplate.class, () -> jdbc)
            .withBean(AtomicInteger.class, () -> writers)
            .withInitializer(context -> {
                if (lazy) context.addBeanFactoryPostProcessor(new LazyInitializationBeanFactoryPostProcessor());
            })
            .withPropertyValues("app.email-outbox.key=" + candidate,
                "app.email-outbox.key-sha256=" + expected, "app.email-outbox.worker-enabled=" + enabled);
    }

    @Test void invalidIdentityStopsContextBeforeAnyWriterEvenWithLazyInitialization(CapturedOutput output) {
        String replacement = Base64.getEncoder().encodeToString(new java.security.SecureRandom().generateSeed(32));
        List<String[]> cases = List.of(new String[]{"", reference}, new String[]{"malformed", reference},
            new String[]{Base64.getEncoder().encodeToString(new byte[16]), reference},
            new String[]{replacement, reference}, new String[]{key, ""}, new String[]{key, "corrupted"},
            new String[]{key, "0".repeat(64)});
        for (boolean lazy : List.of(false, true)) for (boolean enabled : List.of(false, true)) {
            for (String[] fixture : cases) {
                JdbcTemplate jdbc = mock(JdbcTemplate.class);
                AtomicInteger writers = new AtomicInteger();
                runner(fixture[0], fixture[1], enabled, lazy, jdbc, writers).run(context -> {
                    assertThat(context.getStartupFailure() != null).isTrue();
                    assertThat(writers.get()).isZero();
                    assertNoDatabaseOperations(jdbc); // no token, user or ciphertext can have been persisted
                });
            }
        }
        String logs = output.getAll();
        assertThat(logs.contains(key) || logs.contains(reference) || logs.contains(replacement)).isFalse();
    }

    @Test void cryptoSelfTestFailurePreventsEveryWriterAndDoesNotExposeConfiguration(CapturedOutput output) {
        for (boolean lazy : List.of(false, true)) for (boolean enabled : List.of(false, true)) {
            JdbcTemplate jdbc = mock(JdbcTemplate.class);
            AtomicInteger writers = new AtomicInteger();
            // Thread-local provider failure: no global provider/security configuration is changed.
            try (var crypto = mockStatic(javax.crypto.Cipher.class)) {
                crypto.when(() -> javax.crypto.Cipher.getInstance("AES/GCM/NoPadding"))
                    .thenThrow(new java.security.NoSuchAlgorithmException("Synthetic provider failure"));
                runner(key, reference, enabled, lazy, jdbc, writers).run(context -> {
                    assertThat(context.getStartupFailure() != null).isTrue();
                    Throwable failure = context.getStartupFailure();
                    while (failure.getCause() != null) failure = failure.getCause();
                    assertThat(failure.getMessage()).isEqualTo("Email encryption unavailable");
                    assertThat(writers.get()).isZero();
                    assertNoDatabaseOperations(jdbc);
                });
            }
        }
        assertThat(output.getAll().contains(key) || output.getAll().contains(reference)).isFalse();
    }

    @Test void trustedIdentityInitializesEveryWriterWithEitherWorkerMode() {
        for (boolean lazy : List.of(false, true)) for (boolean enabled : List.of(false, true)) {
            JdbcTemplate jdbc = mock(JdbcTemplate.class);
            AtomicInteger writers = new AtomicInteger();
            runner(key, reference, enabled, lazy, jdbc, writers).run(context -> {
                assertThat(context.getStartupFailure() == null).isTrue();
                context.getBean(UserServiceImpl.class);
                context.getBean(PasswordRecoveryService.class);
                context.getBean(EmailOutboxWorker.class);
                assertThat(writers.get()).isEqualTo(3);
                if (!enabled) assertNoDatabaseOperations(jdbc); // crypto readiness has no persistence side effects
            });
        }
    }

    static void assertNoDatabaseOperations(JdbcTemplate jdbc) {
        // Spring invokes InitializingBean.afterPropertiesSet even on a mocked JdbcTemplate.
        assertThat(mockingDetails(jdbc).getInvocations().stream()
            .allMatch(i -> i.getMethod().getName().equals("afterPropertiesSet"))).isTrue();
    }

    @Configuration(proxyBeanMethods = false)
    @Import(EmailOutbox.class)
    static class Writers {
        @Bean UserRepository users() { return mock(UserRepository.class); }
        @Bean PasswordHashService passwords() { return mock(PasswordHashService.class); }
        @Bean PlatformTransactionManager transactions() { return mock(PlatformTransactionManager.class); }
        @Bean EmailVerificationRateLimiter limiter() { return new EmailVerificationRateLimiter(); }
        @Bean EmailVerificationService verification(UserRepository users, JdbcTemplate jdbc, EmailOutbox outbox,
                EmailVerificationRateLimiter limiter, AtomicInteger writers) {
            writers.incrementAndGet();
            return new EmailVerificationService(users, jdbc, outbox, limiter, 1800);
        }
        @Bean UserServiceImpl registration(UserRepository users, PasswordHashService passwords,
                EmailVerificationService verification, AtomicInteger writers) {
            writers.incrementAndGet();
            return new UserServiceImpl(users, passwords, verification);
        }
        @Bean PasswordRecoveryService recovery(UserRepository users, JdbcTemplate jdbc, PasswordHashService passwords,
                EmailOutbox outbox, EmailVerificationRateLimiter limiter, PlatformTransactionManager manager,
                AtomicInteger writers) {
            writers.incrementAndGet();
            return new PasswordRecoveryService(users, jdbc, passwords, outbox, limiter, manager);
        }
        @Bean EmailOutboxWorker worker(JdbcTemplate jdbc, PlatformTransactionManager manager, EmailOutbox outbox,
                @Value("${app.email-outbox.worker-enabled}") boolean enabled) {
            return new EmailOutboxWorker(jdbc, manager, outbox, mock(EmailVerificationMail.class),
                new SimpleMeterRegistry(), enabled);
        }
    }
}
