package com.eva.evagita.security;

import com.eva.evagita.EmailRegistrationIntegrationFixture;
import com.eva.evagita.model.User;
import com.eva.evagita.repository.UserRepository;
import java.net.URI;
import java.net.http.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.security.crypto.password.PasswordEncoder;
import static org.assertj.core.api.Assertions.assertThat;

/** Real HTTP cookie/header exchange, no SecurityMockMvc csrf postprocessor.
 * Secure cookies are separately checked through HTTPS in the release browser rehearsal.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "security.auth.cookie.secure=false")
class RealCookieCsrfIntegrationTest extends EmailRegistrationIntegrationFixture {
    @LocalServerPort int applicationPort;
    @Autowired UserRepository users;
    @Autowired PasswordEncoder passwords;

    @Test
    void realCookieCsrfHeaderSurvivesAuthenticatedReadsAndRepeatedWrites() throws Exception {
        users.saveAndFlush(new User("header-test-user", "header-test@example.com", passwords.encode("test-password")));
        var cookies = new java.net.CookieManager(null, java.net.CookiePolicy.ACCEPT_ALL);
        try (HttpClient client = HttpClient.newBuilder().cookieHandler(cookies).build()) {
            String base = "http://127.0.0.1:" + applicationPort;
            var login = HttpRequest.newBuilder(URI.create(base + "/api/auth/login"))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(
                            "{\"email\":\"header-test@example.com\",\"password\":\"test-password\"}"))
                    .build();
            assertThat(client.send(login, HttpResponse.BodyHandlers.discarding()).statusCode()).isEqualTo(200);
            cookies.getCookieStore().getCookies().forEach(cookie -> cookie.setVersion(0));
            assertThat(client.send(HttpRequest.newBuilder(URI.create(base + "/api/auth/csrf")).build(), HttpResponse.BodyHandlers.discarding()).statusCode()).isEqualTo(200);
            assertThat(client.send(HttpRequest.newBuilder(URI.create(base + "/api/auth/me")).build(), HttpResponse.BodyHandlers.discarding()).statusCode()).isEqualTo(200);
            for (String mode : new String[]{"missing", "wrong", "valid", "valid"}) {
                var write = HttpRequest.newBuilder(URI.create(base + "/api/projects"))
                        .header("Content-Type", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofString("{\"name\":\"real CSRF regression\"}"));
                if (!mode.equals("missing")) {
                    String token = cookies.getCookieStore().getCookies().stream()
                            .filter(cookie -> cookie.getName().equals("XSRF-TOKEN"))
                            .map(java.net.HttpCookie::getValue).findFirst().orElseThrow();
                    write.header("X-XSRF-TOKEN", mode.equals("wrong") ? "invalid" : token);
                }
                assertThat(client.send(write.build(), HttpResponse.BodyHandlers.discarding()).statusCode())
                        .as("Cookie CSRF header mode %s", mode).isEqualTo(mode.equals("valid") ? 201 : 403);
            }
        }
    }

}
