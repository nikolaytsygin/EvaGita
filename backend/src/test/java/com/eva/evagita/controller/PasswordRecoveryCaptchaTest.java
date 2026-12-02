package com.eva.evagita.controller;

import com.eva.evagita.security.*;
import com.eva.evagita.service.*;
import jakarta.servlet.http.HttpServletRequest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class PasswordRecoveryCaptchaTest {
    private final PasswordRecoveryService recovery = mock(PasswordRecoveryService.class);
    private final SmartCaptchaProperties properties = new SmartCaptchaProperties();
    private final SmartCaptchaVerifier verifier = mock(SmartCaptchaVerifier.class);
    private final HttpServletRequest request = mock(HttpServletRequest.class);
    private PasswordRecoveryController controller;

    @BeforeEach void setup() {
        properties.setRecoveryEnabled(true);
        when(request.getRemoteAddr()).thenReturn("127.0.0.1");
        controller = new PasswordRecoveryController(recovery, properties, verifier, new EmailVerificationRateLimiter());
    }
    @Test void missingTokenCannotIssueEmail() {
        var response = controller.forgot(new PasswordRecoveryController.Forgot("test@example.invalid", null), request);
        assertThat(response.getStatusCode().value()).isEqualTo(428);
        verifyNoInteractions(recovery, verifier);
    }
    @Test void invalidTokenCannotIssueEmail() {
        when(verifier.verify("invalid", "127.0.0.1")).thenReturn(SmartCaptchaVerificationStatus.REJECTED);
        assertThat(controller.forgot(new PasswordRecoveryController.Forgot("test@example.invalid", "invalid"), request).getStatusCode().value()).isEqualTo(400);
        verifyNoInteractions(recovery);
    }
    @Test void unavailableProviderFailsClosed() {
        when(verifier.verify("token", "127.0.0.1")).thenReturn(SmartCaptchaVerificationStatus.UNAVAILABLE);
        assertThat(controller.forgot(new PasswordRecoveryController.Forgot("test@example.invalid", "token"), request).getStatusCode().value()).isEqualTo(503);
        verifyNoInteractions(recovery);
    }
    @Test void verifiedTokenReachesExistingRecoveryFlow() {
        when(verifier.verify("valid", "127.0.0.1")).thenReturn(SmartCaptchaVerificationStatus.VERIFIED);
        assertThat(controller.forgot(new PasswordRecoveryController.Forgot("test@example.invalid", "valid"), request).getStatusCode().value()).isEqualTo(202);
        verify(recovery).request("test@example.invalid", "127.0.0.1");
    }
    @Test void oversizedTokenNeverContactsProvider() {
        assertThat(controller.forgot(new PasswordRecoveryController.Forgot("test@example.invalid", "x".repeat(8193)), request).getStatusCode().value()).isEqualTo(400);
        verifyNoInteractions(recovery, verifier);
    }
    @Test void providerCallsAreRateLimited() {
        when(verifier.verify("bad", "127.0.0.1")).thenReturn(SmartCaptchaVerificationStatus.REJECTED);
        for (int i=0;i<15;i++) controller.forgot(new PasswordRecoveryController.Forgot("test@example.invalid", "bad"), request);
        assertThatThrownBy(() -> controller.forgot(new PasswordRecoveryController.Forgot("test@example.invalid", "bad"), request)).isInstanceOf(ResponseStatusException.class).satisfies(e -> assertThat(((ResponseStatusException)e).getStatusCode().value()).isEqualTo(429));
        verify(verifier,times(15)).verify("bad", "127.0.0.1");
        verifyNoInteractions(recovery);
    }
    @Test void recoveryOnlyConfigurationRequiresSecretAndDoesNotEnableLogin() {
        assertThat(properties.isEnabled()).isFalse();
        assertThatThrownBy(() -> new YandexSmartCaptchaVerifier(properties,mock(SmartCaptchaHttpClient.class))).isInstanceOf(IllegalStateException.class);
        properties.setServerKey("test-only");properties.setAllowedHosts("evagita.ru");
        var http = mock(SmartCaptchaHttpClient.class);
        when(http.validate("test-only","valid","127.0.0.1")).thenReturn(new SmartCaptchaResponse("ok","evagita.ru"));
        assertThat(new YandexSmartCaptchaVerifier(properties,http).verify("valid","127.0.0.1")).isEqualTo(SmartCaptchaVerificationStatus.VERIFIED);
        when(http.validate("test-only","valid","127.0.0.1")).thenReturn(new SmartCaptchaResponse("ok","untrusted.invalid"));
        assertThat(new YandexSmartCaptchaVerifier(properties,http).verify("valid","127.0.0.1")).isEqualTo(SmartCaptchaVerificationStatus.REJECTED);
    }
}
