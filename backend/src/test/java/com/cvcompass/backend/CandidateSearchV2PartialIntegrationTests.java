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
    @Autowired com.cvcompass.backend.search.repository.CandidateSearchV2Repository searchRepository;
    @Autowired com.cvcompass.backend.search.config.SearchV2Properties searchProperties;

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

    @Test
    void fullGroupWithUnknownFilterIsNotDowngradedByAPartialGroup() throws Exception {
        long title = title(unique("H1 role"));
        long a = company(unique("H1 A"), null, "USER");
        String product = "h1prod" + UUID.randomUUID().toString().replace("-", "").substring(0, 8);
        long candidate = profile();
        experience(candidate, a, title); // meets every condition (no products => unknown)
        experience(candidate, a, null); // only a partial match
        indexer.rebuild(candidate);
        var rows =
                query(
                                "\"titles\":{\"ids\":["
                                        + title
                                        + "],\"equivalent\":false},\"companies\":{\"ids\":["
                                        + a
                                        + "]},\"products\":{\"text\":[\""
                                        + product
                                        + "\"]}",
                                "\"provinces\":[\"binh duong\"]",
                                30,
                                null)
                        .path("content");
        assertThat(ids(rows)).containsExactly(candidate);
        assertThat(rows.get(0).path("group").asString()).isEqualTo("UNKNOWN");
    }

    @Test
    void partialRowWithoutFreeTextScoreStillGetsACursor() throws Exception {
        long a = company(unique("M1 A"), null, "USER");
        long first = profile();
        experience(first, a, null);
        long second = profile();
        experience(second, a, null);
        indexer.rebuild(first);
        indexer.rebuild(second);
        String position = "\"companies\":{\"ids\":[" + a + "]},\"freeText\":[\"qqzzvvxx\"]";
        var page = query(position, 1, null);
        assertThat(page.path("content").size()).isEqualTo(1);
        assertThat(page.path("content").get(0).path("group").asString()).isEqualTo("PARTIAL");
        assertThat(page.path("hasNext").asBoolean()).isTrue();
        var next = query(position, 1, page.path("nextCursor").asString());
        assertThat(next.path("content").size()).isEqualTo(1);
        assertThat(ids(page.path("content")))
                .doesNotContainAnyElementsOf(ids(next.path("content")));
    }

    @Test
    void shortOrSymbolOnlyFreeTextSkipsTheWordStartRule() throws Exception {
        long candidate = profile();
        product(candidate, experience(candidate, null, null), "ABC-TV");
        indexer.rebuild(candidate);
        for (String text : new String[] {"ab", "%", "_", "\\", "(", "."}) {
            String position = "\"freeText\":[" + json.writeValueAsString(text) + "]";
            var rows = query(position, 30, null).path("content");
            if (!text.equals("ab")) assertThat(ids(rows)).doesNotContain(candidate);
            var request =
                    com.cvcompass.backend.search.dto.CandidateSearchV2Request.from(
                            json.readTree("{\"position\":{" + position + "},\"limit\":30}"));
            assertThat(
                            searchRepository
                                    .prepare(request, searchProperties, 30)
                                    .sql()
                                    .contains("free0Like"))
                    .isFalse();
        }
        var request =
                com.cvcompass.backend.search.dto.CandidateSearchV2Request.from(
                        json.readTree("{\"position\":{\"freeText\":[\"abc\"]},\"limit\":30}"));
        assertThat(searchRepository.prepare(request, searchProperties, 30).sql())
                .contains("free0Like");
    }

    @Test
    void partialPagesWalkTiesOnKindCountsScoreAndId() throws Exception {
        long title = title(unique("PG role"));
        long a = company(unique("PG A"), null, "USER");
        long child = company(unique("PG child"), a, "USER");
        String product = "pgprod" + UUID.randomUUID().toString().replace("-", "").substring(0, 8);
        var all = new ArrayList<Long>();
        long full = profile(); // title+company in one group: pk1=2, pk2=2
        experience(full, a, title);
        long split = profile(); // same pk1, fewer kinds in the best group: pk2=1
        experience(split, a, null);
        experience(split, null, title);
        long direct1 = profile(); // pk1=1,pk2=1, same score: ordered by id
        experience(direct1, a, null);
        long direct2 = profile();
        experience(direct2, a, null);
        long viaChild = profile(); // pk1=1,pk2=1, lower score
        experience(viaChild, child, null);
        all.addAll(List.of(full, split, direct1, direct2, viaChild));
        for (long id : all) indexer.rebuild(id);
        String position =
                "\"titles\":{\"ids\":["
                        + title
                        + "],\"equivalent\":false},\"companies\":{\"ids\":["
                        + a
                        + "]},\"products\":{\"text\":[\""
                        + product
                        + "\"]}";
        var expected = ids(query(position, 30, null).path("content"));
        assertThat(expected).containsExactlyInAnyOrderElementsOf(all);
        for (int limit = 1; limit <= 2; limit++) {
            var walked = new ArrayList<Long>();
            String cursor = null;
            for (int n = 0; n < 10; n++) {
                var page = query(position, limit, cursor);
                walked.addAll(ids(page.path("content")));
                if (!page.path("hasNext").asBoolean()) break;
                cursor = page.path("nextCursor").asString();
            }
            assertThat(walked).containsExactlyElementsOf(expected);
        }
    }

    @Test
    void familyEvidenceNamesTheChipEachMemberStartsWith() throws Exception {
        String base1 = unique("Fam");
        String base2 = unique("Fym");
        long chip1 = company(base1, null, "USER");
        long chip2 = company(base2, null, "USER");
        long member1 = company(base1 + " Vina", null, "USER");
        long member2 = company(base2 + " Corp", null, "USER");
        long linked = profile();
        experience(linked, member2, null);
        long raw1 = profile();
        rawExperience(raw1, base1 + " Vina");
        long raw2 = profile();
        rawExperience(raw2, base2 + " Corp");
        for (long id : new long[] {linked, raw1, raw2}) indexer.rebuild(id);
        var rows =
                query("\"companies\":{\"ids\":[" + chip1 + "," + chip2 + "]}", 30, null)
                        .path("content");
        assertThat(ids(rows)).contains(linked, raw1, raw2);
        for (var row : rows) {
            if (!List.of(linked, raw1, raw2).contains(row.path("id").asLong())) continue;
            long expected = row.path("id").asLong() == raw1 ? chip1 : chip2;
            var match = row.path("matches").get(0);
            assertThat(match.path("kind").asString()).isEqualTo("COMPANY_NAME_FAMILY");
            assertThat(match.path("value").asLong()).isEqualTo(expected);
        }
        assertThat(member1).isPositive();
    }

    @Test
    void chipsSplitAcrossPositionsOrGroupsOnlyEverReachPartial() throws Exception {
        long title = title(unique("SP role"));
        long a = company(unique("SP A"), null, "USER");
        String product = "spprod" + UUID.randomUUID().toString().replace("-", "").substring(0, 8);
        long split = profile(); // title and company live in different experiences
        experience(split, a, null);
        experience(split, null, title);
        long unlinked = profile(); // title with only unlinked raw company text (no catalog link)
        experience(unlinked, null, title);
        long freeSplit = profile(); // free text in another experience than the company
        experience(freeSplit, a, null);
        product(freeSplit, experience(freeSplit, null, null), product);
        for (long id : new long[] {split, unlinked, freeSplit}) indexer.rebuild(id);
        var position =
                "\"titles\":{\"ids\":["
                        + title
                        + "],\"equivalent\":false},\"companies\":{\"ids\":["
                        + a
                        + "]}";
        var rows = query(position, 30, null).path("content");
        assertThat(groupOf(rows, split)).isEqualTo("PARTIAL");
        assertThat(groupOf(rows, unlinked)).isEqualTo("PARTIAL");
        var freeRows =
                query(
                                "\"companies\":{\"ids\":["
                                        + a
                                        + "]},\"freeText\":[\""
                                        + product
                                        + "\"]",
                                30,
                                null)
                        .path("content");
        assertThat(groupOf(freeRows, freeSplit)).isEqualTo("PARTIAL");
    }

    @Test
    void groupsComeOutInExactEquivalentPartialUnknownOrder() throws Exception {
        long title = mappedTitle("SALES", "DIRECTOR");
        long equivalentTitle = mappedTitle("SALES", "DIRECTOR");
        long a = company(unique("OR A"), null, "USER");
        String product = "orprod" + UUID.randomUUID().toString().replace("-", "").substring(0, 8);
        long exact = profile();
        product(exact, experience(exact, a, title), product);
        long equivalent = profile();
        product(equivalent, experience(equivalent, a, equivalentTitle), product);
        long partial = profile();
        experience(partial, a, null);
        long unknown = profile();
        experience(unknown, a, title); // meets title+company, products unknown
        for (long id : new long[] {exact, equivalent, partial, unknown}) indexer.rebuild(id);
        var rows =
                query(
                                "\"titles\":{\"ids\":["
                                        + title
                                        + "]},\"companies\":{\"ids\":["
                                        + a
                                        + "]},\"products\":{\"text\":[\""
                                        + product
                                        + "\"]}",
                                30,
                                null)
                        .path("content");
        assertThat(ids(rows)).containsExactly(exact, equivalent, partial, unknown);
        var groups = new ArrayList<String>();
        rows.forEach(r -> groups.add(r.path("group").asString()));
        assertThat(groups).containsExactly("EXACT", "EQUIVALENT", "PARTIAL", "UNKNOWN");
    }

    private static String groupOf(JsonNode rows, long id) {
        for (var r : rows) if (r.path("id").asLong() == id) return r.path("group").asString();
        return null;
    }

    private long mappedTitle(String function, String seniority) {
        long id = title(unique("OR mapped"));
        jdbc.update(
                "UPDATE \"CATALOG\".\"ENTRIES\" SET"
                        + " \"FUNCTION_CODES\"=?::text[],\"SENIORITY_CODE\"=?,\"PROPOSED_LABEL\"='Synthetic'"
                        + " WHERE \"ID\"=?",
                new String[] {function},
                seniority,
                id);
        return id;
    }

    private void rawExperience(long candidate, String company) {
        jdbc.update(
                """
                INSERT INTO "CANDIDATE"."EXPERIENCES"
                  ("ID","CANDIDATE_ID","COMPANY_ID","TITLE_ID","TITLE_RAW","COMPANY_RAW","DATA","STATE","ORIGIN")
                VALUES (?,?,NULL,NULL,'Synthetic role',?,'{}','CONFIRMED','USER')
                """,
                UUID.randomUUID(),
                candidate,
                company);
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
        return query(position, null, limit, cursor);
    }

    private JsonNode query(String position, String filters, int limit, String cursor)
            throws Exception {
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
                                                        + "},"
                                                        + (filters == null
                                                                ? ""
                                                                : "\"filters\":{" + filters + "},")
                                                        + "\"limit\":"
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
