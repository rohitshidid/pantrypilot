package com.pantrypilot.core;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.TreeMap;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/**
 * Replay test from the proposal's evaluation plan: apply a random sequence of stock-ins, uses and
 * discards, undo every change newest first, and the pantry must be exactly what it was.
 */
@SpringBootTest
@AutoConfigureMockMvc
class UndoReplayTest {
    static final String[] FOODS = {"tomato", "egg", "milk", "rice", "onion"};
    static final String[] UNITS = {"COUNT", "COUNT", "ML", "G", "COUNT"};

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper mapper;

    JsonNode call(MockHttpServletRequestBuilder req, String body) throws Exception {
        if (body != null) req.contentType(APPLICATION_JSON).content(body);
        var result = mvc.perform(req.param("userId", "1")).andReturn().getResponse();
        assertThat(result.getStatus()).as(result.getContentAsString()).isBetween(200, 299);
        String text = result.getContentAsString();
        return text.isEmpty() ? null : mapper.readTree(text);
    }

    Map<String, BigDecimal> pantry(long household) throws Exception {
        Map<String, BigDecimal> totals = new TreeMap<>();
        for (JsonNode lot : call(get("/api/core/households/" + household + "/pantry"), null)) {
            totals.merge(lot.get("name").asText() + " " + lot.get("unit").asText(), lot.get("quantity").decimalValue(),
                    BigDecimal::add);
        }
        totals.replaceAll((k, v) -> v.stripTrailingZeros());
        return totals;
    }

    @ParameterizedTest(name = "seed {0}")
    @ValueSource(longs = {1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15, 16, 17, 18, 19, 20})
    void undoingEverythingNewestFirstRestoresThePantry(long seed) throws Exception {
        Random random = new Random(seed);
        long household = call(post("/api/core/households"), "{\"name\":\"Replay " + seed + "\"}").get("id").asLong();
        String core = "/api/core/households/" + household;
        call(post(core + "/stock-in"), """
                {"lines":[{"name":"tomato","quantity":6,"unit":"COUNT"},{"name":"rice","quantity":500,"unit":"G"}]}
                """);
        var before = pantry(household);
        List<Long> changes = new ArrayList<>();
        int steps = 3 + random.nextInt(8);
        for (int i = 0; i < steps; i++) {
            int food = random.nextInt(FOODS.length);
            int amount = 1 + random.nextInt(5);
            JsonNode lots = call(get(core + "/pantry"), null);
            int action = random.nextInt(3);
            JsonNode result;
            if (action == 0 || lots.isEmpty()) {
                result = call(post(core + "/stock-in"), "{\"lines\":[{\"name\":\"" + FOODS[food] + "\",\"quantity\":"
                        + amount * 10 + ",\"unit\":\"" + UNITS[food] + "\",\"personal\":" + random.nextBoolean() + "}]}");
            } else if (action == 1) {
                JsonNode lot = lots.get(random.nextInt(lots.size()));
                BigDecimal take = lot.get("quantity").decimalValue().min(BigDecimal.valueOf(amount));
                result = call(post(core + "/consume"), "{\"strict\":false,\"lines\":[{\"name\":\""
                        + lot.get("name").asText() + "\",\"quantity\":" + take + ",\"unit\":\""
                        + lot.get("unit").asText() + "\"}]}");
            } else {
                JsonNode lot = lots.get(random.nextInt(lots.size()));
                BigDecimal take = lot.get("quantity").decimalValue().min(BigDecimal.valueOf(amount));
                result = call(post(core + "/lots/" + lot.get("lotId").asLong() + "/discard"),
                        "{\"quantity\":" + take + "}");
            }
            changes.add(result.get("txnId").asLong());
        }
        assertThat(pantry(household)).isNotEqualTo(before);
        for (int i = changes.size() - 1; i >= 0; i--) {
            call(post(core + "/changes/" + changes.get(i) + "/undo"), null);
        }
        assertThat(pantry(household)).isEqualTo(before);
    }
}
