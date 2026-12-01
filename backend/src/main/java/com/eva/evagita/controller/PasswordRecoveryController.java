package com.eva.evagita.controller;

import com.eva.evagita.service.PasswordRecoveryService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/auth")
public class PasswordRecoveryController {

    private final PasswordRecoveryService recovery;

    public PasswordRecoveryController(PasswordRecoveryService recovery) {
        this.recovery = recovery;
    }

    @PostMapping("/forgot-password")
    public ResponseEntity<Void> forgot(@RequestBody Forgot body, HttpServletRequest request) {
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

    public record Forgot(String email) {
        @Override public String toString() { return "Forgot[redacted]"; }
    }

    public record Reset(String token, String password, String confirmation) {
        @Override public String toString() { return "Reset[redacted]"; }
    }
}
