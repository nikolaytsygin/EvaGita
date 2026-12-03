package com.eva.evagita.service;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.UUID;

/** Encrypted delivery material; external key must remain available across restarts. */
@Service
@org.springframework.context.annotation.Lazy(false)
public class EmailOutbox {
    private final JdbcTemplate jdbc;
    private final String key;
    private final String expectedKeyHash;
    private final SecureRandom random = new SecureRandom();

    public EmailOutbox(JdbcTemplate jdbc, String key) { this(jdbc,key,""); }

    @org.springframework.beans.factory.annotation.Autowired
    public EmailOutbox(JdbcTemplate jdbc, @Value("${app.email-outbox.key:}") String key,
            @Value("${app.email-outbox.key-sha256:}") String expectedKeyHash) {
        this.jdbc = jdbc;
        this.key = key;
        this.expectedKeyHash = expectedKeyHash;
        // Constructor completion is the dependency barrier for every encrypted writer.
        validateKey();
        UUID probe = UUID.randomUUID();
        String marker = "email-encryption-readiness";
        String[] decoded = decrypt(probe, encrypt(probe, marker + "\n" + marker));
        if (decoded.length != 2 || !marker.equals(decoded[0]) || !marker.equals(decoded[1]))
            throw new IllegalStateException("Email encryption readiness unavailable");
    }
    @Transactional(propagation = Propagation.MANDATORY)
    public void send(String address, String token) { enqueue("VERIFICATION", address, token); }
    @Transactional(propagation = Propagation.MANDATORY)
    public void sendRecovery(String address, String token) { enqueue("RECOVERY", address, token); }

