package com.claimsaathi;

import com.claimsaathi.jobs.JobWorker;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.AbstractMockHttpServletRequestBuilder;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Runs against a real PostgreSQL. The background poller is off, so tests decide when jobs run. */
@SpringBootTest(properties = {"claimsaathi.worker-enabled=false", "claimsaathi.auth-requests-per-minute=100000", "claimsaathi.requests-per-minute=100000",
        "claimsaathi.upload-dir=target/test-uploads"})
@AutoConfigureMockMvc
public abstract class IntegrationTest {
    @ServiceConnection
    static final PostgreSQLContainer DB = new PostgreSQLContainer(
            DockerImageName.parse("pgvector/pgvector:pg17").asCompatibleSubstituteFor("postgres"));

    static {
        DB.start();
    }

    @Autowired protected MockMvc mvc;
    @Autowired protected JsonMapper json;
    @Autowired protected JdbcClient jdbc;
    @Autowired protected JobWorker worker;

    protected static final String PASSWORD = "correct horse battery";

    protected static String credentials(String email, String password) {
        return "{\"email\":\"%s\",\"password\":\"%s\"}".formatted(email, password);
    }

    protected JsonNode body(ResultActions result) throws Exception {
        return json.readTree(result.andReturn().getResponse().getContentAsString());
    }

    /** Registers a new user and returns their access token. */
    protected String signUp() throws Exception {
        return body(mvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON)
                .content(credentials(UUID.randomUUID() + "@example.com", PASSWORD)))
                .andExpect(status().isCreated())).get("accessToken").asString();
    }

    protected ResultActions as(String token, AbstractMockHttpServletRequestBuilder<?> request) throws Exception {
        return mvc.perform(request.header("Authorization", "Bearer " + token));
    }

    protected String newCase(String token) throws Exception {
        return "/api/cases/" + body(as(token, post("/api/cases").contentType(MediaType.APPLICATION_JSON)
                .content("{\"title\":\"My claim\"}")).andExpect(status().isCreated())).get("id").asString();
    }

    protected ResultActions upload(String token, String caseUrl, String type, byte[] content) throws Exception {
        return as(token, multipart(caseUrl + "/documents")
                .file(new MockMultipartFile("file", "C:\\docs\\" + type + ".pdf", "application/pdf", content)).param("type", type));
    }

    protected static byte[] demoPdf(String name) throws Exception {
        try (var in = IntegrationTest.class.getResourceAsStream("/demo/" + name)) {
            return in.readAllBytes();
        }
    }

    /** A case with the three demo documents, not processed yet. */
    protected String uploadedCase(String token) throws Exception {
        String url = newCase(token);
        upload(token, url, "BILL", demoPdf("hospital-bill.pdf")).andExpect(status().isCreated());
        upload(token, url, "POLICY", demoPdf("insurance-policy.pdf")).andExpect(status().isCreated());
        upload(token, url, "DECISION", demoPdf("claim-decision.pdf")).andExpect(status().isCreated());
        return url;
    }
}
