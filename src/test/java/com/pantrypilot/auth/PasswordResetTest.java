package com.pantrypilot.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.pantrypilot.core.internal.auth.PasswordResets;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

@SpringBootTest(properties = {"pantrypilot.auth.enabled=true", "pantrypilot.auth.jwt-secret=test-secret"})
@AutoConfigureMockMvc
class PasswordResetTest {

    /** Catches the codes instead of logging them. */
    @TestConfiguration
    static class Inbox {
        static final Map<String, String> codes = new HashMap<>();

        @Bean
        PasswordResets.Delivery inbox() {
            return codes::put;
        }
    }

    @Autowired MockMvc mvc;
    @Autowired JdbcClient db;

    String register() throws Exception {
        String email = "reset-" + UUID.randomUUID() + "@example.org";
        mvc.perform(post("/api/auth/register").contentType(APPLICATION_JSON)
                .content("{\"displayName\":\"Sam\",\"email\":\"" + email + "\",\"password\":\"old password\"}"))
                .andExpect(status().isCreated());
        return email;
    }

    ResultActions login(String email, String password) throws Exception {
        return mvc.perform(post("/api/auth/login").contentType(APPLICATION_JSON)
                .content("{\"email\":\"" + email + "\",\"password\":\"" + password + "\"}"));
    }

    ResultActions request(String email) throws Exception {
        return mvc.perform(post("/api/auth/password-reset").contentType(APPLICATION_JSON)
                .content("{\"email\":\"" + email + "\"}"));
    }

    ResultActions confirm(String code, String password) throws Exception {
        return mvc.perform(post("/api/auth/password-reset/confirm").contentType(APPLICATION_JSON)
                .content("{\"code\":\"" + code + "\",\"password\":\"" + password + "\"}"));
    }

    @Test
    void aCodeSetsANewPasswordOnceWithoutSigningIn() throws Exception {
        String email = register();
        request(email).andExpect(status().isAccepted());
        String code = Inbox.codes.get(email);
        assertThat(code).matches("[A-Z2-9]{10}");

        confirm(code.toLowerCase(), "new password").andExpect(status().isOk());
        login(email, "new password").andExpect(status().isOk());
        login(email, "old password").andExpect(status().isUnauthorized());
        confirm(code, "another password").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("That reset code is wrong or has expired"));
    }

    @Test
    void unknownEmailsGetTheSameAnswerAndNoCode() throws Exception {
        String email = "nobody-" + UUID.randomUUID() + "@example.org";
        request(email).andExpect(status().isAccepted());
        assertThat(Inbox.codes).doesNotContainKey(email);
    }

    @Test
    void aNewRequestReplacesTheOldCode() throws Exception {
        String email = register();
        request(email);
        String first = Inbox.codes.get(email);
        request(email);
        String second = Inbox.codes.get(email);
        confirm(first, "new password").andExpect(status().isBadRequest());
        confirm(second, "new password").andExpect(status().isOk());
    }

    @Test
    void expiredCodesAndShortPasswordsAreRefused() throws Exception {
        String email = register();
        request(email);
        String code = Inbox.codes.get(email);
        confirm(code, "short").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("The password must be 8 to 72 characters long"));
        db.sql("update core_password_reset set expires_at = timestamp '2000-01-01 00:00:00'").update();
        confirm(code, "new password").andExpect(status().isBadRequest());
        login(email, "old password").andExpect(status().isOk());
    }
}
