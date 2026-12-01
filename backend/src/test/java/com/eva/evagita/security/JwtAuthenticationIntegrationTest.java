package com.eva.evagita.security;

import com.eva.evagita.PostgresIntegrationTest;
import io.jsonwebtoken.Jwts;
import jakarta.servlet.http.Cookie;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import io.jsonwebtoken.security.Keys;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.boot.micrometer.metrics.test.autoconfigure.AutoConfigureMetrics;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import com.eva.evagita.model.User;
import com.eva.evagita.repository.UserRepository;
import com.eva.evagita.repository.NotificationRepository;
import com.eva.evagita.repository.ProjectRepository;
import com.eva.evagita.repository.TagRepository;
import com.eva.evagita.repository.TaskRepository;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.Date;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "management.server.port=9091", "management.server.address=127.0.0.1",
        "management.endpoint.health.probes.enabled=true"
})
@AutoConfigureMetrics
class JwtAuthenticationIntegrationTest extends com.eva.evagita.EmailRegistrationIntegrationFixture {

    private static final String SECRET =
            "EvaGitaJwtSecretKeyForDevelopmentOnly_ChangeThisToAStrongSecretKey_2026";

    @LocalServerPort
    private int applicationPort;

    @Autowired
    private WebApplicationContext webApplicationContext;

    @Autowired
    private JwtService jwtService;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private NotificationRepository notificationRepository;

    @Autowired
    private TaskRepository taskRepository;

    @Autowired
    private ProjectRepository projectRepository;

    @Autowired
    private TagRepository tagRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    private MockMvc mockMvc;
    private User testUser;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders
                .webAppContextSetup(webApplicationContext)
                .apply(springSecurity())
                .build();

