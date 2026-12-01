package com.eva.evagita.controller;

import com.eva.evagita.dto.LoginRequest;
import com.eva.evagita.model.User;
import com.eva.evagita.security.JwtService;
import com.eva.evagita.security.LoginRateLimiter;
import com.eva.evagita.security.SmartCaptchaProperties;
import com.eva.evagita.security.SmartCaptchaVerificationStatus;
import com.eva.evagita.security.SmartCaptchaVerifier;
import com.eva.evagita.security.AuthCookieProperties;
import com.eva.evagita.service.AuthenticationService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.http.ResponseCookie;
import org.springframework.security.core.Authentication;

import java.util.Map;

@RestController
@RequestMapping("/api/auth")
public class AuthController {

    private final AuthenticationService authenticationService;
    private final JwtService jwtService;
    private final LoginRateLimiter loginRateLimiter;
    private final SmartCaptchaProperties smartCaptchaProperties;
    private final SmartCaptchaVerifier smartCaptchaVerifier;
    private final AuthCookieProperties authCookieProperties;

    public AuthController(
            AuthenticationService authenticationService,
            JwtService jwtService,
            LoginRateLimiter loginRateLimiter,
            SmartCaptchaProperties smartCaptchaProperties,
            SmartCaptchaVerifier smartCaptchaVerifier,
            ObjectProvider<AuthCookieProperties> authCookieProperties
    ) {
        this.authenticationService = authenticationService;
        this.jwtService = jwtService;
        this.loginRateLimiter = loginRateLimiter;
        this.smartCaptchaProperties = smartCaptchaProperties;
        this.smartCaptchaVerifier = smartCaptchaVerifier;
        this.authCookieProperties = authCookieProperties.getIfAvailable(AuthCookieProperties::new);
    }

    @PostMapping("/login")
    public ResponseEntity<?> login(
            @Valid @RequestBody LoginRequest request,
            HttpServletRequest httpRequest
    ) {
        String email = LoginRateLimiter.normalizeEmail(request.getEmail());
        String clientIp = httpRequest.getRemoteAddr();

        boolean captchaRequired = smartCaptchaProperties.isEnabled()
                && loginRateLimiter.requiresCaptcha(email);
        if (captchaRequired && (request.getCaptchaToken() == null
                || request.getCaptchaToken().isBlank())) {
            return ResponseEntity
                    .status(HttpStatus.PRECONDITION_REQUIRED)
                    .body(Map.of(
                            "code", "CAPTCHA_REQUIRED",
                            "message", "Additional verification is required"
                    ));
        }

        if (!loginRateLimiter.tryAcquire(email, clientIp)) {
            return ResponseEntity
                    .status(HttpStatus.TOO_MANY_REQUESTS)
                    .body(Map.of("message", "Too many login attempts"));
        }

        if (captchaRequired) {
            SmartCaptchaVerificationStatus captchaStatus = smartCaptchaVerifier.verify(
                    request.getCaptchaToken(),
                    clientIp
            );
            if (captchaStatus == SmartCaptchaVerificationStatus.UNAVAILABLE) {
                return ResponseEntity
                        .status(HttpStatus.SERVICE_UNAVAILABLE)
                        .body(Map.of(
                                "code", "CAPTCHA_UNAVAILABLE",
                                "message", "Additional verification is temporarily unavailable"
                        ));
            }
            if (captchaStatus != SmartCaptchaVerificationStatus.VERIFIED) {
                return ResponseEntity
                        .status(HttpStatus.UNAUTHORIZED)
                        .body(Map.of(
                                "code", "CAPTCHA_INVALID",
                                "message", "Additional verification failed"
                        ));
            }
        }

        User user = authenticationService
                .authenticate(email, request.getPassword())
                .orElse(null);

        if (user == null) {
            loginRateLimiter.recordFailure(email, clientIp);
            return ResponseEntity
                    .status(HttpStatus.UNAUTHORIZED)
                    .body(Map.of("message", "Invalid email or password"));
        }

        loginRateLimiter.recordSuccess(email, clientIp);
        String token = jwtService.generateToken(user);

        ResponseCookie cookie = authCookie(token, authCookieProperties.getMaxAgeSeconds());
        return ResponseEntity.ok()
                .header("Set-Cookie", cookie.toString())
                .body(authProfile(user));
    }

    @GetMapping("/me")
    public ResponseEntity<?> me(Authentication authentication) {
        if (authentication == null || !authentication.isAuthenticated()
                || authentication instanceof org.springframework.security.authentication.AnonymousAuthenticationToken) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        }
        String username = authentication.getName();
        if (username == null || username.isBlank()) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        }
        return authenticationService.findUser(username)
                .map(user -> ResponseEntity.ok(authProfile(user)))
                .orElseGet(() -> ResponseEntity.status(HttpStatus.UNAUTHORIZED).build());
    }

    private Map<String, Object> authProfile(User user) {
        var profile = new java.util.LinkedHashMap<String, Object>();
        profile.put("id", user.getId());
        profile.put("username", user.getUsername());
        profile.put("email", user.getEmail());
        profile.put("emailVerified", user.isEmailVerified());
        profile.put("pendingEmail", user.getPendingEmail());
        return profile;
    }

    @GetMapping("/csrf")
    public Map<String, String> csrf(CsrfToken token) {
        return Map.of("token", token.getToken());
    }

    @PostMapping("/logout")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public ResponseEntity<Void> logout(Authentication authentication) {
        if (authentication != null && authentication.isAuthenticated()) {
            authenticationService.revokeTokens(authentication.getName());
        }

        return ResponseEntity.noContent()
                .header("Set-Cookie", authCookie("", 0).toString())
                .build();
    }

    private ResponseCookie authCookie(String value, long maxAge) {
        return ResponseCookie.from(authCookieProperties.getName(), value)
                .httpOnly(true)
                .secure(authCookieProperties.isSecure())
                .sameSite(authCookieProperties.getSameSite())
                .path(authCookieProperties.getPath())
                .maxAge(maxAge)
                .build();
    }
}
