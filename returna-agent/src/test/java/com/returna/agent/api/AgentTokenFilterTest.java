package com.returna.agent.api;

import com.returna.agent.policy.ReturnaPolicy;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class AgentTokenFilterTest {

    @Test
    void aMissingOrDifferentTokenIsRejectedBeforeScoring() throws Exception {
        MockMvc mvc = MockMvcBuilders.standaloneSetup(new EvaluateController(new ReturnaPolicy(5)))
                .addFilters(new AgentTokenFilter("test-secret"))
                .build();
        String body = "{\"returnId\":1,\"version\":1}";

        mvc.perform(post("/api/v1/evaluate").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isUnauthorized());
        mvc.perform(post("/api/v1/evaluate")
                        .header(AgentTokenFilter.HEADER, "other-secret")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isUnauthorized());
        mvc.perform(post("/api/v1/evaluate")
                        .header(AgentTokenFilter.HEADER, "test-secret")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.decision").value("APPROVE"))
                .andExpect(jsonPath("$.returnId").value(1));
    }

    @Test
    void theAgentRefusesToStartWithoutASecret() {
        org.junit.jupiter.api.Assertions.assertThrows(IllegalStateException.class, () -> new AgentTokenFilter(" "));
    }
}