    /** Notification nonce authenticates encrypted delivery material, never grants task access. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void sendInvitation(UUID invitationId, String address) {
        String nonce = Base64.getUrlEncoder().withoutPadding().encodeToString(random.generateSeed(32));
        String digest = EmailVerificationRateLimiter.digest(nonce);
        UUID id = UUID.randomUUID();
        String encrypted = encrypt(id, address + "\n" + nonce);
        int changed = jdbc.update("""
                UPDATE task_invitations SET delivery_digest=?
                WHERE id=? AND email=? AND state='PENDING' AND invited_user_id IS NOT NULL
                  AND expires_at>clock_timestamp()
                """, digest, invitationId, address);
        if (changed != 1) throw new IllegalStateException("Invitation delivery unavailable");
        int inserted = jdbc.update("""
                INSERT INTO email_outbox(id,user_id,event_type,token_digest,encrypted_payload,expires_at)
                SELECT ?,invited_user_id,'TASK_INVITATION',delivery_digest,?,expires_at
                FROM task_invitations WHERE id=? AND delivery_digest=?
                ON CONFLICT(event_type,token_digest) DO NOTHING
                """, id, encrypted, invitationId, digest);
        if (inserted != 1) throw new IllegalStateException("Invitation delivery unavailable");
    }

    /** Same transaction as revocation; repeated DELETE cannot enqueue a second notice. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void sendRevocation(UUID invitationId) {
        var addresses = jdbc.queryForList("""
                SELECT i.email FROM task_invitations i JOIN users u ON u.id=i.invited_user_id
                WHERE i.id=? AND i.state='REVOKED' AND u.email_verified AND lower(u.email)=i.email
                """, String.class, invitationId);
        if (addresses.isEmpty()) return;
        String nonce = Base64.getUrlEncoder().withoutPadding().encodeToString(random.generateSeed(32));
        String digest = EmailVerificationRateLimiter.digest(nonce);
        UUID id = UUID.randomUUID();
        String encrypted = encrypt(id, addresses.getFirst() + "\n" + nonce);
        jdbc.update("UPDATE task_invitations SET delivery_digest=? WHERE id=?", digest, invitationId);
        jdbc.update("""
                INSERT INTO email_outbox(id,user_id,event_type,token_digest,encrypted_payload,expires_at)
                SELECT ?,invited_user_id,'TASK_REVOKED',?,?,clock_timestamp()+interval '7 days'
                FROM task_invitations WHERE id=? AND state='REVOKED'
                """, id, digest, encrypted, invitationId);
    }

    private void enqueue(String type, String address, String token) {
        UUID id = UUID.randomUUID();
        String digest = EmailVerificationRateLimiter.digest(token);
        String table = type.equals("RECOVERY") ? "password_recovery_tokens" : "email_verification_tokens";
        String encrypted = encrypt(id, address + "\n" + token);
        int count = jdbc.update("""
                INSERT INTO email_outbox(id,user_id,event_type,token_digest,encrypted_payload,expires_at)
                SELECT ?,user_id,?,digest,?,expires_at FROM %s
                WHERE digest=? AND target_email=? AND expires_at>clock_timestamp()
                ON CONFLICT(event_type,token_digest) DO NOTHING
                """.formatted(table), id, type, encrypted, digest, address);
        if (count == 0 && !Boolean.TRUE.equals(jdbc.queryForObject(
                "SELECT EXISTS(SELECT 1 FROM email_outbox WHERE event_type=? AND token_digest=?)",
                Boolean.class, type, digest))) throw new IllegalStateException("Email token unavailable");
    }
    private SecretKeySpec secret() {
        byte[] bytes;
        try { bytes = Base64.getDecoder().decode(key); }
        catch (RuntimeException invalid) { throw new IllegalStateException("Email outbox key unavailable"); }
        if (bytes.length != 32) throw new IllegalStateException("Email outbox key unavailable");
        return new SecretKeySpec(bytes, "AES");
    }
    void validateKey() {
        SecretKeySpec candidate = secret();
        if (expectedKeyHash == null || !expectedKeyHash.matches("[0-9a-f]{64}"))
            throw new IllegalStateException("Email key identity reference unavailable");
        try {
            byte[] actual = java.security.MessageDigest.getInstance("SHA-256").digest(candidate.getEncoded());
            byte[] expected = java.util.HexFormat.of().parseHex(expectedKeyHash);
            if (!java.security.MessageDigest.isEqual(actual, expected))
                throw new IllegalStateException("Email key identity mismatch");
        } catch (java.security.NoSuchAlgorithmException unavailable) {
            throw new IllegalStateException("Email key validation unavailable");
        }
    }

    /** Additional read-only ciphertext authentication before queue mutation.
     * Trusted identity is mandatory at construction, even for an empty queue or disabled worker.
     */
    @Transactional(readOnly = true)
    public void validateForWorker() {
        validateKey();
        jdbc.query("SELECT id,encrypted_payload,token_digest FROM email_outbox WHERE encrypted_payload IS NOT NULL",
                (org.springframework.jdbc.core.RowCallbackHandler) row -> {
                    String[] material=decrypt(row.getObject("id",UUID.class),row.getString("encrypted_payload"));
                    if(material.length!=2 || !material[1].matches("[A-Za-z0-9_-]{43}")
                            || !EmailVerificationRateLimiter.digest(material[1]).equals(row.getString("token_digest")))
                        throw new IllegalStateException("Email payload validation failed");
                });
    }

    String encrypt(UUID id, String plaintext) {
        validateKey(); // Defense in depth; no write path can accept format-only trust.
        try {
            byte[] nonce = new byte[12]; random.nextBytes(nonce);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, secret(), new GCMParameterSpec(128, nonce));
            cipher.updateAAD(id.toString().getBytes(StandardCharsets.UTF_8));
            return Base64.getEncoder().encodeToString(nonce) + "." +
                    Base64.getEncoder().encodeToString(cipher.doFinal(plaintext.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception failure) { throw new IllegalStateException("Email encryption unavailable"); }
    }
    String[] decrypt(UUID id, String ciphertext) {
        try {
            String[] parts = ciphertext.split("\\.", 2);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, secret(), new GCMParameterSpec(128, Base64.getDecoder().decode(parts[0])));
            cipher.updateAAD(id.toString().getBytes(StandardCharsets.UTF_8));
            return new String(cipher.doFinal(Base64.getDecoder().decode(parts[1])), StandardCharsets.UTF_8).split("\n", 2);
        } catch (Exception failure) { throw new IllegalStateException("Email decryption unavailable"); }
    }
}
