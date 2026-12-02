package com.eva.evagita.controller;

import com.eva.evagita.service.PasswordRecoveryService;
import com.eva.evagita.service.EmailVerificationRateLimiter;
import com.eva.evagita.security.SmartCaptchaProperties;
import com.eva.evagita.security.SmartCaptchaVerifier;
import com.eva.evagita.security.SmartCaptchaVerificationStatus;
import java.util.Map;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/auth")
public class PasswordRecoveryController {

    private final PasswordRecoveryService recovery;

    private final SmartCaptchaProperties captcha;
    private final SmartCaptchaVerifier verifier;
    private final EmailVerificationRateLimiter rate;

    public PasswordRecoveryController(PasswordRecoveryService recovery, SmartCaptchaProperties captcha,
            SmartCaptchaVerifier verifier, EmailVerificationRateLimiter rate) {
        this.recovery = recovery;
        this.captcha = captcha;
        this.verifier = verifier;
        this.rate = rate;
    }

    @PostMapping("/forgot-password")
    public ResponseEntity<?> forgot(@RequestBody Forgot body, HttpServletRequest request) {
        if (captcha.isRecoveryEnabled()) {
            if (body.captchaToken() == null || body.captchaToken().isBlank())
                return ResponseEntity.status(428).body(Map.of("code", "CAPTCHA_REQUIRED"));
            if (body.captchaToken().length() > 8192)
                return ResponseEntity.badRequest().body(Map.of("code", "CAPTCHA_INVALID"));
            rate.acquireRecoveryCaptcha(request.getRemoteAddr());
            var result = verifier.verify(body.captchaToken(), request.getRemoteAddr());
            if (result == SmartCaptchaVerificationStatus.UNAVAILABLE)
                return ResponseEntity.status(503).body(Map.of("code", "CAPTCHA_UNAVAILABLE"));
            if (result != SmartCaptchaVerificationStatus.VERIFIED)
                return ResponseEntity.badRequest().body(Map.of("code", "CAPTCHA_INVALID"));
        }
        recovery.request(body.email(), request.getRemoteAddr());
        return ResponseEntity.accepted().build();
    }

    @PostMapping("/reset-password")
    public ResponseEntity<Void> reset(@RequestBody Reset body, HttpServletRequest request) {
        recovery.reset(body.token(), body.password(), body.confirmation(), request.getRemoteAddr());
        return ResponseEntity.noContent().build();
    }

    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity<Void> expectedError(ResponseStatusException failure) {
        return ResponseEntity.status(failure.getStatusCode()).build();
    }

    public record Forgot(String email, String captchaToken) {
        @Override public String toString() { return "Forgot[redacted]"; }
    }

    public record Reset(String token, String password, String confirmation) {
        @Override public String toString() { return "Reset[redacted]"; }
    }
}
