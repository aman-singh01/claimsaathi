package com.claimsaathi.appeals;

import com.claimsaathi.IntegrationTest;
import com.claimsaathi.demo.DemoCase;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class LetterFlowTest extends IntegrationTest {
    @Autowired DemoCase demo;

    @BeforeEach
    void emptyQueue() {
        jdbc.sql("DELETE FROM cases").update();
    }

    private void check(String token, String url, String claim) throws Exception {
        as(token, put(url + "/extraction").contentType(MediaType.APPLICATION_JSON).content(claim)).andExpect(status().isNoContent());
        as(token, post(url + "/audit")).andExpect(status().isAccepted());
        assertThat(worker.runOne()).isTrue();
    }

    private String checkedCase(String token) throws Exception {
        String url = uploadedCase(token);
        as(token, post(url + "/process")).andExpect(status().isAccepted());
        worker.runOne();
        as(token, get(url + "/letter")).andExpect(status().isConflict());
        check(token, url, json.writeValueAsString(demo.context()));
        return url;
    }

    private ResultActions save(String token, String url, String text, String basis) throws Exception {
        return as(token, put(url + "/letter").contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("content", text, "basis", basis))));
    }

    @Test
    void draftsSavesPrintsAndStartsAgain() throws Exception {
        String me = signUp();
        String url = checkedCase(me);
        var draft = body(as(me, get(url + "/letter")).andExpect(status().isOk())
                .andExpect(jsonPath("$.saved").value(false)).andExpect(jsonPath("$.outdated").value(false)));
        String text = draft.get("content").asString();
        String basis = draft.get("basis").asString();
        assertThat(text).contains("deductions of Rs. 28,500", "- Orthopaedic implant: Rs. 15,000 deducted", "Policy clause 4.2 (page 2)")
                .doesNotContain("Surgeon");

        save(me, url, text.replace("[Your name]", "Demo\u0000 Patient"), basis).andExpect(status().isNoContent());
        as(me, get(url + "/letter")).andExpect(jsonPath("$.saved").value(true)).andExpect(jsonPath("$.outdated").value(false))
                .andExpect(jsonPath("$.content").value(containsString("Demo Patient")));
        byte[] pdf = as(me, get(url + "/letter/pdf")).andExpect(status().isOk())
                .andExpect(content().contentType(MediaType.APPLICATION_PDF)).andReturn().getResponse().getContentAsByteArray();
        try (var document = Loader.loadPDF(pdf)) {
            assertThat(new PDFTextStripper().getText(document).replace('\u00a0', ' ')).contains("Rs. 28,500", "Demo Patient");
        }

        save(me, url, " ", basis).andExpect(status().isBadRequest());
        save(me, url, "x".repeat(50_001), basis).andExpect(status().isBadRequest());
        save(me, url, "x", "guess").andExpect(status().isBadRequest());
        save(me, url, "नमस्ते", basis).andExpect(status().isNoContent());
        as(me, get(url + "/letter/pdf")).andExpect(status().isBadRequest()).andExpect(jsonPath("$.detail").value(containsString("cannot show")));

        as(me, delete(url + "/letter")).andExpect(status().isNoContent());
        as(me, get(url + "/letter")).andExpect(jsonPath("$.saved").value(false)).andExpect(jsonPath("$.content").value(text));
    }

    @Test
    void aSavedLetterIsKeptButMarkedWhenTheResultsChange() throws Exception {
        String me = signUp();
        String url = checkedCase(me);
        String basis = body(as(me, get(url + "/letter"))).get("basis").asString();
        save(me, url, "My own words", basis).andExpect(status().isNoContent());
        String same = json.writeValueAsString(demo.context());
        check(me, url, same);
        as(me, get(url + "/letter")).andExpect(jsonPath("$.outdated").value(false));
        String changed = same.replace("Orthopaedic implant", "Knee implant");
        assertThat(changed).isNotEqualTo(same);
        check(me, url, changed);
        as(me, get(url + "/letter")).andExpect(jsonPath("$.outdated").value(true)).andExpect(jsonPath("$.content").value("My own words"));
        // Saving more edits to the old letter does not make it match the new results
        save(me, url, "My own words, edited", basis).andExpect(status().isNoContent());
        as(me, get(url + "/letter")).andExpect(jsonPath("$.outdated").value(true));
    }

    @Test
    void anotherUserCannotReachALetterAndDeletingTheCaseRemovesIt() throws Exception {
        String me = signUp();
        String url = checkedCase(me);
        String basis = body(as(me, get(url + "/letter"))).get("basis").asString();
        save(me, url, "Private", basis).andExpect(status().isNoContent());
        String stranger = signUp();
        for (var request : List.of(get(url + "/letter"), get(url + "/letter/pdf"), delete(url + "/letter"))) {
            as(stranger, request).andExpect(status().isNotFound());
        }
        save(stranger, url, "Mine now", basis).andExpect(status().isNotFound());
        mvc.perform(get(url + "/letter")).andExpect(status().isUnauthorized());
        as(me, get(url + "/letter")).andExpect(jsonPath("$.content").value("Private"));
        as(me, delete(url)).andExpect(status().isNoContent());
        assertThat(jdbc.sql("SELECT count(*) FROM letters").query(Integer.class).single()).isZero();
    }
}
