package com.pantrypilot.core.internal.auth;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * @param enabled       false turns login off and trusts the {@code userId} parameter (tests only)
 * @param jwtSecret     key for signing tokens; blank makes a random key, so tokens end with the server
 * @param tokenLifetime how long a token stays valid after signing in
 */
@ConfigurationProperties("pantrypilot.auth")
public record AuthProperties(Boolean enabled, String jwtSecret, Duration tokenLifetime) {

    public AuthProperties {
        enabled = enabled == null || enabled;
        jwtSecret = jwtSecret == null ? "" : jwtSecret;
        tokenLifetime = tokenLifetime == null ? Duration.ofHours(12) : tokenLifetime;
    }
}
