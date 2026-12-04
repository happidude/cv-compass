package com.cvcompass.backend;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
            "cv.candidate.publication.enabled=false",
            "cv.search.nightly-cron=-",
            "cv.search.v2.enabled=false"
        })
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class SuggestionsDisabledIntegrationTests extends CandidateSearchTestSupport {
    private static final IsolatedPostgresSchema DATABASE = new IsolatedPostgresSchema();

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) throws Exception {
        DATABASE.configure(registry);
    }

    @AfterAll
    static void cleanup() throws Exception {
        new org.springframework.test.context.TestContextManager(
                        SuggestionsDisabledIntegrationTests.class)
                .getTestContext()
                .markApplicationContextDirty(DirtiesContext.HierarchyMode.EXHAUSTIVE);
        DATABASE.close();
    }

    @Test
    void disabledInputEndpointsReturn404() throws Exception {
        login();
        for (String endpoint : java.util.List.of("parse", "person")) {
            var response =
                    client.send(
                            session.request(
                                            URI.create(
                                                    "http://localhost:"
                                                            + port
                                                            + "/api/candidates/search/v2/"
                                                            + endpoint))
                                    .header("Content-Type", "application/json")
                                    .POST(
                                            HttpRequest.BodyPublishers.ofString(
                                                    "{\"text\":\"synthetic\"}"))
                                    .build(),
                            HttpResponse.BodyHandlers.ofString());
            assertThat(response.statusCode()).isEqualTo(404);
        }
        assertThat(get("/api/candidates/search/v2/options").statusCode()).isEqualTo(404);
    }

    @Test
    void disabledEndpointReturns404WithAuthenticatedCsrfRequest() throws Exception {
        login();
        var response =
                client.send(
                        session.request(
                                        URI.create(
                                                "http://localhost:"
                                                        + port
                                                        + "/api/candidates/search/v2/suggest"))
                                .header("Content-Type", "application/json")
                                .POST(
                                        HttpRequest.BodyPublishers.ofString(
                                                "{\"text\":\"synthetic\"}"))
                                .build(),
                        HttpResponse.BodyHandlers.ofString());
        assertThat(response.statusCode()).isEqualTo(404);
    }

    @Test
    void disabledSearchReturns404WithAuthenticatedCsrfRequest() throws Exception {
        login();
        var response =
                client.send(
                        session.request(
                                        URI.create(
                                                "http://localhost:"
                                                        + port
                                                        + "/api/candidates/search/v2"))
                                .header("Content-Type", "application/json")
                                .POST(
                                        HttpRequest.BodyPublishers.ofString(
                                                "{\"filters\":{\"gender\":\"MALE\"}}"))
                                .build(),
                        HttpResponse.BodyHandlers.ofString());
        assertThat(response.statusCode()).isEqualTo(404);
    }
}
