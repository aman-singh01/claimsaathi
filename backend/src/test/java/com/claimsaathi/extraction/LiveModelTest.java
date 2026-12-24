package com.claimsaathi.extraction;

import com.claimsaathi.IntegrationTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.test.context.TestPropertySource;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Takes minutes and needs Ollama: LIVE_AI=true ./mvnw test -Dtest=LiveModelTest */
@EnabledIfEnvironmentVariable(named = "LIVE_AI", matches = "true")
@TestPropertySource(properties = "claimsaathi.ai-enabled=true")
class LiveModelTest extends IntegrationTest {
    @Test
    void readsTheDemoPdfsAndFinds28500() throws Exception {
        jdbc.sql("DELETE FROM cases").update();
        String me = signUp();
        String url = uploadedCase(me);
        as(me, post(url + "/process")).andExpect(status().isAccepted());
        worker.runOne();
        System.out.println("CASE " + body(as(me, get(url))));
        System.out.println("CLAIM " + body(as(me, get(url + "/extraction"))));
        jdbc.sql("SELECT purpose || ' ' || duration_ms / 1000 || 's in ' || tokens_in || ' out ' || tokens_out FROM ai_calls ORDER BY id")
                .query(String.class).list().forEach(c -> System.out.println("CALL " + c));
        as(me, post(url + "/audit")).andExpect(status().isAccepted());
        worker.runOne();
        as(me, get(url + "/findings")).andExpect(jsonPath("$.disputed").value(28500.00));
    }
}
