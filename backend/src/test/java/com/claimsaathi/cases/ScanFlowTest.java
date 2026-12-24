package com.claimsaathi.cases;

import com.claimsaathi.IntegrationTest;
import com.claimsaathi.Scans;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class ScanFlowTest extends IntegrationTest {
    @DynamicPropertySource
    static void tesseract(DynamicPropertyRegistry registry) {
        registry.add("claimsaathi.ocr-command", Scans::command);
    }

    @Test
    void readsAScannedPolicyAndShowsItsWordsOnlyToTheOwner() throws Exception {
        jdbc.sql("DELETE FROM cases").update();
        String me = signUp();
        String url = uploadedCase(me);
        upload(me, url, "POLICY", Scans.scan(demoPdf("insurance-policy.pdf"), Scans.OFFICE)).andExpect(status().isCreated());
        as(me, post(url + "/process")).andExpect(status().isAccepted());
        assertThat(worker.runOne()).isTrue();
        // Sorted by type: BILL, DECISION, POLICY
        var documents = body(as(me, get(url)).andExpect(jsonPath("$.summary.status").value("NEEDS_REVIEW"))
                .andExpect(jsonPath("$.documents[0].scanned").value(false)).andExpect(jsonPath("$.documents[2].scanned").value(true))
                .andExpect(jsonPath("$.documents[2].status").value("TEXT_READ"))).get("documents");
        String policy = url + "/documents/" + documents.get(2).get("id").asString() + "/pages/2/scan";
        as(me, get(policy)).andExpect(jsonPath("$.rotation").value(0)).andExpect(jsonPath("$.words[0].text").value("3."))
                .andExpect(jsonPath("$.words[0].x").isNumber());
        as(me, get(url + "/documents/" + documents.get(0).get("id").asString() + "/pages/1/scan")).andExpect(status().isNoContent());
        as(signUp(), get(policy)).andExpect(status().isNotFound());
        as(me, post(url + "/policy/search").contentType(MediaType.APPLICATION_JSON).content("{\"question\":\"What is the maximum room rent per day?\"}"))
                .andExpect(jsonPath("$.clauses[0].section").value("4.1")).andExpect(jsonPath("$.clauses[0].page").value(2))
                .andExpect(jsonPath("$.clauses[0].text").value(containsString("Rs. 5,000 per day")));
    }
}