        notificationRepository.deleteAll();
        notificationRepository.flush();
        taskRepository.deleteAll();
        taskRepository.flush();
        projectRepository.deleteAll();
        projectRepository.flush();
        tagRepository.deleteAll();
        tagRepository.flush();
        userRepository.deleteAll();
        userRepository.flush();
        testUser = userRepository.save(new User(
                "header-test-user",
                "header-test@example.com",
                passwordEncoder.encode("test-password")
        ));
    }

    @Test
    void anonymousProfileUsesControlledUnauthorizedResponse() throws Exception {
        mockMvc.perform(get("/api/auth/me")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/auth/me").cookie(new Cookie("EVAGITA_AUTH", "invalid.jwt.token")))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/auth/me").cookie(loginCookie())).andExpect(status().isOk())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers
                        .jsonPath("$.emailVerified").value(false));
    }

    @Test
    void shouldReturn401ForExpiredJwt() throws Exception {
        SecretKey key = Keys.hmacShaKeyFor(
                SECRET.getBytes(StandardCharsets.UTF_8)
        );

        Date now = new Date();

        String expiredToken = Jwts.builder()
                .subject("testuser")
                .issuedAt(new Date(now.getTime() - 2000))
                .expiration(new Date(now.getTime() - 1000))
                .signWith(key)
                .compact();

        mockMvc.perform(get("/api/tasks")
                        .header("Authorization", "Bearer " + expiredToken))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void shouldReturn401ForInvalidJwt() throws Exception {
        String invalidToken = "this.is.not.a.valid.jwt";

        mockMvc.perform(get("/api/tasks")
                        .header("Authorization", "Bearer " + invalidToken))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void shouldAllowPrometheusMetricsEndpointForInternalScrape() throws Exception {
        try (HttpClient client = HttpClient.newHttpClient()) {
            var metrics = request(client, 9091, "/actuator/prometheus");
            assertThat(metrics.statusCode()).isEqualTo(200);
            assertThat(metrics.body()).contains("jvm_memory_used_bytes");
            assertThat(request(client, applicationPort, "/actuator/prometheus").statusCode()).isEqualTo(401);
            assertThat(request(client, applicationPort, "/api/tasks").statusCode()).isEqualTo(401);
            assertThat(request(client, applicationPort, "/api/auth/me").statusCode()).isEqualTo(401);
            var authenticatedDiagnostics = HttpRequest.newBuilder(
                            URI.create("http://127.0.0.1:" + applicationPort + "/actuator/env"))
                    .header("Authorization", "Bearer " + jwtService.generateToken(testUser))
                    .build();
            assertThat(client.send(authenticatedDiagnostics, HttpResponse.BodyHandlers.discarding())
                    .statusCode()).isIn(401, 403);
            for (String path : new String[]{"/actuator/health", "/actuator/health/readiness",
                    "/actuator/health/liveness"}) {
                assertThat(request(client, 9091, path).statusCode()).as(path).isEqualTo(200);
            }
            for (String path : new String[]{"/actuator/health", "/actuator/env", "/api/actuator/health", "/api/actuator/env"}) {
                assertThat(request(client, applicationPort, path).statusCode()).as(path).isEqualTo(401);
            }
            for (String path : new String[]{"/actuator/env", "/actuator/beans", "/actuator/metrics"}) {
                assertThat(request(client, 9091, path).statusCode()).as(path).isEqualTo(401);
            }
        }
    }

    private HttpResponse<String> request(HttpClient client, int port, String path) throws Exception {
        return client.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path)).build(),
                HttpResponse.BodyHandlers.ofString());
    }

    @Test
    void shouldAuthenticateAuthorizationBearerHeader() throws Exception {
        String token = jwtService.generateToken(testUser);

        mockMvc.perform(get("/api/users/me")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk());
    }

    @Test
    void shouldRejectLegacyCustomAuthorizationHeader() throws Exception {
        String token = jwtService.generateToken(testUser);

        mockMvc.perform(get("/api/users/me")
                        .header("X-EvaGita-Authorization", "Bearer " + token))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void shouldRejectUnknownRouteByDefault() throws Exception {
        mockMvc.perform(get("/unknown-route"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void shouldExposeOnlyHealthActuatorEndpoint() throws Exception {
        mockMvc.perform(get("/actuator/info"))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(get("/actuator/env"))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(get("/actuator/beans"))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(get("/actuator/metrics"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void shouldAllowLogoutWithoutJwt() throws Exception {
        mockMvc.perform(post("/api/auth/logout"))
                .andExpect(status().isNoContent());
    }

    @Test
    void shouldAllowLogoutWithExpiredOrInvalidJwt() throws Exception {
        mockMvc.perform(post("/api/auth/logout")
                        .header("Authorization", "Bearer expired.jwt.token"))
                .andExpect(status().isNoContent());
    }

    @Test
    void cookieLogoutRevokesOldJwtAndNewLoginRestoresAccess() throws Exception {
        Cookie original = loginCookie();
        mockMvc.perform(get("/api/tasks").cookie(original)).andExpect(status().isOk());

        mockMvc.perform(post("/api/auth/logout").cookie(original).with(csrf()))
                .andExpect(status().isNoContent())
                .andExpect(result -> assertThat(result.getResponse().getHeader("Set-Cookie"))
                        .contains(original.getName() + "=;", "Max-Age=0", "Path=/", "HttpOnly", "SameSite=Lax"));

        assertRevoked(original.getValue());
        mockMvc.perform(get("/api/auth/me").cookie(original)).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/tasks").cookie(loginCookie())).andExpect(status().isOk());
        assertRevoked(original.getValue());
    }

    @Test
    void bearerLogoutRevokesPreviouslyIssuedJwt() throws Exception {
        String token = jwtService.generateToken(testUser);
        mockMvc.perform(get("/api/tasks").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/auth/logout").header("Authorization", "Bearer " + token))
                .andExpect(status().isNoContent());
        assertRevoked(token);
    }

    @Test
    void expiredCookieLogoutStillClearsCookie() throws Exception {
        long now = System.currentTimeMillis();
        String token = Jwts.builder()
                .subject(testUser.getUsername())
                .issuedAt(new Date(now - 120_000))
                .expiration(new Date(now - 60_000))
                .signWith(Keys.hmacShaKeyFor(SECRET.getBytes(StandardCharsets.UTF_8)))
                .compact();
        mockMvc.perform(post("/api/auth/logout").cookie(new Cookie("EVAGITA_AUTH", token)).with(csrf()))
                .andExpect(status().isNoContent())
                .andExpect(result -> assertThat(result.getResponse().getHeader("Set-Cookie"))
                        .contains("EVAGITA_AUTH=;", "Max-Age=0"));
    }

    @Test
    void cookieAuthenticatedTaskMutationStillRequiresCsrf() throws Exception {
        mockMvc.perform(post("/api/tasks").cookie(loginCookie()))
                .andExpect(status().isForbidden());
    }

    @Test
    void registrationAndPasswordChangeEncodeBcryptShapedInputAndRevokeJwt() throws Exception {
        String initial = passwordEncoder.encode("registration seed");
        String replacement = passwordEncoder.encode("replacement seed");
        String email = "strict@example.invalid";
        mockMvc.perform(post("/api/users").contentType(MediaType.APPLICATION_JSON).content("""
                {"email":"%s","username":"strict-user","password":"%s"}
                """.formatted(email, initial))).andExpect(status().isCreated());

        assertThat(emailFixtureJdbc.queryForObject("SELECT count(*) FROM email_outbox", Integer.class)).isEqualTo(1);
        User before = userRepository.findByEmail(email).orElseThrow();
        assertThat(before.getPassword()).isNotEqualTo(initial);
        assertThat(passwordEncoder.matches(initial, before.getPassword())).isTrue();
        Cookie cookie = strictLogin(email, initial).andExpect(status().isOk())
                .andReturn().getResponse().getCookie("EVAGITA_AUTH");
        mockMvc.perform(get("/api/auth/me").cookie(cookie)).andExpect(status().isOk())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers
                        .jsonPath("$.emailVerified").value(false));

        var change = org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                .put("/api/users/me/password").cookie(cookie).with(csrf()).contentType(MediaType.APPLICATION_JSON);
        mockMvc.perform(change.content("""
                {"currentPassword":"incorrect","newPassword":"%s"}
                """.formatted(replacement))).andExpect(status().isBadRequest());
        assertThat(userRepository.findById(before.getId()).orElseThrow().getPassword())
                .isEqualTo(before.getPassword());
        mockMvc.perform(change.content("""
                {"currentPassword":"%s","newPassword":"%s"}
                """.formatted(initial, replacement))).andExpect(status().isNoContent());

        User after = userRepository.findById(before.getId()).orElseThrow();
        assertThat(after.getTokenVersion()).isEqualTo(before.getTokenVersion() + 1);
        assertThat(after.getPassword()).isNotEqualTo(replacement);
        assertThat(passwordEncoder.matches(replacement, after.getPassword())).isTrue();
        mockMvc.perform(get("/api/auth/me").cookie(cookie)).andExpect(status().isUnauthorized());
        strictLogin(email, initial).andExpect(status().isUnauthorized());
        strictLogin(email, replacement).andExpect(status().isOk());
    }

    @Test
    void unsupportedAndMissingAccountsHaveSameLoginFailure() throws Exception {
        String email = "legacy-strict@example.invalid";
        String marker = "{unknown}fixture";
        User legacy = userRepository.save(new User("legacy-strict", email, marker));
        String rejected = strictLogin(email, marker).andExpect(status().isUnauthorized())
                .andReturn().getResponse().getContentAsString();
        String missing = strictLogin("missing-strict@example.invalid", marker)
                .andExpect(status().isUnauthorized()).andReturn().getResponse().getContentAsString();
        assertThat(rejected).contains("Invalid email or password").isEqualTo(missing);
        assertThat(userRepository.findById(legacy.getId()).orElseThrow().getPassword()).isEqualTo(marker);
    }

    @Autowired
    private com.eva.evagita.service.UserService userService;

    @Test
    void concurrentPasswordChangesWithSameCurrentPasswordCanOnlySucceedOnce() throws Exception {
        var start = new java.util.concurrent.CountDownLatch(1);
        try (var executor = java.util.concurrent.Executors.newFixedThreadPool(2)) {
            var first = executor.submit(() -> changeAfter(start, "replacement-one"));
            var second = executor.submit(() -> changeAfter(start, "replacement-two"));
            start.countDown();
            boolean firstWon = first.get(15, java.util.concurrent.TimeUnit.SECONDS);
            boolean secondWon = second.get(15, java.util.concurrent.TimeUnit.SECONDS);
            assertThat(firstWon).isNotEqualTo(secondWon);
            User saved = userRepository.findById(testUser.getId()).orElseThrow();
            assertThat(saved.getTokenVersion()).isEqualTo(testUser.getTokenVersion() + 1);
            assertThat(passwordEncoder.matches(firstWon ? "replacement-one" : "replacement-two",
                    saved.getPassword())).isTrue();
        }
    }

    private boolean changeAfter(java.util.concurrent.CountDownLatch start, String replacement) throws InterruptedException {
        start.await();
        try {
            userService.changePassword(testUser.getUsername(), "test-password", replacement);
            return true;
        } catch (IllegalArgumentException rejected) {
            assertThat(rejected).hasMessage("Current password is incorrect");
            return false;
        }
    }

    private org.springframework.test.web.servlet.ResultActions strictLogin(String email, String password)
            throws Exception {
        return mockMvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON).content("""
                {"email":"%s","password":"%s"}
                """.formatted(email, password)));
    }

    private Cookie loginCookie() throws Exception {
        return mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"header-test@example.com","password":"test-password"}
                                """))
                .andExpect(status().isOk())
                .andReturn().getResponse().getCookie("EVAGITA_AUTH");
    }

    private void assertRevoked(String token) throws Exception {
        mockMvc.perform(get("/api/tasks").header("Authorization", "Bearer " + token))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void shouldAllowRepeatedLogout() throws Exception {
        mockMvc.perform(post("/api/auth/logout"))
                .andExpect(status().isNoContent());

        mockMvc.perform(post("/api/auth/logout"))
                .andExpect(status().isNoContent());
    }
}
