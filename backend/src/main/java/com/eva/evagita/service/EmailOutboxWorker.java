package com.eva.evagita.service;

import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.ThreadLocalRandom;

/** PostgreSQL is the source of truth and DEAD rows are the durable diagnostic DLQ.
 * No task-queue topology or Rabbit notification is required for recovery.
 */
@Service
public class EmailOutboxWorker {
    private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(EmailOutboxWorker.class);
    private final JdbcTemplate jdbc;
    private final TransactionTemplate tx;
    private final EmailOutbox outbox;
    private final EmailVerificationMail sender;
    private final MeterRegistry metrics;
    private final boolean enabled;

    public EmailOutboxWorker(JdbcTemplate jdbc, PlatformTransactionManager manager, EmailOutbox outbox,
            EmailVerificationMail sender, MeterRegistry metrics,
            @Value("${app.email-outbox.worker-enabled:false}") boolean enabled) {
        this.jdbc = jdbc; this.tx = new TransactionTemplate(manager); this.outbox = outbox;
        this.sender = sender; this.metrics = metrics; this.enabled = enabled;
        if (enabled) {
            outbox.validateForWorker();
            jdbc.queryForList("SELECT id,lease_id,encrypted_payload FROM email_outbox WHERE false");
        }
        for (String status : List.of("PENDING","PROCESSING","DELIVERED","DEAD","EXPIRED")) {
            metrics.gauge("email.outbox.events", List.of(io.micrometer.core.instrument.Tag.of("status", status)), this,
                    w -> w.jdbc.queryForObject("SELECT count(*) FROM email_outbox WHERE status=?", Long.class, status).doubleValue());
        }
        metrics.gauge("email.outbox.oldest.pending.seconds", this, w -> w.jdbc.queryForObject("""
                SELECT COALESCE(EXTRACT(EPOCH FROM clock_timestamp()-min(created_at)),0)
                FROM email_outbox WHERE status='PENDING'
                """, Double.class));
    }

    @Scheduled(fixedDelayString = "${app.email-outbox.poll-ms:5000}")
    public void poll() {
        if (!enabled) return;
        try { processOne(); }
        catch (RuntimeException unavailable) { log.warn("email_outbox poll_failed category=DATABASE_OR_CONFIGURATION"); }
    }

    // Retention does not depend on delivery being enabled. Missing table is allowed only
    // for old/create-drop diagnostic contexts; enqueue/worker startup still fails closed.
    @Scheduled(fixedDelayString = "${app.email-outbox.retention-ms:60000}", initialDelay = 60000)
    public void retentionTick() {
        try { expire(); }
        catch (RuntimeException blocked) { log.warn("email_outbox retention_blocked category=KEY_OR_DATABASE"); }
    }

    public void expire() {
        if (jdbc.queryForObject("SELECT to_regclass('public.email_outbox') IS NOT NULL",Boolean.class) != Boolean.TRUE) return;
        outbox.validateForWorker();
        jdbc.update("""
            UPDATE email_outbox SET encrypted_payload=NULL,
              status=CASE WHEN status IN ('PENDING','PROCESSING') THEN 'EXPIRED' ELSE status END,
              lease_id=NULL,locked_until=NULL,updated_at=clock_timestamp(),
              processed_at=COALESCE(processed_at,clock_timestamp())
            WHERE expires_at<=clock_timestamp() AND encrypted_payload IS NOT NULL
            """);
    }

    public record Event(UUID id, UUID lease, String type, long userId, String digest, String ciphertext, int attempts) {
        @Override public String toString() { return "EmailEvent[id=" + id + ",attempt=" + attempts + "]"; }
    }

    public Event claim() {
        if (TransactionSynchronizationManager.isActualTransactionActive())
            throw new IllegalStateException("Email dispatch cannot join a business transaction");
        outbox.validateForWorker();
        return tx.execute(status -> {
            expire();
            jdbc.update("""
                UPDATE email_outbox SET status='DEAD',lease_id=NULL,locked_until=NULL,
                  last_error='RETRY_EXHAUSTED',processed_at=clock_timestamp(),updated_at=clock_timestamp()
                WHERE attempts>=10 AND (status='PENDING' OR (status='PROCESSING' AND locked_until<clock_timestamp()))
                """);
            UUID lease = UUID.randomUUID();
            List<Event> rows = jdbc.query("""
                SELECT * FROM email_outbox WHERE attempts<10 AND expires_at>clock_timestamp()
                  AND ((status='PENDING' AND next_attempt_at<=clock_timestamp())
                    OR (status='PROCESSING' AND locked_until<clock_timestamp()))
                ORDER BY created_at FOR UPDATE SKIP LOCKED LIMIT 1
                """, (rs,i) -> new Event(rs.getObject("id",UUID.class),lease,rs.getString("event_type"),
                    rs.getLong("user_id"),rs.getString("token_digest"),rs.getString("encrypted_payload"),
                    rs.getInt("attempts")+1));
            if(rows.isEmpty()) return null;
            Event event=rows.getFirst();
            String[] material=outbox.decrypt(event.id(),event.ciphertext());
            if(material.length!=2 || !material[1].matches("[A-Za-z0-9_-]{43}") || !EmailVerificationRateLimiter.digest(material[1]).equals(event.digest()))
                throw new IllegalStateException("Email payload validation failed");
            jdbc.update("""
                UPDATE email_outbox SET status='PROCESSING',attempts=attempts+1,
                  lease_id=?,locked_until=clock_timestamp()+interval '60 seconds',updated_at=clock_timestamp()
                WHERE id=?
                """,lease,event.id());
            return event;
        });
    }

    public boolean processOne() {
        Event event = claim();
        if (event == null) return false;
        deliver(event);
        return true;
    }

