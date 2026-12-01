package com.eva.evagita.security;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

@Component
@ConfigurationProperties(prefix = "security.auth.cookie")
public class AuthCookieProperties {
    private String name = "EVAGITA_AUTH";
    private boolean secure = true;
    private String sameSite = "Lax";
    private String path = "/";
    private long maxAgeSeconds = 86400;

    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public boolean isSecure() { return secure; }
    public void setSecure(boolean secure) { this.secure = secure; }
    public String getSameSite() { return sameSite; }
    public void setSameSite(String sameSite) { this.sameSite = sameSite; }
    public String getPath() { return path; }
    public void setPath(String path) { this.path = path; }
    public long getMaxAgeSeconds() { return maxAgeSeconds; }
    public void setMaxAgeSeconds(long maxAgeSeconds) { this.maxAgeSeconds = maxAgeSeconds; }
}
