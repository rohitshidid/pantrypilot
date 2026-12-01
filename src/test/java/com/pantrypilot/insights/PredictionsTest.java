package com.pantrypilot.insights;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class PredictionsTest {
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper mapper;

    JsonNode request(MockHttpServletRequestBuilder req, String body) throws Exception {
        if (body != null) req.contentType(APPLICATION_JSON).content(body);
        String response = mvc.perform(req.param("userId", "1")).andExpect(status().is2xxSuccessful())
                .andReturn().getResponse().getContentAsString();
        return mapper.readTree(response);
    }

    long newHousehold() throws Exception {
        return request(post("/api/core/households"), "{\"name\":\"Prediction test\"}").get("id").asLong();
    }

    JsonNode find(JsonNode list, String name) {
        for (JsonNode item : list) if (item.path("name").asText().equals(name)) return item;
        return null;
    }

    @Test
    void fastUseAddsAPredictedRunOutWithAWeekOfSupply() throws Exception {
        long id = newHousehold();
        String core = "/api/core/households/" + id;
        String root = "/api/insights/households/" + id;
        request(post(core + "/stock-in"), """
                {"lines":[{"name":"milk","quantity":1000,"unit":"ML"},{"name":"rice","quantity":5000,"unit":"G"}]}
                """);
        request(post(core + "/consume"), """
                {"lines":[{"name":"milk","quantity":400,"unit":"ML"},{"name":"rice","quantity":100,"unit":"G"}]}
                """);
        JsonNode forecasts = request(get(root + "/predictions"), null);
        JsonNode milk = find(forecasts, "milk");
        assertThat(milk.path("dailyRate").decimalValue()).isEqualByComparingTo("400");
        assertThat(milk.path("available").decimalValue()).isEqualByComparingTo("600");
        assertThat(milk.path("daysLeft").decimalValue()).isEqualByComparingTo("1.5");
        assertThat(forecasts.get(0).path("name").asText()).isEqualTo("milk");

        JsonNode list = request(get(root + "/shopping-list"), null);
        JsonNode listed = find(list, "milk");
        assertThat(listed.path("reason").asText()).isEqualTo("PREDICTED_RUN_OUT");
        assertThat(listed.path("needed").decimalValue()).isEqualByComparingTo("2200");
        assertThat(listed.path("runsOutOn").isTextual()).isTrue();
        assertThat(find(list, "rice")).isNull();
    }

    @Test
    void aThresholdBelowMinimumKeepsItsReasonAndAmount() throws Exception {
        long id = newHousehold();
        String root = "/api/insights/households/" + id;
        request(post("/api/core/households/" + id + "/stock-in"), """
                {"lines":[{"name":"egg","quantity":4,"unit":"COUNT"}]}
                """);
        request(post("/api/core/households/" + id + "/consume"), """
                {"lines":[{"name":"egg","quantity":3,"unit":"COUNT"}]}
                """);
        request(put(root + "/thresholds"), "{\"ingredient\":\"egg\",\"unit\":\"COUNT\",\"minimum\":6}");
        JsonNode egg = find(request(get(root + "/shopping-list"), null), "egg");
        assertThat(egg.path("reason").asText()).isEqualTo("BELOW_MINIMUM");
        assertThat(egg.path("needed").decimalValue()).isEqualByComparingTo("5");
        assertThat(egg.path("runsOutOn").isTextual()).isTrue();
    }

    @Test
    void privateStockIsNeverPredicted() throws Exception {
        long id = newHousehold();
        String core = "/api/core/households/" + id;
        request(post(core + "/stock-in"), """
                {"lines":[{"name":"tomato","quantity":10,"unit":"COUNT","personal":true}]}
                """);
        request(post(core + "/consume"), """
                {"lines":[{"name":"tomato","quantity":9,"unit":"COUNT"}]}
                """);
        String root = "/api/insights/households/" + id;
        assertThat(find(request(get(root + "/predictions"), null), "tomato")).isNull();
        assertThat(find(request(get(root + "/shopping-list"), null), "tomato")).isNull();
    }

    @Test
    void undoneUseNoLongerCountsAndOutsidersAreRefused() throws Exception {
        long id = newHousehold();
        String core = "/api/core/households/" + id;
        String root = "/api/insights/households/" + id;
        request(post(core + "/stock-in"), """
                {"lines":[{"name":"tomato","quantity":10,"unit":"COUNT"}]}
                """);
        long cook = request(post(core + "/consume"), """
                {"lines":[{"name":"tomato","quantity":8,"unit":"COUNT"}]}
                """).get("txnId").asLong();
        assertThat(find(request(get(root + "/shopping-list"), null), "tomato")).isNotNull();
        request(post(core + "/changes/" + cook + "/undo"), null);
        assertThat(find(request(get(root + "/predictions"), null), "tomato")).isNull();
        assertThat(find(request(get(root + "/shopping-list"), null), "tomato")).isNull();
        mvc.perform(get(root + "/predictions").param("userId", "99999")).andExpect(status().isForbidden());
    }
}