    public void deliver(Event event) {
        if (TransactionSynchronizationManager.isActualTransactionActive())
            throw new IllegalStateException("SMTP must run outside transactions");
        outbox.validateForWorker();
        // Fence abandoned/stale claims before external I/O.
        if (!Boolean.TRUE.equals(jdbc.queryForObject("""
            SELECT EXISTS(SELECT 1 FROM email_outbox WHERE id=? AND lease_id=? AND status='PROCESSING'
              AND locked_until>clock_timestamp() AND expires_at>clock_timestamp())
            """,Boolean.class,event.id(),event.lease()))) return;
        boolean valid;
        if (event.type().equals("TASK_INVITATION") || event.type().equals("TASK_REVOKED")) {
            valid = Boolean.TRUE.equals(jdbc.queryForObject("""
                    SELECT EXISTS(SELECT 1 FROM task_invitations i JOIN users u ON u.id=i.invited_user_id
                      WHERE i.invited_user_id=? AND i.delivery_digest=? AND i.state=?
                        AND (i.state='REVOKED' OR i.expires_at>clock_timestamp()) AND u.email_verified AND lower(u.email)=i.email)
                    """,Boolean.class,event.userId(),event.digest(),event.type().equals("TASK_REVOKED") ? "REVOKED" : "PENDING"));
        } else {
            String table = event.type().equals("RECOVERY") ? "password_recovery_tokens" : "email_verification_tokens";
            String eligibility = event.type().equals("RECOVERY")
                    ? "t.token_version=u.token_version AND u.email_verified AND t.target_email=u.email"
                    : "t.target_email=CASE WHEN t.changes_email THEN u.pending_email ELSE u.email END";
            valid = Boolean.TRUE.equals(jdbc.queryForObject(
                    "SELECT EXISTS(SELECT 1 FROM "+table+" t JOIN users u ON u.id=t.user_id WHERE t.user_id=? AND t.digest=?"
                    + " AND t.expires_at>clock_timestamp() AND "+eligibility+")",
                    Boolean.class,event.userId(),event.digest()));
        }
        if (!valid) { finish(event,"EXPIRED",null,null); return; }
        long started=System.nanoTime();
        try {
            String[] material = outbox.decrypt(event.id(),event.ciphertext());
            sender.deliver(event.type(), material[0], material[1], event.id());
            finish(event,"DELIVERED",null,null);
        } catch (RuntimeException failure) {
            String category=category(failure);
            boolean terminal=!category.equals("TRANSIENT") || event.attempts()>=10;
            long base=Math.min(300,1L << Math.min(event.attempts(),8));
            long delay=Math.min(300,Math.max(1,Math.round(base*ThreadLocalRandom.current().nextDouble(0.8,1.2))));
            finish(event,terminal?"DEAD":"PENDING",category,delay);
            metrics.counter("email.outbox.failures","category",category).increment();
            if (!terminal) metrics.counter("email.outbox.retry").increment();
        } finally {
            metrics.timer("email.outbox.smtp.duration").record(Duration.ofNanos(System.nanoTime()-started));
        }
    }

    private void finish(Event e,String status,String category,Long delay) {
        int changed=jdbc.update("""
            UPDATE email_outbox SET status=?,last_error=?,lease_id=NULL,locked_until=NULL,
              processed_at=CASE WHEN ?='PENDING' THEN NULL ELSE clock_timestamp() END,
              encrypted_payload=CASE WHEN ? IN ('DELIVERED','EXPIRED') THEN NULL ELSE encrypted_payload END,
              next_attempt_at=clock_timestamp()+(? * interval '1 second'),updated_at=clock_timestamp()
            WHERE id=? AND lease_id=? AND status='PROCESSING'
            """,status,category,status,status,delay==null?0:delay,e.id(),e.lease());
        if(changed==1) log.info("email_outbox event={} attempt={} status={} category={}",
                e.id(),e.attempts(),status,category==null?"NONE":category);
    }

    static String category(Throwable failure) {
        Set<Throwable> seen=Collections.newSetFromMap(new IdentityHashMap<>());
        ArrayDeque<Throwable> queue=new ArrayDeque<>(); queue.add(failure);
        boolean permanent=false;
        while(!queue.isEmpty()) {
            Throwable t=queue.removeFirst(); if(!seen.add(t)) continue;
            if(t instanceof jakarta.mail.AuthenticationFailedException
                || t instanceof org.springframework.mail.MailAuthenticationException
                || t instanceof javax.net.ssl.SSLException || t instanceof IllegalArgumentException
                || t instanceof IllegalStateException) permanent=true;
            // SMTP provider is runtime-scoped: inspect its public diagnostic API without adding a dependency.
            if(t.getClass().getName().endsWith("SMTPAddressFailedException")
                    || t.getClass().getName().endsWith("SMTPSendFailedException")) {
                try { if (((Number)t.getClass().getMethod("getReturnCode").invoke(t)).intValue() >= 500) permanent=true; }
                catch (ReflectiveOperationException unavailable) { permanent=true; }
            }
            // Angus reports an unsupported mandatory STARTTLS mode as MessagingException,
            // not SSLException. Inspect only its known prefix; never log provider text.
            if(t instanceof jakarta.mail.MessagingException && t.getMessage()!=null
                    && t.getMessage().startsWith("STARTTLS is required")) permanent=true;
            if(t.getCause()!=null) queue.add(t.getCause());
            if(t instanceof jakarta.mail.MessagingException m && m.getNextException()!=null) queue.add(m.getNextException());
            if(t instanceof org.springframework.mail.MailSendException m) queue.addAll(m.getFailedMessages().values());
        }
        return permanent?"PERMANENT":"TRANSIENT";
    }
}
