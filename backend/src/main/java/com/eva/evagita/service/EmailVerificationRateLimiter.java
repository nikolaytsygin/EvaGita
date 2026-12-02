package com.eva.evagita.service;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.Map;

@Component
public class EmailVerificationRateLimiter {

    private static final long WINDOW_MILLIS = 60_000;
    private final Map<String, Integer> counts = new HashMap<>();
    private long window;

    public void acquireRecoveryCaptcha(String ip) {
        acquire("recovery-captcha-ip:" + ip, 15);
    }

    synchronized void acquire(String key, int limit) {
        long currentWindow = System.currentTimeMillis() / WINDOW_MILLIS;
        if (currentWindow != window) {
            counts.clear();
            window = currentWindow;
        }
        if (counts.getOrDefault(key, 0) >= limit
                || (!counts.containsKey(key) && counts.size() >= 10_000)) {
            throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS);
        }
        counts.merge(key, 1, Integer::sum);
    }

    static String digest(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 unavailable", impossible);
        }
    }
}
