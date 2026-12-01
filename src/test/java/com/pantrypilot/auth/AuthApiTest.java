package com.pantrypilot.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/** Login switched on, as in a real run. */
@SpringBootTest(properties = {"pantrypilot.auth.enabled=true", "pantrypilot.auth.jwt-secret=test-secret"})
@AutoConfigureMockMvc
class AuthApiTest {

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper mapper;

    record Account(long id, String token, String email) {}

    Account register(String name) throws Exception {
        String email = name.toLowerCase() + "-" + UUID.randomUUID() + "@example.org";
        String body = mvc.perform(post("/api/auth/register").contentType(APPLICATION_JSON)
                        .content("{\"displayName\":\"" + name + "\",\"email\":\"" + email + "\",\"password\":\"correct horse\"}"))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        JsonNode json = mapper.readTree(body);
        return new Account(json.at("/user/id").asLong(), json.get("token").asText(), email);
    }

    MockHttpServletRequestBuilder as(Account who, MockHttpServletRequestBuilder request) {
        return request.header("Authorization", "Bearer " + who.token());
    }

    long household(Account owner) throws Exception {
        String body = mvc.perform(as(owner, post("/api/core/households")).contentType(APPLICATION_JSON)
                        .content("{\"name\":\"Login test\"}"))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return mapper.readTree(body).get("id").asLong();
    }

    @Test
    void theApiNeedsATokenAndExplainsHowToGetOne() throws Exception {
        mvc.perform(get("/api/core/households/1/pantry").param("userId", "1"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error").value("Sign in first: send Authorization: Bearer <token> from /api/auth/login"));
        mvc.perform(get("/api/core/households/1/pantry").header("Authorization", "Bearer not-a-token"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void publicPagesStayOpen() throws Exception {
        mvc.perform(get("/api/ai/status")).andExpect(status().isOk());
        mvc.perform(get("/index.html")).andExpect(status().isOk());
        // An unknown calendar token is a 404 from the feed itself, not a 401 from login.
        mvc.perform(get("/api/insights/calendar/unknown.ics")).andExpect(status().is4xxClientError())
                .andExpect(result -> assertThat(result.getResponse().getStatus()).isNotEqualTo(401));
    }

    @Test
    void registerThenLoginGivesATokenThatWorks() throws Exception {
        Account rohit = register("Rohit");
        String login = mvc.perform(post("/api/auth/login").contentType(APPLICATION_JSON)
                        .content("{\"email\":\"" + rohit.email().toUpperCase() + "\",\"password\":\"correct horse\"}"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        String token = mapper.readTree(login).get("token").asText();
        mvc.perform(get("/api/auth/me").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(rohit.id()))
                .andExpect(jsonPath("$.displayName").value("Rohit"));
    }

    @Test
    void wrongPasswordsAndUnknownEmailsGetTheSameAnswer() throws Exception {
        Account rohit = register("Rohit");
        mvc.perform(post("/api/auth/login").contentType(APPLICATION_JSON)
                        .content("{\"email\":\"" + rohit.email() + "\",\"password\":\"wrong password\"}"))
                .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.error").value("Wrong email or password"));
        mvc.perform(post("/api/auth/login").contentType(APPLICATION_JSON)
                        .content("{\"email\":\"nobody@example.org\",\"password\":\"correct horse\"}"))
                .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.error").value("Wrong email or password"));
    }

    @Test
    void shortPasswordsAndDuplicateEmailsAreRefused() throws Exception {
        mvc.perform(post("/api/auth/register").contentType(APPLICATION_JSON)
                        .content("{\"displayName\":\"A\",\"email\":\"short@example.org\",\"password\":\"1234567\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("The password must be 8 to 72 characters long"));
        Account first = register("First");
        mvc.perform(post("/api/auth/register").contentType(APPLICATION_JSON)
                        .content("{\"displayName\":\"Again\",\"email\":\"" + first.email() + "\",\"password\":\"another one\"}"))
                .andExpect(status().isConflict());
    }

    @Test
    void theDemoUserCanSignIn() throws Exception {
        mvc.perform(post("/api/auth/login").contentType(APPLICATION_JSON)
                        .content("{\"email\":\"demo@pantrypilot.local\",\"password\":\"demo1234\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.user.id").value(1));
    }

    @Test
    void theTokenDecidesWhoIsAskingNotTheUserIdParameter() throws Exception {
        Account owner = register("Owner");
        Account stranger = register("Stranger");
        long home = household(owner);
        String pantry = "/api/core/households/" + home + "/pantry";

        // userId can be left out: the token fills it in.
        mvc.perform(as(owner, post("/api/core/households/" + home + "/stock-in")).contentType(APPLICATION_JSON)
                        .content("{\"lines\":[{\"name\":\"tomato\",\"quantity\":3,\"unit\":\"COUNT\"}]}"))
                .andExpect(status().isOk());
        mvc.perform(as(owner, get(pantry))).andExpect(status().isOk()).andExpect(jsonPath("$[0].name").value("tomato"));

        // Claiming to be someone else is refused, even someone who is a member.
        mvc.perform(as(stranger, get(pantry)).param("userId", Long.toString(owner.id())))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error").value("You can only act as the signed-in user"));
        // Asking as yourself about a household you are not in is refused by core.
        mvc.perform(as(stranger, get(pantry))).andExpect(status().isForbidden());
        mvc.perform(as(stranger, get("/api/insights/households/" + home + "/shopping-list")))
                .andExpect(status().isForbidden());
        mvc.perform(as(stranger, get("/api/core/users/" + owner.id() + "/households")))
                .andExpect(status().isForbidden());
        mvc.perform(as(owner, get("/api/core/users/" + owner.id() + "/households")))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].id").value(home));
    }

    @Test
    void aiEndpointsCheckHouseholdMembership() throws Exception {
        Account owner = register("Cook");
        Account stranger = register("Outsider");
        long home = household(owner);

        mvc.perform(as(stranger, get("/api/ai/jobs")).param("householdId", Long.toString(home)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error").value("Household membership required"));
        mvc.perform(as(owner, get("/api/ai/jobs")).param("householdId", Long.toString(home)))
                .andExpect(status().isOk());

        // A user id in a JSON body must match the token too.
        mvc.perform(as(stranger, post("/api/ai/recipe-links")).contentType(APPLICATION_JSON)
                        .content("{\"url\":\"https://example.org/r\",\"householdId\":" + home + ",\"userId\":" + owner.id() + "}"))
                .andExpect(status().isForbidden());
        mvc.perform(as(stranger, post("/api/ai/recipe-links")).contentType(APPLICATION_JSON)
                        .content("{\"url\":\"https://example.org/r\",\"householdId\":" + home + "}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error").value("Household membership required"));
    }

    @Test
    void theApiDescriptionIsPublicAndListsTheEndpoints() throws Exception {
        mvc.perform(get("/v3/api-docs")).andExpect(status().isOk())
                .andExpect(jsonPath("$.info.title").value("PantryPilot API"))
                .andExpect(jsonPath("$.paths['/api/auth/login']").exists())
                .andExpect(jsonPath("$.paths['/api/insights/households/{household}/predictions']").exists());
    }
}
