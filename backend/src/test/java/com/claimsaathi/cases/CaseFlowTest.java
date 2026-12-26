package com.claimsaathi.cases;

import com.claimsaathi.IntegrationTest;
import com.claimsaathi.demo.DemoCase;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.encryption.AccessPermission;
import org.apache.pdfbox.pdmodel.encryption.StandardProtectionPolicy;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.request.AbstractMockHttpServletRequestBuilder;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.asyncDispatch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class CaseFlowTest extends IntegrationTest {
    @Autowired DemoCase demo;
    @Autowired ExpiryCleanup cleanup;

    @BeforeEach
    void emptyQueue() {
        jdbc.sql("DELETE FROM cases").update();
    }

    private AbstractMockHttpServletRequestBuilder<?> putClaim(String url) {
        return put(url + "/extraction").contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(demo.context()));
    }

    private static byte[] pdf(int pages, boolean locked) throws Exception {
        try (PDDocument document = new PDDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            for (int i = 0; i < pages; i++) {
                document.addPage(new PDPage());
            }
            if (locked) {
                document.protect(new StandardProtectionPolicy("owner", "user", new AccessPermission()));
            }
            document.save(out);
            return out.toByteArray();
        }
    }

    @Test
    void goesFromUploadToFindings() throws Exception {
        String me = signUp();
        String url = uploadedCase(me);
        as(me, post(url + "/audit")).andExpect(status().isConflict());
        as(me, post(url + "/process")).andExpect(status().isAccepted()).andExpect(jsonPath("$.status").value("PROCESSING"));
        as(me, post(url + "/process")).andExpect(status().isConflict());
        upload(me, url, "BILL", demoPdf("hospital-bill.pdf")).andExpect(status().isConflict());
        as(me, putClaim(url)).andExpect(status().isConflict());

        assertThat(worker.runOne()).isTrue();
        as(me, get(url)).andExpect(jsonPath("$.summary.status").value("NEEDS_REVIEW"))
                .andExpect(jsonPath("$.documents[0].fileName").value("BILL.pdf"))
                .andExpect(jsonPath("$.documents[?(@.type=='POLICY')].pageCount").value(4))
                .andExpect(jsonPath("$.documents[?(@.status=='TEXT_READ')].length()").value(org.hamcrest.Matchers.hasSize(3)));
        assertThat(jdbc.sql("SELECT content FROM document_pages WHERE content LIKE '%Amount paid%'").query(String.class).single())
                .contains("102500.00");

        as(me, get(url + "/extraction")).andExpect(status().isNoContent());
        as(me, post(url + "/audit")).andExpect(status().isConflict());
        as(me, putClaim(url)).andExpect(status().isNoContent());
        as(me, get(url + "/findings")).andExpect(status().isConflict());
        as(me, post(url + "/audit")).andExpect(status().isAccepted());
        assertThat(worker.runOne()).isTrue();
        as(me, get(url + "/findings")).andExpect(status().isOk()).andExpect(jsonPath("$.disputed").value(28500.00));

        upload(me, url, "BILL", demoPdf("hospital-bill.pdf")).andExpect(jsonPath("$.summary.status").value("DRAFT"));
        as(me, get(url + "/findings")).andExpect(status().isConflict());
        as(me, get(url + "/extraction")).andExpect(status().isNoContent());
    }

    @Test
    void anotherUserCannotSeeOrChangeACase() throws Exception {
        String url = uploadedCase(signUp());
        String stranger = signUp();
        for (var request : List.of(get(url), get(url + "/events"), get(url + "/extraction"), get(url + "/findings"),
                post(url + "/process"), post(url + "/audit"), delete(url))) {
            as(stranger, request).andExpect(status().isNotFound());
        }
        as(stranger, putClaim(url)).andExpect(status().isNotFound());
        String file = url + "/documents/" + jdbc.sql("SELECT id FROM documents LIMIT 1").query(String.class).single() + "/file";
        as(stranger, get(file)).andExpect(status().isNotFound());
        String strangersCase = newCase(stranger);
        as(stranger, get(file.replace(url, strangersCase))).andExpect(status().isNotFound());
        as(stranger, delete(strangersCase)).andExpect(status().isNoContent());
        upload(stranger, url, "BILL", demoPdf("hospital-bill.pdf")).andExpect(status().isNotFound());
        as(stranger, get("/api/cases")).andExpect(jsonPath("$.length()").value(0));
    }

    @Test
    void demoWorksWithoutSigningUpButCannotUpload() throws Exception {
        var session = body(mvc.perform(post("/api/demo")).andExpect(status().isCreated()));
        String token = session.get("accessToken").asString();
        String url = "/api/cases/" + session.get("caseId").asString();
        upload(token, url, "BILL", demoPdf("hospital-bill.pdf")).andExpect(status().isForbidden());
        String policy = body(as(token, get(url))).get("documents").get(2).get("id").asString();
        as(token, get(url + "/documents/" + policy + "/file")).andExpect(status().isOk())
                .andExpect(content().contentType(MediaType.APPLICATION_PDF)).andExpect(content().bytes(demoPdf("insurance-policy.pdf")));
        as(token, post(url + "/process")).andExpect(status().isAccepted());
        worker.runOne();
        as(token, post(url + "/audit")).andExpect(status().isAccepted());
        worker.runOne();
        as(token, get(url + "/findings")).andExpect(jsonPath("$.disputed").value(28500.00));

        var stream = as(token, get(url + "/events")).andReturn();
        stream.getAsyncResult(5000);
        mvc.perform(asyncDispatch(stream)).andExpect(content().string(containsString("Reading the hospital bill")))
                .andExpect(content().string(containsString("Results are ready")));
    }

    @Test
    void refusesFilesThatAreNotPdfsAndMissingDocuments() throws Exception {
        String me = signUp();
        String url = newCase(me);
        upload(me, url, "BILL", "MZ not a pdf".getBytes(StandardCharsets.UTF_8)).andExpect(status().isBadRequest());
        upload(me, url, "BILL", new byte[0]).andExpect(status().isBadRequest());
        upload(me, url, "SELFIE", demoPdf("hospital-bill.pdf")).andExpect(status().isBadRequest());
        as(me, multipart(url + "/documents").param("type", "BILL")).andExpect(status().isBadRequest());
        as(me, post(url + "/process")).andExpect(status().isConflict());
    }

    @ParameterizedTest
    @CsvSource({"C:\\Users\\me\\bill.pdf, bill.pdf", "../../etc/bill.pdf, bill.pdf", "a/b\\c.pdf, c.pdf", "folder/, document.pdf"})
    void keepsOnlyTheNameOfAnUploadedFile(String sent, String shown) throws Exception {
        String me = signUp();
        String url = newCase(me);
        MockMultipartFile file = new MockMultipartFile("file", sent, "application/pdf", demoPdf("hospital-bill.pdf"));
        as(me, multipart(url + "/documents").file(file).param("type", "BILL")).andExpect(status().isCreated())
                .andExpect(jsonPath("$.documents[0].fileName").value(shown));
    }

    @Test
    void badPdfsFailAtOnceWithAClearReasonAndCanBeReplaced() throws Exception {
        String me = signUp();
        String url = uploadedCase(me);
        var bad = List.of(new Object[]{pdf(1, true), "password"}, new Object[]{pdf(101, false), "100 pages"},
                new Object[]{"%PDF-1.7 broken".getBytes(StandardCharsets.UTF_8), "damaged"});
        for (Object[] example : bad) {
            upload(me, url, "BILL", (byte[]) example[0]).andExpect(status().isCreated());
            as(me, post(url + "/process")).andExpect(status().isAccepted());
            assertThat(worker.runOne()).isTrue();
            as(me, get(url)).andExpect(jsonPath("$.summary.status").value("FAILED"))
                    .andExpect(jsonPath("$.summary.failureReason").value(containsString((String) example[1])));
        }
        upload(me, url, "BILL", pdf(1, false));
        as(me, post(url + "/process")).andExpect(status().isAccepted());
        worker.runOne();
        as(me, get(url)).andExpect(jsonPath("$.documents[0].status").value("NEEDS_OCR"));
    }

    @Test
    void deletingACaseRemovesItsRowsAndFiles() throws Exception {
        String me = signUp();
        String url = uploadedCase(me);
        List<String> keys = jdbc.sql("SELECT storage_key FROM documents").query(String.class).list();
        assertThat(keys).hasSize(3).allMatch(k -> Files.exists(Path.of("target/test-uploads", k)));
        as(me, delete(url)).andExpect(status().isNoContent());
        as(me, get(url)).andExpect(status().isNotFound());
        assertThat(keys).noneMatch(k -> Files.exists(Path.of("target/test-uploads", k)));
        assertThat(jdbc.sql("SELECT count(*) FROM documents").query(Integer.class).single()).isZero();
    }

    @Test
    void cleanupRemovesExpiredCasesAndOnlyOldOrphans() throws Exception {
        uploadedCase(signUp());
        Path kept = Path.of("target/test-uploads", jdbc.sql("SELECT storage_key FROM documents LIMIT 1").query(String.class).single());
        Path orphan = Files.writeString(Path.of("target/test-uploads", java.util.UUID.randomUUID().toString()), "x");
        kept.toFile().setLastModified(0);
        cleanup.run();
        assertThat(orphan).exists();
        orphan.toFile().setLastModified(0);
        cleanup.run();
        assertThat(orphan).doesNotExist();
        assertThat(kept).exists();
        jdbc.sql("UPDATE cases SET expires_at = now() - interval '1 second'").update();
        cleanup.run();
        assertThat(kept).doesNotExist();
    }

    @Test
    void limitsCasesPerUser() throws Exception {
        String me = signUp();
        for (int i = 0; i < 20; i++) {
            newCase(me);
        }
        as(me, post("/api/cases").contentType(MediaType.APPLICATION_JSON).content("{\"title\":\"x\"}")).andExpect(status().isConflict());
    }
}
