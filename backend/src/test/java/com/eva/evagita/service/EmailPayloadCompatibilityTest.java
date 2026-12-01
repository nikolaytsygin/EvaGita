package com.eva.evagita.service;

import com.eva.evagita.SyntheticEmailKeys;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.UUID;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;

class EmailPayloadCompatibilityTest {
    @Test void independentlyProducedPreGuardPayloadRemainsReadableWithoutReEncryption() throws Exception {
        byte[] keyBytes = new java.security.SecureRandom().generateSeed(32);
        String key = Base64.getEncoder().encodeToString(keyBytes);
        UUID id = UUID.randomUUID();
        byte[] nonce = new java.security.SecureRandom().generateSeed(12);
        String original = "fixture@example.invalid\n" + Base64.getUrlEncoder().withoutPadding()
            .encodeToString(new java.security.SecureRandom().generateSeed(32));
        // Pre-guard wire format: 12-byte nonce, AES/GCM/128-bit tag, UUID AAD, newline-separated fields.
        Cipher legacy = Cipher.getInstance("AES/GCM/NoPadding");
        legacy.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(keyBytes, "AES"), new GCMParameterSpec(128, nonce));
        legacy.updateAAD(id.toString().getBytes(StandardCharsets.UTF_8));
        String payload = Base64.getEncoder().encodeToString(nonce) + "." +
            Base64.getEncoder().encodeToString(legacy.doFinal(original.getBytes(StandardCharsets.UTF_8)));
        EmailOutbox guarded = new EmailOutbox(null, key, SyntheticEmailKeys.fingerprint(key));
        assertThat(String.join("\n", guarded.decrypt(id, payload)).equals(original)).isTrue();
        assertThatThrownBy(() -> guarded.decrypt(UUID.randomUUID(), payload))
            .isInstanceOf(IllegalStateException.class).hasMessage("Email decryption unavailable");
    }
}
