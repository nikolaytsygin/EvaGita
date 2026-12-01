package com.eva.evagita;

import com.eva.evagita.model.User;
import com.eva.evagita.repository.UserRepository;
import com.eva.evagita.service.*;
import jakarta.mail.Session;
import jakarta.mail.internet.MimeMessage;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mail.javamail.JavaMailSenderImpl;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.web.server.ResponseStatusException;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.containers.RabbitMQContainer;

import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.*;
import static org.awaitility.Awaitility.await;

/** Real SMTP and PostgreSQL fixture, no server application runtime changes.
 * Outbox dispatch is explicit; V9 is applied only inside local Testcontainers.
 * Receiver never relays mail, binds loopback, and retains messages only in memory.
 */
@SpringBootTest(properties = {"spring.flyway.enabled=true", "spring.jpa.hibernate.ddl-auto=validate",
        "outbox.dispatch-enabled=false", "app.email-verification.from=sender@example.invalid",
        "app.email-verification.public-url=https://evagita.ru",
        "spring.mail.properties[mail.smtp.connectiontimeout]=1000",
        "spring.mail.properties[mail.smtp.timeout]=1000",
        "spring.mail.properties[mail.smtp.writetimeout]=1000"})
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class EmailSmtpReadinessIntegrationTest {
    static final PostgreSQLContainer<?> PG = new PostgreSQLContainer<>("postgres:17");
    static final RabbitMQContainer MQ = new RabbitMQContainer("rabbitmq:4.3.6-management");
    static final String KEY = Base64.getEncoder().encodeToString(new java.security.SecureRandom().generateSeed(32));
    static final Receiver SMTP;
    static {
        try { SMTP = new Receiver(); } catch (IOException e) { throw new ExceptionInInitializerError(e); }
        PG.start();
        MQ.start();
    }
    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry p) {
        p.add("spring.datasource.url", PG::getJdbcUrl);
        p.add("spring.datasource.username", PG::getUsername);
        p.add("spring.datasource.password", PG::getPassword);
        p.add("spring.rabbitmq.host", MQ::getHost);
        p.add("spring.rabbitmq.port", MQ::getAmqpPort);
        p.add("spring.rabbitmq.username", MQ::getAdminUsername);
        p.add("spring.rabbitmq.password", MQ::getAdminPassword);
        p.add("app.email-outbox.key", () -> KEY);
        p.add("app.email-outbox.key-sha256", () -> SyntheticEmailKeys.fingerprint(KEY));
        p.add("spring.mail.host", () -> "127.0.0.1");
        p.add("spring.mail.port", () -> SMTP.port());
    }
    @Autowired EmailVerificationMail mail;
    @Autowired EmailVerificationService verification;
    @Autowired PasswordRecoveryService recovery;
    @Autowired UserRepository users;
    @Autowired PasswordEncoder passwords;
    @Autowired JdbcTemplate jdbc;
    @Autowired EmailOutboxWorker worker;

    @BeforeEach
    void schema() {
        jdbc.execute("TRUNCATE email_outbox,email_verification_tokens,password_recovery_tokens,users CASCADE");
        SMTP.mode = 250;
        SMTP.messages.clear();
    }
    @AfterEach
    void emailDoesNotUseTaskOutbox() {
        assertThat(jdbc.queryForObject("SELECT count(*) FROM outbox_events", Integer.class)).isZero();
    }
    User account(boolean verified) {
        String name = "smtp-" + UUID.randomUUID();
        User u = new User(name, name + "@example.invalid", passwords.encode(UUID.randomUUID().toString()));
        u.setEmailVerified(verified);
        return users.saveAndFlush(u);
    }
    String token() throws Exception {
        if (SMTP.messages.isEmpty()) {
            await().atMost(Duration.ofSeconds(5)).untilAsserted(() ->
                assertThat(jdbc.queryForObject("SELECT count(*) FROM email_outbox WHERE status='PENDING'", Integer.class)).isPositive());
            jdbc.update("UPDATE email_outbox SET next_attempt_at=clock_timestamp() WHERE status='PENDING'");
            worker.processOne();
        }
        String raw = SMTP.messages.poll(5, TimeUnit.SECONDS);
        assertThat(raw != null).isTrue(); // Never include raw MIME/token in failure output.
        MimeMessage message = new MimeMessage(Session.getInstance(new Properties()),
                new ByteArrayInputStream(raw.getBytes(StandardCharsets.UTF_8)));
        String body = message.getContent().toString().trim();
        SMTP.lastBodyContainsRecovery = body.contains("https://evagita.ru/reset-password#");
        assertThat(body.contains("@")).isFalse();
        if (SMTP.lastBodyContainsRecovery) {
            assertThat(message.getSubject()).isEqualTo("Восстановление доступа к EvaGita");
            assertThat(message.isMimeType("text/plain")).isTrue();
        }
        String token = body.substring(body.lastIndexOf('#') + 1);
        assertThat(token.matches("[A-Za-z0-9_-]{43}")).isTrue();
        return token;
    }
    @Test
    void verificationMimeAndSingleUse() throws Exception {
        User u = account(false);
        verification.request(u.getUsername(), false, null, u.getUsername());
        worker.processOne();
        String raw = SMTP.messages.peek();
        MimeMessage m = new MimeMessage(Session.getInstance(new Properties()),
                new ByteArrayInputStream(raw.getBytes(StandardCharsets.UTF_8)));
        assertThat(m.getFrom()[0].toString()).contains("sender@example.invalid");
        assertThat(m.getAllRecipients()[0].toString()).isEqualTo(u.getEmail());
        assertThat(m.getSubject()).isEqualTo("Подтверждение адреса EvaGita");
        assertThat(m.isMimeType("text/plain")).isTrue();
        assertThat(m.getContent().toString().contains("https://evagita.ru/verify-email#")).isTrue();
        String t = token();
        String digest = jdbc.queryForObject("SELECT digest FROM email_verification_tokens WHERE user_id=?", String.class, u.getId());
        assertThat(!digest.equals(t) && digest.matches("[0-9a-f]{64}")).isTrue();
        verification.confirm(t, "confirm", null);
        assertThat(users.findById(u.getId()).orElseThrow().isEmailVerified()).isTrue();
        assertThatThrownBy(() -> verification.confirm(t, "again", null)).isInstanceOf(ResponseStatusException.class);
    }
    @Test
    void verificationExpiresAndTransientFailureNeedsExplicitNewRequest() throws Exception {
        User u = account(false);
        SMTP.mode = 451;
        int attempts = SMTP.attempts.get();
        verification.request(u.getUsername(), false, null, u.getUsername());
        assertThat(SMTP.attempts.get() - attempts).isZero();
        worker.processOne();
        assertThat(SMTP.attempts.get() - attempts).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM email_verification_tokens WHERE user_id=?", Integer.class, u.getId())).isEqualTo(1);
        SMTP.mode = 250;
        String t = token();
        jdbc.update("UPDATE email_verification_tokens SET expires_at=now()-interval '1 second' WHERE user_id=?", u.getId());
        assertThatThrownBy(() -> verification.confirm(t, "expired", null)).isInstanceOf(ResponseStatusException.class);
    }
    @Test
    void recoveryMimeResetAndReplay() throws Exception {
        User u = account(true);
        recovery.request(u.getEmail(), u.getUsername());
        String t = token();
        // The MIME route assertion is evaluated inside the receiver before token extraction.
        assertThat(SMTP.lastBodyContainsRecovery).isTrue();
        String next = UUID.randomUUID().toString();
        recovery.reset(t, next, next, "reset");
        User after = users.findById(u.getId()).orElseThrow();
        assertThat(passwords.matches(next, after.getPassword())).isTrue();
        assertThat(after.getTokenVersion()).isEqualTo(u.getTokenVersion() + 1);
        assertThatThrownBy(() -> recovery.reset(t, next, next, "replay")).isInstanceOf(ResponseStatusException.class);
    }
    @Test
    void recoveryExpiryUnknownAddressAndPermanentFailure() throws Exception {
        User u = account(true);
        recovery.request(u.getEmail(), u.getUsername());
        String t = token();
        jdbc.update("UPDATE password_recovery_tokens SET created_at=now()-interval '2 seconds',expires_at=now()-interval '1 second' WHERE user_id=?", u.getId());
        assertThatThrownBy(() -> recovery.reset(t, "new password", "new password", "expiry"))
                .isInstanceOf(ResponseStatusException.class);
        SMTP.mode = 550;
        int before = SMTP.attempts.get();
        recovery.request(u.getEmail(), "failure");
        await().atMost(Duration.ofSeconds(5)).untilAsserted(() ->
            assertThat(jdbc.queryForObject("SELECT count(*) FROM email_outbox WHERE status='PENDING'", Integer.class)).isEqualTo(1));
        worker.processOne();
        await().atMost(Duration.ofSeconds(5)).untilAsserted(() -> {
            assertThat(SMTP.attempts.get()).isEqualTo(before + 1);
            assertThat(jdbc.queryForObject("SELECT count(*) FROM password_recovery_tokens WHERE user_id=?", Integer.class, u.getId())).isEqualTo(1);
        });
        recovery.request("unknown@example.invalid", "unknown");
        // Queue is FIFO: a known request acts as a bounded completion barrier for the unknown one.
        SMTP.mode = 250;
        recovery.request(u.getEmail(), "barrier");
        token();
        assertThat(SMTP.attempts.get()).isEqualTo(before + 2);
    }
    @Test
    void starttlsRequiredFailsClosedAndConnectionRefusalRecovers() throws Exception {
        JavaMailSenderImpl sender = new JavaMailSenderImpl();
        sender.setHost("127.0.0.1"); sender.setPort(SMTP.port());
        sender.getJavaMailProperties().setProperty("mail.smtp.starttls.enable", "true");
        sender.getJavaMailProperties().setProperty("mail.smtp.starttls.required", "true");
        sender.getJavaMailProperties().setProperty("mail.smtp.timeout", "1000");
        assertThatThrownBy(sender::testConnection).isInstanceOf(jakarta.mail.MessagingException.class);
        try (ServerSocket reserved = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            int closedPort = reserved.getLocalPort();
            reserved.close();
            sender.setPort(closedPort);
            assertThatThrownBy(sender::testConnection).isInstanceOf(jakarta.mail.MessagingException.class);
        }
        sender.setPort(SMTP.port());
        sender.getJavaMailProperties().setProperty("mail.smtp.starttls.required", "false");
        sender.testConnection(); // Fixture only; production TLS must remain required.
    }
    @Test
    void rejectedAuthenticationDoesNotReachMailSubmission() {
        JavaMailSenderImpl sender = new JavaMailSenderImpl();
        sender.setHost("127.0.0.1"); sender.setPort(SMTP.port());
        sender.setUsername("synthetic"); sender.setPassword(UUID.randomUUID().toString());
        sender.getJavaMailProperties().setProperty("mail.smtp.auth", "true");
        sender.getJavaMailProperties().setProperty("mail.smtp.timeout", "1000");
        int before = SMTP.attempts.get();
        SMTP.advertiseAuth = true;
        try {
            assertThatThrownBy(sender::testConnection).isInstanceOf(jakarta.mail.AuthenticationFailedException.class);
            assertThat(SMTP.attempts.get()).isEqualTo(before);
        } finally { SMTP.advertiseAuth = false; }
    }
    @Test
    void lostSmtpConfirmationKeepsCommittedVerificationLinkUsable() throws Exception {
        User u = account(false);
        SMTP.confirmationPermit = new CountDownLatch(1);
        SMTP.suppressConfirmation = true;
        try {
            verification.request(u.getUsername(), false, null, u.getUsername());
            worker.processOne();
            String delivered = token();
            assertThat(jdbc.queryForObject("SELECT count(*) FROM email_verification_tokens WHERE user_id=?",
                    Integer.class, u.getId())).isEqualTo(1);
            verification.confirm(delivered, "uncertain", null);
            assertThatThrownBy(() -> verification.confirm(delivered, "again", null))
                    .isInstanceOf(ResponseStatusException.class);
        } finally {
            SMTP.suppressConfirmation = false;
            SMTP.confirmationPermit.countDown();
        }
    }
    @AfterAll static void closeReceiver() throws Exception { SMTP.close(); }

    static final class Receiver implements AutoCloseable {
        final ServerSocket server;
        final ExecutorService worker = Executors.newSingleThreadExecutor();
        final BlockingQueue<String> messages = new LinkedBlockingQueue<>();
        final AtomicInteger attempts = new AtomicInteger();
        volatile int mode = 250;
        volatile boolean suppressConfirmation;
        volatile boolean advertiseAuth;
        volatile CountDownLatch confirmationPermit = new CountDownLatch(0);
        volatile boolean lastBodyContainsRecovery;
        Receiver() throws IOException {
            server = new ServerSocket(0, 10, InetAddress.getByName("127.0.0.1"));
            worker.submit(() -> {
                while (!server.isClosed()) {
                    try (Socket socket = server.accept()) { handle(socket); }
                    catch (IOException ignored) { /* close/failed transport is expected in negative cases */ }
                }
            });
        }
        int port() { return server.getLocalPort(); }
        void handle(Socket s) throws IOException {
            s.setSoTimeout(3000);
            var in = new BufferedReader(new InputStreamReader(s.getInputStream(), StandardCharsets.UTF_8));
            var out = new PrintWriter(new OutputStreamWriter(s.getOutputStream(), StandardCharsets.UTF_8), true);
            out.print("220 fixture\r\n"); out.flush();
            String line;
            while ((line = in.readLine()) != null) {
                if (line.startsWith("EHLO") || line.startsWith("HELO")) {
                    if (advertiseAuth) { out.print("250-fixture\r\n250 AUTH PLAIN LOGIN\r\n"); out.flush(); }
                    else reply(out, "250 fixture");
                } else if (line.startsWith("AUTH ")) reply(out, "535 synthetic authentication failure");
                else if (line.startsWith("MAIL FROM")) { attempts.incrementAndGet(); reply(out, "250 OK"); }
                else if (line.startsWith("RCPT TO")) reply(out, mode == 250 ? "250 OK" : mode + " synthetic rejection");
                else if (line.equals("DATA")) {
                    reply(out, "354 data");
                    StringBuilder mime = new StringBuilder();
                    while ((line = in.readLine()) != null && !line.equals(".")) mime.append(line.startsWith("..") ? line.substring(1) : line).append("\r\n");
                    lastBodyContainsRecovery = mime.toString().contains("https://evagita.ru/reset-password#");
                    messages.add(mime.toString());
                    if (suppressConfirmation) {
                        try { confirmationPermit.await(5, TimeUnit.SECONDS); }
                        catch (InterruptedException e) { Thread.currentThread().interrupt(); }
                        return;
                    }
                    reply(out, "250 accepted");
                } else if (line.equals("QUIT")) { reply(out, "221 bye"); return; }
                else reply(out, "250 OK");
            }
        }
        void reply(PrintWriter out, String line) { out.print(line + "\r\n"); out.flush(); }
        public void close() throws IOException { server.close(); worker.shutdownNow(); }
    }
}
