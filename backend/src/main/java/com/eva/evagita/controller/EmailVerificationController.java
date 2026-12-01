package com.eva.evagita.controller;

import com.eva.evagita.service.EmailVerificationService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
public class EmailVerificationController {

    private final EmailVerificationService service;

    public EmailVerificationController(EmailVerificationService service) {
        this.service = service;
    }

    @PostMapping("/api/users/me/email-verification")
    public ResponseEntity<Void> request(Authentication authentication, HttpServletRequest request) {
        service.request(authentication.getName(), false, null, request.getRemoteAddr());
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/api/users/me/pending-email-verification")
    public ResponseEntity<Void> requestPending(Authentication authentication, HttpServletRequest request) {
        service.request(authentication.getName(), true, null, request.getRemoteAddr());
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/api/users/me/email-change")
    public ResponseEntity<Void> change(@Valid @RequestBody EmailChange body,
            Authentication authentication, HttpServletRequest request) {
        service.request(authentication.getName(), true, body.email(), request.getRemoteAddr());
        return ResponseEntity.noContent().build();
    }

    public record EmailChange(@Email @NotBlank @Size(max = 255) String email) {}

    @PostMapping("/api/auth/verify-email")
    public ResponseEntity<Void> confirm(@Valid @RequestBody Confirmation body,
            Authentication authentication, HttpServletRequest request) {
        service.confirm(body.token(), request.getRemoteAddr(),
                authentication == null ? null : authentication.getName());
        return ResponseEntity.noContent().build();
    }

    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity<Void> expectedError(ResponseStatusException failure) {
        return ResponseEntity.status(failure.getStatusCode()).build();
    }

    public record Confirmation(@NotBlank @Size(max = 43) String token) {
        @Override
        public String toString() {
            return "Confirmation[redacted]";
        }
    }
}
