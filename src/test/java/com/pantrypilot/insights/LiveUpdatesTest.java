package com.pantrypilot.insights;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import com.fasterxml.jackson.databind.ObjectMapper;

@SpringBootTest
@AutoConfigureMockMvc
class LiveUpdatesTest {
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper mapper;

    long household(String name) throws Exception {
        String body = mvc.perform(post("/api/core/households").param("userId", "1").contentType(APPLICATION_JSON)
                .content("{\"name\":\"" + name + "\"}")).andReturn().getResponse().getContentAsString();
        return mapper.readTree(body).get("id").asLong();
    }

    MockHttpServletResponse listen(long household) throws Exception {
        return mvc.perform(get("/api/insights/households/" + household + "/live").param("userId", "1"))
                .andExpect(request().asyncStarted()).andReturn().getResponse();
    }

    void stockIn(long household) throws Exception {
        mvc.perform(post("/api/core/households/" + household + "/stock-in").param("userId", "1")
                .contentType(APPLICATION_JSON).content("{\"lines\":[{\"name\":\"egg\",\"quantity\":6,\"unit\":\"COUNT\"}]}"))
                .andExpect(status().isOk());
    }

    @Test
    void anOpenDashboardHearsAboutChangesToItsHouseholdOnly() throws Exception {
        long mine = household("Live mine");
        long other = household("Live other");
        var stream = listen(mine);
        assertThat(stream.getContentAsString()).contains("event:changed").contains("data:ready");

        stockIn(other);
        assertThat(stream.getContentAsString()).doesNotContain("inventory");

        stockIn(mine);
        assertThat(stream.getContentAsString()).contains("data:inventory");

        mvc.perform(put("/api/insights/households/" + mine + "/settings").param("userId", "1")
                .contentType(APPLICATION_JSON).content("{\"leadDays\":2}")).andExpect(status().isOk());
        assertThat(stream.getContentAsString()).contains("data:settings");
    }

    @Test
    void outsidersCannotListen() throws Exception {
        long mine = household("Live private");
        mvc.perform(get("/api/insights/households/" + mine + "/live").param("userId", "99999"))
                .andExpect(status().isForbidden());
    }
}
