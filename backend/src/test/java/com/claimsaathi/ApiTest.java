package com.claimsaathi;

import com.claimsaathi.demo.DemoCase;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;

import java.util.List;

import static org.hamcrest.Matchers.containsString;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.forwardedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class ApiTest extends IntegrationTest {
    @Autowired DemoCase demo;

    @Test
    void websitePagesOpenWithoutSigningIn() throws Exception {
        for (String page : List.of("/claims", "/sign-in", "/cases/some-id", "/cases/some-id/letter", "/cases/some-id/policy")) {
            mvc.perform(get(page)).andExpect(status().isOk()).andExpect(forwardedUrl("/index.html"));
        }
    }

    @Test
    void demoClaimDisputesExactly28500() throws Exception {
        mvc.perform(get("/api/demo/report")).andExpect(status().isOk())
                .andExpect(jsonPath("$.billed").value(164000.00))
                .andExpect(jsonPath("$.paid").value(102500.00))
                .andExpect(jsonPath("$.disputed").value(28500.00))
                .andExpect(jsonPath("$.expected").value(131000.00))
                .andExpect(jsonPath("$.findings[?(@.ruleCode=='WRONG_PROPORTIONATE_CUT' && @.status=='LIKELY_ISSUE')].clause.section").value("4.2"))
                .andExpect(jsonPath("$.findings[?(@.ruleCode=='DUPLICATE_CHARGE')].amount").value(1200.00));
    }

    @Test
    void demoCaseCanBePostedBackForAudit() throws Exception {
        mvc.perform(post("/api/audit").with(jwt()).contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(demo.context())))
                .andExpect(status().isOk()).andExpect(jsonPath("$.disputed").value(28500.00));
    }

    @ParameterizedTest
    @CsvSource({"1e999999999, too large", "-5, negative", "10.001, too large", "null, required"})
    void rejectsBadAmounts(String amount, String message) throws Exception {
        String body = """
                {"items":[{"id":"a","category":"OTHER","description":"x","amount":%s}],"policy":{}}""".formatted(amount);
        mvc.perform(post("/api/audit").with(jwt()).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.detail").value(containsString(message)));
    }

    @Test
    void rejectsInconsistentClaimsAndBrokenJson() throws Exception {
        String unknownItem = """
                {"items":[{"id":"a","category":"OTHER","description":"x","amount":10}],"policy":{},
                 "deductions":[{"id":"d","billItemId":"zzz","amount":1,"reason":"OTHER"}]}""";
        String tooMuch = unknownItem.replace("zzz", "a").replace("\"amount\":1,", "\"amount\":11,");
        for (String body : new String[]{unknownItem, tooMuch, "{", "{}"}) {
            mvc.perform(post("/api/audit").with(jwt()).contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(status().isBadRequest());
        }
    }
}
