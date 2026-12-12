package com.cvcompass.backend;

import static org.assertj.core.api.Assertions.assertThat;

import com.cvcompass.backend.catalog.api.CatalogText;
import com.cvcompass.backend.search.service.SearchIndexer;
import java.net.URI;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.JsonNode;

@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
            "cv.candidate.publication.enabled=false", "cv.search.nightly-cron=-",
            "cv.search.v2.enabled=true", "cv.search.v2.suggestions-refresh-cron=-"
        })
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class CandidateSearchV2PartialIntegrationTests extends CandidateSearchTestSupport {
    private static final IsolatedPostgresSchema DATABASE = new IsolatedPostgresSchema();
    @Autowired SearchIndexer indexer;

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) throws Exception {
        DATABASE.configure(registry);
    }

    @AfterAll
    static void cleanup() throws Exception {
        new org.springframework.test.context.TestContextManager(
                        CandidateSearchV2PartialIntegrationTests.class)
                .getTestContext()
                .markApplicationContextDirty(DirtiesContext.HierarchyMode.EXHAUSTIVE);
        DATABASE.close();
    }

    @BeforeEach
    void setup() throws Exception {
        login();
    }

    @Test
    void partialGroupSitsBetweenEquivalentAndUnknownAndPaginatesWithoutGaps() throws Exception {
        long title = title(unique("PT role"));
        long a = company(unique("PT A"), null, "USER");
        long b = company(unique("PT B"), null, "USER");
        String product = "ptomachi" + UUID.randomUUID().toString().replace("-", "").substring(0, 8);
        long exact = profile();
        product(exact, experience(exact, a, title), product);
        long unknown = profile();
        experience(unknown, a, title);
        long twoKinds = profile();
        experience(twoKinds, b, title);
        experience(twoKinds, a, null);
        long oneKind = profile();
        experience(oneKind, a, null);
        long none = profile();
        experience(none, b, null);
        for (long id : new long[] {exact, unknown, twoKinds, oneKind, none}) indexer.rebuild(id);
        String position =
                "\"titles\":{\"ids\":["
                        + title
                        + "],\"equivalent\":false},\"companies\":{\"ids\":["
                        + a
                        + "]},\"products\":{\"text\":[\""
                        + product
                        + "\"]}";
        var rows = query(position, 30, null).path("content");
        var ids = ids(rows);
        assertThat(ids).containsExactly(exact, twoKinds, oneKind, unknown);
        assertThat(rows.get(0).path("group").asString()).isEqualTo("EXACT");
        assertThat(rows.get(1).path("group").asString()).isEqualTo("PARTIAL");
        assertThat(texts(rows.get(1).path("matchedKinds"))).containsExactly("TITLE", "COMPANY");
        assertThat(texts(rows.get(1).path("missingKinds"))).containsExactly("PRODUCT");
        assertThat(texts(rows.get(2).path("matchedKinds"))).containsExactly("COMPANY");
        assertThat(texts(rows.get(2).path("missingKinds"))).containsExactly("TITLE", "PRODUCT");
        assertThat(rows.get(3).path("group").asString()).isEqualTo("UNKNOWN");
        // Evidence of a partial hit comes from every position, not only the best one.
        assertThat(rows.get(1).path("matches").size()).isEqualTo(2);
        for (int limit = 1; limit <= 2; limit++) {
            var walked = new ArrayList<Long>();
            String cursor = null;
            for (int n = 0; n < 10; n++) {
                var page = query(position, limit, cursor);
                walked.addAll(ids(page.path("content")));
                if (!page.path("hasNext").asBoolean()) break;
                cursor = page.path("nextCursor").asString();
            }
            assertThat(walked).containsExactlyElementsOf(ids).doesNotHaveDuplicates();
        }
    }

    @Test
    void shortFreeTextMatchesTheStartOfAWordButNotItsMiddle() throws Exception {
        long candidate = profile();
        UUID row = experience(candidate, null, null);
        product(candidate, row, "ABC-TV");
        indexer.rebuild(candidate);
        assertThat(ids(query("\"freeText\":[\"abc\"]", 30, null).path("content")))
                .contains(candidate);
        assertThat(ids(query("\"freeText\":[\"bc\"]", 30, null).path("content")))
                .doesNotContain(candidate);
    }

    @Test
    void companyNameFamilyIsWholeNamePlusSpaceAndSkipsGenericWords() throws Exception {
        String base = unique("Xco");
        long chip = company(base, null, "USER");
        long family = company(base + " Vina Electronics", null, "USER");
        long other = company(base + "y Corp", null, "USER");
        long viet = company("Viet", null, "USER");
        long vietOther = company(unique("Viet Pharma"), null, "USER");
        long familyCandidate = profile();
        experience(familyCandidate, family, null);
        long otherCandidate = profile();
        experience(otherCandidate, other, null);
        long vietCandidate = profile();
        experience(vietCandidate, vietOther, null);
        for (long id : new long[] {familyCandidate, otherCandidate, vietCandidate})
            indexer.rebuild(id);
        var rows = query("\"companies\":{\"ids\":[" + chip + "]}", 30, null).path("content");
        assertThat(ids(rows)).containsExactly(familyCandidate);
        assertThat(rows.get(0).path("matches").get(0).path("kind").asString())
                .isEqualTo("COMPANY_NAME_FAMILY");
        assertThat(ids(query("\"companies\":{\"ids\":[" + viet + "]}", 30, null).path("content")))
                .doesNotContain(vietCandidate);
        assertThat(
                        ids(
                                query(
                                                "\"companies\":{\"ids\":["
                                                        + chip
                                                        + "],\"includeGroup\":false}",
                                                30,
                                                null)
                                        .path("content")))
                .doesNotContain(familyCandidate);
    }

    private static List<String> texts(JsonNode array) {
        var out = new ArrayList<String>();
        array.forEach(n -> out.add(n.asString()));
        return out;
    }

    private static List<Long> ids(JsonNode rows) {
        var out = new ArrayList<Long>();
        rows.forEach(r -> out.add(r.path("id").asLong()));
        return out;
    }

    private long profile() {
        return candidate("Synthetic partial profile", null, null, null, null, null, null, 0);
    }

    private UUID experience(long candidate, Long company, Long title) {
        UUID id = UUID.randomUUID();
        jdbc.update(
                """
                INSERT INTO "CANDIDATE"."EXPERIENCES"
                  ("ID","CANDIDATE_ID","COMPANY_ID","TITLE_ID","TITLE_RAW","COMPANY_RAW","DATA","STATE","ORIGIN")
                VALUES (?,?,?,?,?,?,'{}','CONFIRMED','USER')
                """,
                id,
                candidate,
                company,
                title,
                "Synthetic role " + title,
                "Synthetic company " + company);
        return id;
    }

    private void product(long candidate, UUID experience, String text) {
        jdbc.update(
                """
                INSERT INTO "CANDIDATE"."EXPERIENCE_PRODUCTS"
                  ("CANDIDATE_ID","EXPERIENCE_ID","NAME_RAW","NAME_FOLDED","DOMAIN_CODE","STATE","ORIGIN","DELETED")
                VALUES (?,?,?,?,'FMCG','CONFIRMED','USER',false)
                """,
                candidate,
                experience,
                text,
                CatalogText.fold(text));
    }

    private JsonNode query(String position, int limit, String cursor) throws Exception {
        HttpResponse<String> response =
                client.send(
                        session.request(
                                        URI.create(
                                                "http://localhost:"
                                                        + port
                                                        + "/api/candidates/search/v2"))
                                .header("Content-Type", "application/json")
                                .POST(
                                        HttpRequest.BodyPublishers.ofString(
                                                "{\"position\":{"
                                                        + position
                                                        + "},\"limit\":"
                                                        + limit
                                                        + ",\"cursor\":"
                                                        + (cursor == null
                                                                ? "null"
                                                                : "\"" + cursor + "\"")
                                                        + "}"))
                                .build(),
                        HttpResponse.BodyHandlers.ofString());
        assertThat(response.statusCode()).isEqualTo(200);
        return json.readTree(response.body());
    }
}
