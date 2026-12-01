package com.pantrypilot.core.internal.auth;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.server.resource.web.authentication.BearerTokenAuthenticationFilter;
import org.springframework.security.web.SecurityFilterChain;

/**
 * Login for the whole API. Clients sign in at {@code /api/auth/login} and send
 * the token as {@code Authorization: Bearer <token>}. Sessions are not used.
 */
@Configuration
@EnableConfigurationProperties(AuthProperties.class)
class SecurityConfig {

    @Bean
    PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    @Bean
    SecurityFilterChain api(HttpSecurity http, AuthProperties properties, TokenService tokens) throws Exception {
        http.csrf(csrf -> csrf.disable())          // no cookies, so no cross-site request forgery
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .httpBasic(b -> b.disable())
                .formLogin(f -> f.disable())
                .logout(l -> l.disable());

        if (!properties.enabled()) {
            http.authorizeHttpRequests(a -> a.anyRequest().permitAll());
            return http.build();
        }

        http.authorizeHttpRequests(a -> a
                        .requestMatchers("/", "/index.html", "/favicon.ico", "/error").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/auth/register", "/api/auth/login",
                                "/api/auth/password-reset", "/api/auth/password-reset/confirm").permitAll()
                        // Calendar apps cannot sign in; the feed URL carries its own secret token.
                        .requestMatchers(HttpMethod.GET, "/api/insights/calendar/*.ics").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/ai/status").permitAll()
                        .requestMatchers(HttpMethod.GET, "/v3/api-docs", "/v3/api-docs/**", "/v3/api-docs.yaml",
                                "/swagger-ui.html", "/swagger-ui/**").permitAll()
                        .anyRequest().authenticated())
                .oauth2ResourceServer(o -> o
                        .jwt(j -> j.decoder(tokens.decoder()))
                        .authenticationEntryPoint((request, response, e) -> JsonErrors.write(response, 401,
                                "Sign in first: send Authorization: Bearer <token> from /api/auth/login"))
                        .accessDeniedHandler((request, response, e) -> JsonErrors.write(response, 403,
                                "You do not have access to this")))
                .exceptionHandling(x -> x.authenticationEntryPoint((request, response, e) -> JsonErrors.write(
                        response, 401, "Sign in first: send Authorization: Bearer <token> from /api/auth/login")))
                .addFilterAfter(new SignedInUserFilter(), BearerTokenAuthenticationFilter.class);
        return http.build();
    }
}
