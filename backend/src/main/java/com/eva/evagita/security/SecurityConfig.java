package com.eva.evagita.security;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.security.web.authentication.HttpStatusEntryPoint;
import org.springframework.http.HttpMethod;
import com.eva.evagita.repository.UserRepository;
import org.springframework.security.web.util.matcher.RequestMatcher;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import jakarta.servlet.http.Cookie;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;
import java.util.Arrays;
import java.util.List;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import com.eva.evagita.security.diagnostics.LogoutTraceFilter;

@Configuration
@EnableWebSecurity
public class SecurityConfig {

    private final JwtService jwtService;
    private final UserRepository userRepository;
    private final AuthCookieProperties authCookieProperties;
    private final List<String> allowedOrigins;

    public SecurityConfig(JwtService jwtService, UserRepository userRepository, ObjectProvider<AuthCookieProperties> authCookieProperties,
                          @Value("${security.cors.allowed-origins:http://127.0.0.1:5173,http://localhost:5173}") String allowedOrigins) {
        this.jwtService = jwtService;
        this.userRepository = userRepository;
        this.authCookieProperties = authCookieProperties.getIfAvailable(AuthCookieProperties::new);
        this.allowedOrigins = Arrays.stream(allowedOrigins.split(","))
                .map(String::trim).filter(origin -> !origin.isBlank()).toList();
    }

    @Bean
    public JwtAuthenticationFilter jwtAuthenticationFilter() {
        return new JwtAuthenticationFilter(jwtService, userRepository, authCookieProperties);
    }

    @Bean
    public LogoutTraceFilter logoutTraceFilter(
            @Value("${evagita.diagnostics.logout-trace.enabled:false}") boolean enabled) {
        return new LogoutTraceFilter(enabled, authCookieProperties.getName());
    }

    @Bean
    public FilterRegistrationBean<LogoutTraceFilter> logoutTraceFilterRegistration(LogoutTraceFilter filter) {
        FilterRegistrationBean<LogoutTraceFilter> registration = new FilterRegistrationBean<>(filter);
        registration.setEnabled(false);
        return registration;
    }

    @Bean
    public AuthenticationManager authenticationManager() {
        return authentication -> authentication;
    }

    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    @Bean
    public SecurityFilterChain securityFilterChain(
            HttpSecurity http,
            JwtAuthenticationFilter jwtAuthenticationFilter,
            LogoutTraceFilter logoutTraceFilter,
            @Value("${management.server.port:-1}") int managementPort,
            @Value("${server.port:8080}") int applicationPort
    ) throws Exception {

        RequestMatcher prometheusPath = PathPatternRequestMatcher.withDefaults()
                .matcher(HttpMethod.GET, "/actuator/prometheus");
        RequestMatcher internalPrometheus = request -> managementPort > 0
                && managementPort != applicationPort
                && request.getLocalPort() == managementPort
                && prometheusPath.matches(request);

        var matcher = PathPatternRequestMatcher.withDefaults();
        RequestMatcher health = new org.springframework.security.web.util.matcher.OrRequestMatcher(
                matcher.matcher(HttpMethod.GET, "/actuator/health"),
                matcher.matcher(HttpMethod.GET, "/actuator/health/**"));
        RequestMatcher internalHealth = request -> health.matches(request)
                && (managementPort <= 0 || managementPort == applicationPort
                    || request.getLocalPort() == managementPort);
        RequestMatcher anonymousCsrf = new org.springframework.security.web.util.matcher.OrRequestMatcher(
                matcher.matcher(HttpMethod.POST, "/api/auth/verify-email"),
                matcher.matcher(HttpMethod.POST, "/api/auth/forgot-password"),
                matcher.matcher(HttpMethod.POST, "/api/auth/reset-password"));
        RequestMatcher legacyBearer = legacyBearerMatcher();

        http
                .cors(cors -> cors.configurationSource(corsConfigurationSource()))
                .csrf(csrf -> csrf
                        .spa()
                        .ignoringRequestMatchers(request -> !anonymousCsrf.matches(request) && legacyBearer.matches(request),
                                request -> request.getMethod().equals("POST")
                                        && (request.getServletPath().equals("/api/auth/login")
                                        || request.getServletPath().equals("/api/users")
                                        || request.getServletPath().equals("/api/auth/logout"))))
                .sessionManagement(session ->
                        session.sessionCreationPolicy(SessionCreationPolicy.STATELESS)
                )
                .exceptionHandling(exception ->
                        exception.authenticationEntryPoint(
                                new HttpStatusEntryPoint(org.springframework.http.HttpStatus.UNAUTHORIZED)
                        ).accessDeniedHandler((request, response, denied) -> response.setStatus(403))
                )
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers(HttpMethod.OPTIONS, "/**").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/auth/login").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/users").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/auth/logout").permitAll()
                        .requestMatchers(anonymousCsrf).permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/auth/csrf").permitAll()
                        .requestMatchers(internalPrometheus).permitAll()
                        .requestMatchers(internalHealth).permitAll()
                        .requestMatchers("/actuator", "/actuator/**", "/api/actuator", "/api/actuator/**").denyAll()
                        .requestMatchers("/api/**").authenticated()
                        .anyRequest().denyAll()
                )
                .addFilterBefore(
                        jwtAuthenticationFilter,
                        UsernamePasswordAuthenticationFilter.class
                )
                .addFilterBefore(
                        logoutTraceFilter,
                        JwtAuthenticationFilter.class
                );

        return http.build();
    }

    @Bean
    public CorsConfigurationSource corsConfigurationSource() {
        CorsConfiguration configuration = new CorsConfiguration();
        configuration.setAllowedOrigins(allowedOrigins);
        configuration.setAllowedMethods(List.of("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"));
        configuration.setAllowedHeaders(List.of("Content-Type", "X-XSRF-TOKEN"));
        configuration.setAllowCredentials(true);
        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/api/**", configuration);
        return source;
    }

    private RequestMatcher legacyBearerMatcher() {
        return request -> {
            String authorization = request.getHeader("Authorization");
            if (authorization != null && authorization.startsWith("Bearer ")) return true;
            if (request.getCookies() == null) return true;
            for (Cookie cookie : request.getCookies()) {
                if (authCookieProperties.getName().equals(cookie.getName())) return false;
            }
            return true;
        };
    }
}
