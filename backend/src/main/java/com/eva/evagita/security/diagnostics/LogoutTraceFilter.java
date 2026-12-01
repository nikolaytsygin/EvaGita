package com.eva.evagita.security.diagnostics;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.UUID;

public class LogoutTraceFilter extends OncePerRequestFilter {
    public static final String DIAGNOSTIC_ID_ATTRIBUTE = "EVAGITA_DIAGNOSTIC_ID";
    public static final String DIAGNOSTIC_HEADER = "X-EvaGita-Diagnostic-Id";
    private static final Logger log = LoggerFactory.getLogger(LogoutTraceFilter.class);
    private final boolean enabled;
    private final String authCookieName;

    public LogoutTraceFilter(boolean enabled, String authCookieName) {
        this.enabled = enabled;
        this.authCookieName = authCookieName;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        if (!enabled) {
            filterChain.doFilter(request, response);
            return;
        }
        String diagnosticId = safeDiagnosticId(request.getHeader(DIAGNOSTIC_HEADER));
        request.setAttribute(DIAGNOSTIC_ID_ATTRIBUTE, diagnosticId);
        long started = System.nanoTime();
        log.info("LOGOUT_TRACE_REQUEST_RECEIVED correlationId={} method={} uri={} origin={} authCookiePresent={} csrfCookiePresent={} csrfHeaderPresent={} authorizationHeaderPresent={}",
                diagnosticId, request.getMethod(), request.getRequestURI(), request.getHeader("Origin"),
                hasCookie(request, authCookieName), hasCookie(request, "XSRF-TOKEN"),
                request.getHeader("X-XSRF-TOKEN") != null, request.getHeader("Authorization") != null);
        try {
            filterChain.doFilter(request, response);
        } finally {
            log.info("LOGOUT_TRACE_REQUEST_COMPLETED correlationId={} method={} uri={} status={} durationMs={}",
                    diagnosticId, request.getMethod(), request.getRequestURI(), response.getStatus(),
                    (System.nanoTime() - started) / 1_000_000);
        }
    }

    private boolean hasCookie(HttpServletRequest request, String name) {
        if (request.getCookies() == null) return false;
        for (Cookie cookie : request.getCookies()) if (name.equals(cookie.getName())) return true;
        return false;
    }

    private String safeDiagnosticId(String supplied) {
        if (supplied != null && supplied.length() <= 100 && supplied.matches("[A-Za-z0-9._-]+")) {
            return supplied;
        }
        return "generated-" + UUID.randomUUID();
    }
}
