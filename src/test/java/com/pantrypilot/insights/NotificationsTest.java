package com.pantrypilot.insights;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.pantrypilot.shared.CatalogService;
import com.pantrypilot.shared.events.ItemExpiringSoon;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/** Core's events become household notifications, without leaking private items. */
@SpringBootTest
@AutoConfigureMockMvc
class NotificationsTest {

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper mapper;
    @Autowired ApplicationEventPublisher publisher;
    @Autowired CatalogService catalog;

    JsonNode call(MockHttpServletRequestBuilder req, long userId, String body) throws Exception {
        if (body != null) req.contentType(APPLICATION_JSON).content(body);
        String response = mvc.perform(req.param("userId", Long.toString(userId)))
                .andExpect(status().is2xxSuccessful()).andReturn().getResponse().getContentAsString();
        return response.isEmpty() ? null : mapper.readTree(response);
    }

    record Home(long id, long admin, long member) {}

    Home home() throws Exception {
        JsonNode created = call(post("/api/core/households"), 1, "{\"name\":\"Notice test\"}");
        long id = created.get("id").asLong();
        long member = call(post("/api/core/users"), 1,
                "{\"displayName\":\"Pat\",\"email\":\"notice" + id + "@example.org\"}").get("id").asLong();
        call(post("/api/core/households/join"), member, "{\"inviteCode\":\"" + created.get("inviteCode").asText() + "\"}");
        return new Home(id, 1, member);
    }

    List<String> feed(long household, long user) throws Exception {
        List<String> messages = new ArrayList<>();
        call(get("/api/insights/households/" + household + "/notifications"), user, null)
                .forEach(n -> messages.add(n.get("message").asText()));
        return messages;
    }

    @Test
    void expiringItemsAreAnnouncedOnceAndPrivateOnesOnlyToTheirOwner() throws Exception {
        Home home = home();
        long milk = catalog.resolve("milk").orElseThrow().ingredientId();
        long cheese = catalog.resolve("cheese").orElseThrow().ingredientId();
        LocalDate today = LocalDate.now();
        publisher.publishEvent(new ItemExpiringSoon(home.id(), milk, today, null, Instant.now()));
        publisher.publishEvent(new ItemExpiringSoon(home.id(), milk, today, null, Instant.now())); // check ran twice
        publisher.publishEvent(new ItemExpiringSoon(home.id(), cheese, today.plusDays(1), home.admin(), Instant.now()));

        assertThat(feed(home.id(), home.admin()))
                .containsExactlyInAnyOrder("Milk expires today. Use it first.", "Your cheese expires tomorrow. Use it first.");
        assertThat(feed(home.id(), home.member())).containsExactly("Milk expires today. Use it first.");
    }

    @Test
    void cookingIsSharedAndRunningOutIsToldOnlyToThePersonWhoUsedIt() throws Exception {
        Home home = home();
        String core = "/api/core/households/" + home.id();
        call(post(core + "/stock-in"), home.admin(),
                "{\"lines\":[{\"name\":\"egg\",\"quantity\":3,\"unit\":\"COUNT\",\"unitPrice\":0.5,\"personal\":true}]}");
        call(post(core + "/consume"), home.admin(),
                "{\"dishName\":\"Omelette\",\"servings\":1,\"lines\":[{\"name\":\"egg\",\"quantity\":2,\"unit\":\"COUNT\"}]}");
        assertThat(feed(home.id(), home.admin())).containsExactly("Demo User cooked Omelette (1 serving, $1.00 of ingredients).");

        call(post(core + "/consume"), home.admin(), "{\"lines\":[{\"name\":\"egg\",\"quantity\":1,\"unit\":\"COUNT\"}]}");
        assertThat(feed(home.id(), home.admin())).first().isEqualTo("You have run out of egg.");
        // Pat sees the dish but not that the admin's private eggs ran out.
        assertThat(feed(home.id(), home.member())).containsExactly("Demo User cooked Omelette (1 serving, $1.00 of ingredients).");
    }

    @Test
    void onlyMembersCanReadTheFeed() throws Exception {
        Home home = home();
        mvc.perform(get("/api/insights/households/" + home.id() + "/notifications").param("userId", "99999"))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.error").value("Household membership required"));
    }
}
