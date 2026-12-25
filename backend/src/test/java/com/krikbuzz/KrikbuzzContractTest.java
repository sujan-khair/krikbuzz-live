package com.krikbuzz;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@TestPropertySource(properties = {
        "krikbuzz.simulator.enabled=false",
        "spring.datasource.url=jdbc:h2:mem:krikbuzz_test;DB_CLOSE_DELAY=-1"
})
class KrikbuzzContractTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Test
    void fullApiContractEndToEnd() throws Exception {
        // 1. Health endpoint
        mockMvc.perform(get("/api/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ok"));

        // 2. Fan signup
        String signupResp = mockMvc.perform(post("/api/auth/signup")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"fan1@test.com\",\"password\":\"pass1234\",\"name\":\"Test Fan\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.token").isNotEmpty())
                .andExpect(jsonPath("$.user.role").value("fan"))
                .andReturn().getResponse().getContentAsString();
        String fanToken = objectMapper.readTree(signupResp).get("token").asText();

        // 3. Fan blocked from admin simulate endpoint (403)
        mockMvc.perform(post("/api/matches/demo/simulate")
                        .header("Authorization", "Bearer " + fanToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"action\":\"ball\",\"outcome\":\"4\"}"))
                .andExpect(status().isForbidden());

        // 4. Admin login + trigger ball
        String adminResp = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"admin@krikbuzz.live\",\"password\":\"Admin@123\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.user.role").value("admin"))
                .andReturn().getResponse().getContentAsString();
        String adminToken = objectMapper.readTree(adminResp).get("token").asText();

        // 5. Prediction before over 2 starts -> OK; double prediction -> 409
        mockMvc.perform(post("/api/matches/demo/predictions")
                        .header("Authorization", "Bearer " + fanToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"innings\":1,\"over\":2,\"bucket\":\"6-10\"}"))
                .andExpect(status().isCreated());

        mockMvc.perform(post("/api/matches/demo/predictions")
                        .header("Authorization", "Bearer " + fanToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"innings\":1,\"over\":2,\"bucket\":\"11+\"}"))
                .andExpect(status().isConflict());

        // 6. Admin triggers ball -> seq replay endpoint returns it
        mockMvc.perform(post("/api/matches/demo/simulate")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"action\":\"ball\",\"outcome\":\"6\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ball.seq").value(1));

        mockMvc.perform(get("/api/matches/demo/balls?since=0"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.balls[0].seq").value(1));

        // 7. Chat moderation returns HTTP 422 for abuse
        mockMvc.perform(post("/api/matches/demo/chat")
                        .header("Authorization", "Bearer " + fanToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"text\":\"you stupid idiot\"}"))
                .andExpect(status().isUnprocessableEntity());

        // 8. Clean chat succeeds & Ask endpoint responds grounded
        mockMvc.perform(post("/api/matches/demo/chat")
                        .header("Authorization", "Bearer " + fanToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"text\":\"What a six!\"}"))
                .andExpect(status().isCreated());

        String askResp = mockMvc.perform(post("/api/matches/demo/ask")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"question\":\"Who is the top scorer?\"}"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        JsonNode askNode = objectMapper.readTree(askResp);
        org.junit.jupiter.api.Assertions.assertTrue(askNode.get("answer").asText().contains("6"));

        // 9. Leaderboard endpoint returns ok
        mockMvc.perform(get("/api/matches/demo/leaderboard"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.matchId").value("demo"));
    }
}
