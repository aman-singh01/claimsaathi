package com.claimsaathi.demo;

import com.claimsaathi.IntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** The settings of render.yaml: only the sample claim, no accounts and no uploads. */
@TestPropertySource(properties = {"claimsaathi.uploads-enabled=false", "claimsaathi.source-url=https://example.com/code"})
class PublicDemoTest extends IntegrationTest {
    @Test
    void collectsNoAccountsAndNoDocuments() throws Exception {
        mvc.perform(get("/api/demo/settings")).andExpect(status().isOk())
                .andExpect(jsonPath("$.uploadsEnabled").value(false)).andExpect(jsonPath("$.sourceUrl").value("https://example.com/code"));
        long users = jdbc.sql("SELECT count(*) FROM users").query(Long.class).single();
        mvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON).content(credentials("someone@example.com", PASSWORD)))
                .andExpect(status().isForbidden());
        assertThat(jdbc.sql("SELECT count(*) FROM users").query(Long.class).single()).isEqualTo(users);

        var demo = body(mvc.perform(post("/api/demo")).andExpect(status().isCreated()));
        String token = demo.get("accessToken").asString();
        upload(token, "/api/cases/" + demo.get("caseId").asString(), "BILL", demoPdf("hospital-bill.pdf")).andExpect(status().isForbidden());
        upload(token, newCase(token), "BILL", demoPdf("hospital-bill.pdf")).andExpect(status().isForbidden());
    }
}
