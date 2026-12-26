package com.claimsaathi;

import com.claimsaathi.demo.DemoCase;
import com.claimsaathi.extraction.LanguageModel;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.request.AbstractMockHttpServletRequestBuilder;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Asks Spring for every route, so a new one is checked without anyone remembering to add it here. */
@TestPropertySource(properties = "claimsaathi.ai-enabled=true")
class RouteAccessTest extends IntegrationTest {
    private static final Set<String> PUBLIC = Set.of("POST /api/auth/register", "POST /api/auth/login", "POST /api/auth/refresh",
            "POST /api/auth/logout", "POST /api/demo", "GET /api/demo/settings", "GET /api/demo/case", "GET /api/demo/report");
    private static final String UPLOAD = "POST /api/cases/{id}/documents";

    @Autowired @Qualifier("requestMappingHandlerMapping") RequestMappingHandlerMapping mapping;
    @Autowired DemoCase demo;
    @MockitoBean LanguageModel model;
    private String owner;
    private String url;
    private String document;

    @BeforeEach
    void finishedCase() throws Exception {
        jdbc.sql("DELETE FROM cases").update();
        when(model.name()).thenReturn("fake");
        when(model.ask(any(), any(), any())).thenReturn(new LanguageModel.Answer("null", 1, 2));
        owner = signUp();
        url = uploadedCase(owner);
        document = body(as(owner, get(url))).get("documents").get(0).get("id").asString();
        as(owner, post(url + "/process")).andExpect(status().isAccepted());
        assertThat(worker.runOne()).isTrue();
        jdbc.sql("UPDATE document_pages SET scan = CAST(? AS jsonb)").param("{\"rotation\":0,\"words\":[{\"text\":\"PRIVATE-WORD\",\"x\":0,\"y\":0,\"w\":0,\"h\":0}]}").update();
        as(owner, put(url + "/extraction").contentType(MediaType.APPLICATION_JSON).content(claim())).andExpect(status().isNoContent());
        as(owner, post(url + "/audit")).andExpect(status().isAccepted());
        assertThat(worker.runOne()).isTrue();
    }

    private String claim() {
        return json.writeValueAsString(demo.context());
    }

    /** Every route under /api, such as "GET /api/cases/{id}". */
    private Set<String> routes() {
        Set<String> routes = new TreeSet<>();
        mapping.getHandlerMethods().keySet().forEach(info -> info.getPatternValues().stream().filter(p -> p.startsWith("/api")).forEach(path -> {
            assertThat(info.getMethodsCondition().getMethods()).as("methods of " + path).isNotEmpty();
            info.getMethodsCondition().getMethods().forEach(method -> routes.add(method + " " + path));
        }));
        return routes;
    }

    private List<String> caseRoutes() {
        List<String> found = routes().stream().filter(r -> r.contains("{id}")).toList();
        assertThat(found).hasSizeGreaterThan(15);
        return found;
    }

    /** A request that would succeed for the right person, so only the missing right can stop it. */
    private AbstractMockHttpServletRequestBuilder<?> valid(String route, String caseUrl) throws Exception {
        String path = route.substring(route.indexOf(' ') + 1).replace("/api/cases/{id}", caseUrl).replace("{documentId}", document).replace("{page}", "1");
        if (route.equals(UPLOAD)) {
            return multipart(path).file(new MockMultipartFile("file", "bill.pdf", "application/pdf", demoPdf("hospital-bill.pdf"))).param("type", "BILL");
        }
        var request = request(HttpMethod.valueOf(route.substring(0, route.indexOf(' '))), path);
        String body = Map.of("PUT /api/cases/{id}/extraction", claim(),
                "PUT /api/cases/{id}/letter", "{\"content\":\"Changed\",\"basis\":\"x\"}",
                "POST /api/cases/{id}/policy/search", "{\"question\":\"What is the room rent limit?\"}",
                "POST /api/cases/{id}/policy/answer", "{\"question\":\"What is the room rent limit?\"}").get(route);
        return body == null ? request : request.contentType(MediaType.APPLICATION_JSON).content(body);
    }

    @Test
    void everyRouteNeedsASignInUnlessItIsListedAsPublic() throws Exception {
        Set<String> routes = routes();
        assertThat(routes).containsAll(PUBLIC);
        for (String route : routes) {
            if (!PUBLIC.contains(route)) {
                int status = mvc.perform(valid(route, url)).andReturn().getResponse().getStatus();
                assertThat(status).as(route + " without signing in").isEqualTo(401);
            }
        }
    }

    @Test
    void nobodyElseCanUseAnyRouteOfACase() throws Exception {
        String before = everythingTheOwnerSees();
        String visitor = body(mvc.perform(post("/api/demo")).andExpect(status().isCreated())).get("accessToken").asString();
        for (String someoneElse : List.of(signUp(), visitor)) {
            for (String route : caseRoutes()) {
                var response = as(someoneElse, valid(route, url)).andReturn().getResponse();
                // A visitor of the demo may not upload anywhere, which is refused first
                int expected = route.equals(UPLOAD) && someoneElse.equals(visitor) ? 403 : 404;
                assertThat(response.getStatus()).as(route + " by someone else").isEqualTo(expected);
                assertThat(response.getContentAsString()).as(route + " by someone else").doesNotContain("My claim", "BILL.pdf", "28500", "PRIVATE-WORD", "%PDF");
            }
        }
        assertThat(before).contains("My claim", "BILL.pdf", "28500", "PRIVATE-WORD", "%PDF");
        assertThat(everythingTheOwnerSees()).isEqualTo(before);
    }

    @Test
    void aDocumentCannotBeReachedThroughAnotherCase() throws Exception {
        String stranger = signUp();
        String strangersCase = newCase(stranger);
        List<String> documentRoutes = caseRoutes().stream().filter(r -> r.contains("{documentId}")).toList();
        assertThat(documentRoutes).isNotEmpty();
        for (String route : documentRoutes) {
            var response = as(stranger, valid(route, strangersCase)).andReturn().getResponse();
            assertThat(response.getStatus()).as(route).isIn(204, 404);
            assertThat(response.getContentAsString()).as(route).doesNotContain("PRIVATE-WORD", "%PDF");
        }
    }

    /** Also shows that these routes work for the owner, so a refusal above means something. */
    private String everythingTheOwnerSees() throws Exception {
        StringBuilder all = new StringBuilder();
        for (String route : caseRoutes()) {
            // The PDF of the letter contains the time it was made, and the events never end
            if (route.startsWith("GET") && !route.endsWith("/pdf") && !route.endsWith("/events")) {
                var response = as(owner, valid(route, url)).andReturn().getResponse();
                assertThat(response.getStatus()).as(route + " by the owner").isBetween(200, 204);
                all.append(route).append('\n').append(response.getContentAsString()).append('\n');
            }
        }
        return all.toString();
    }
}
