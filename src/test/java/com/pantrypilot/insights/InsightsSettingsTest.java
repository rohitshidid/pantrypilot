package com.pantrypilot.insights;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.pantrypilot.shared.CatalogService;
import com.pantrypilot.shared.events.ItemExpiringSoon;
import java.time.Instant;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

@SpringBootTest
@AutoConfigureMockMvc
class InsightsSettingsTest {
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper mapper;
    @Autowired ApplicationEventPublisher publisher;
    @Autowired CatalogService catalog;

    JsonNode call(MockHttpServletRequestBuilder req, String body) throws Exception {
        if (body != null) req.contentType(APPLICATION_JSON).content(body);
        String response = mvc.perform(req.param("userId", "1")).andExpect(status().is2xxSuccessful())
                .andReturn().getResponse().getContentAsString();
        return response.isEmpty() ? null : mapper.readTree(response);
    }

    int save(long household, String body) throws Exception {
        return mvc.perform(put("/api/insights/households/" + household + "/settings").param("userId", "1")
                .contentType(APPLICATION_JSON).content(body)).andReturn().getResponse().getStatus();
    }

    long household() throws Exception {
        return call(post("/api/core/households"), "{\"name\":\"Settings test\"}").get("id").asLong();
    }

    JsonNode find(JsonNode list, String name) {
        for (JsonNode item : list) if (item.path("name").asText().equals(name)) return item;
        return null;
    }

    @Test
    void aNewHouseholdGetsTheDefaults() throws Exception {
        JsonNode settings = call(get("/api/insights/households/" + household() + "/settings"), null);
        assertThat(settings.path("windowDays").asInt()).isEqualTo(14);
        assertThat(settings.path("leadDays").asInt()).isEqualTo(3);
        assertThat(settings.path("coverDays").asInt()).isEqualTo(7);
        assertThat(settings.path("method").asText()).isEqualTo("AVERAGE");
        assertThat(settings.path("mutedKinds").isEmpty()).isTrue();
    }

    @Test
    void leadAndCoverDaysChangeTheShoppingList() throws Exception {
        long id = household();
        String core = "/api/core/households/" + id;
        String root = "/api/insights/households/" + id;
        call(post(core + "/stock-in"), "{\"lines\":[{\"name\":\"milk\",\"quantity\":1000,\"unit\":\"ML\"}]}");
        call(post(core + "/consume"), "{\"lines\":[{\"name\":\"milk\",\"quantity\":400,\"unit\":\"ML\"}]}");

        call(put(root + "/settings"), "{\"coverDays\":3}");
        JsonNode milk = find(call(get(root + "/shopping-list"), null), "milk");
        assertThat(milk.path("needed").decimalValue()).isEqualByComparingTo("600");

        call(put(root + "/settings"), "{\"leadDays\":1}");
        assertThat(find(call(get(root + "/shopping-list"), null), "milk")).isNull();
        JsonNode forecast = find(call(get(root + "/predictions"), null), "milk");
        assertThat(forecast.path("runsOutSoon").asBoolean()).isFalse();
        assertThat(call(get(root + "/settings"), null).path("coverDays").asInt()).isEqualTo(3);
    }

    @Test
    void theRecentWeightedMethodIsUsedWhenChosen() throws Exception {
        long id = household();
        String root = "/api/insights/households/" + id;
        call(post("/api/core/households/" + id + "/stock-in"), "{\"lines\":[{\"name\":\"rice\",\"quantity\":1000,\"unit\":\"G\"}]}");
        call(post("/api/core/households/" + id + "/consume"), "{\"lines\":[{\"name\":\"rice\",\"quantity\":100,\"unit\":\"G\"}]}");
        call(put(root + "/settings"), "{\"method\":\"RECENT_WEIGHTED\"}");
        JsonNode rice = find(call(get(root + "/predictions"), null), "rice");
        // A use from just now weighs fully, and one day of history is the whole observed span.
        assertThat(rice.path("dailyRate").decimalValue().doubleValue()).isGreaterThan(100);
    }

    @Test
    void badValuesAndOutsidersAreRefused() throws Exception {
        long id = household();
        assertThat(save(id, "{\"windowDays\":100}")).isEqualTo(400);
        assertThat(save(id, "{\"leadDays\":9,\"coverDays\":5}")).isEqualTo(400);
        assertThat(save(id, "{\"mutedKinds\":[\"SPAM\"]}")).isEqualTo(400);
        assertThat(save(id, "{\"method\":\"MAGIC\"}")).isEqualTo(400);
        mvc.perform(get("/api/insights/households/" + id + "/settings").param("userId", "99999"))
                .andExpect(status().isForbidden());
    }

    @Test
    void mutedKindsAreHiddenFromThatMembersFeed() throws Exception {
        long id = household();
        String root = "/api/insights/households/" + id;
        long milk = catalog.resolve("milk").orElseThrow().ingredientId();
        publisher.publishEvent(new ItemExpiringSoon(id, milk, LocalDate.now(), null, Instant.now()));
        assertThat(call(get(root + "/notifications"), null)).hasSize(1);

        call(put(root + "/settings"), "{\"mutedKinds\":[\"EXPIRING\"]}");
        assertThat(call(get(root + "/notifications"), null)).isEmpty();

        call(put(root + "/settings"), "{\"mutedKinds\":[]}");
        assertThat(call(get(root + "/notifications"), null)).hasSize(1);
    }

    @Test
    void thresholdsAreListed() throws Exception {
        long id = household();
        String root = "/api/insights/households/" + id;
        call(put(root + "/thresholds"), "{\"ingredient\":\"egg\",\"unit\":\"COUNT\",\"minimum\":6}");
        JsonNode rules = call(get(root + "/thresholds"), null);
        assertThat(rules).hasSize(1);
        assertThat(rules.get(0).path("name").asText()).isEqualTo("egg");
        assertThat(rules.get(0).path("minimum").decimalValue()).isEqualByComparingTo("6");
    }
}
