package com.cvcompass.backend;

import static org.assertj.core.api.Assertions.assertThat;

import com.cvcompass.backend.catalog.api.CatalogText;
import com.cvcompass.backend.search.config.SearchV2Properties;
import com.cvcompass.backend.search.service.SearchIndexer;
import java.math.BigDecimal;
import java.net.URI;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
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
            "cv.candidate.publication.enabled=false",
            "cv.search.nightly-cron=-",
            "cv.search.v2.enabled=true",
            "cv.search.v2.partial-enabled=false",
            "cv.search.v2.suggestions-refresh-cron=-"
        })
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class CandidateSearchV2AboutIntegrationTests extends CandidateSearchTestSupport {
    private static final IsolatedPostgresSchema DATABASE = new IsolatedPostgresSchema();
    @Autowired SearchIndexer indexer;
    @Autowired SearchV2Properties properties;

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) throws Exception {
        DATABASE.configure(registry);
    }

    @AfterAll
    static void cleanup() throws Exception {
        new org.springframework.test.context.TestContextManager(
                        CandidateSearchV2AboutIntegrationTests.class)
                .getTestContext()
                .markApplicationContextDirty(DirtiesContext.HierarchyMode.EXHAUSTIVE);
        DATABASE.close();
    }

    @BeforeEach
    void setup() throws Exception {
        login();
    }

    @Test
    void summaryAndObjectiveMatchWithAboutWeightAndSnippet() throws Exception {
        String word = word();
        long summary = candidateWithAbout("Experienced in " + word + " planning.", null);
        long objective = candidateWithAbout(null, "Seeking a " + word + " position.");
        long none = candidateWithAbout("Unrelated text only.", null);
        var rows = freeText(word).path("content");
        assertThat(ids(rows)).containsExactlyInAnyOrder(summary, objective);
        assertThat(ids(rows)).doesNotContain(none);
        for (var row : rows) {
            assertThat(row.path("score").asDouble()).isEqualTo(0.8);
            assertThat(row.path("viaReference").asBoolean()).isFalse();
            var match = row.path("matches").get(0);
            assertThat(match.path("criterion").asString()).isEqualTo("FREE_TEXT");
            assertThat(match.path("value").asString()).contains(word);
        }
        assertThat(kind(rows, summary)).isEqualTo("SUMMARY");
        assertThat(kind(rows, objective)).isEqualTo("OBJECTIVE");
        assertThat(
                        jdbc.queryForObject(
                                "SELECT \"ABOUT_FOLDED\" FROM \"SEARCH\".\"CANDIDATE_INDEX\" WHERE \"CANDIDATE_ID\"=?",
                                String.class,
                                objective))
                .isEqualTo(CatalogText.fold("Seeking a " + word + " position."));
        assertThat(
                        jdbc.queryForObject(
                                "SELECT \"ABOUT_FOLDED\" FROM \"SEARCH\".\"CANDIDATE_INDEX\" WHERE \"CANDIDATE_ID\"=?",
                                String.class,
                                candidateWithAbout(null, null)))
                .isNull();
    }

    @Test
    void snippetIsShortWordAlignedAndContainsTheKeyword() throws Exception {
        String word = word();
        String filler = "alpha beta gamma delta epsilon ";
        String text = filler.repeat(8) + word + " " + filler.repeat(8);
        long candidate = candidateWithAbout(text, null);
        var snippet =
                freeText(word)
                        .path("content")
                        .get(0)
                        .path("matches")
                        .get(0)
                        .path("value")
                        .asString();
        assertThat(ids(freeText(word).path("content"))).contains(candidate);
        assertThat(snippet.length()).isLessThanOrEqualTo(160);
        assertThat(snippet).contains(word);
        Set<String> words = new HashSet<>(List.of(text.split(" ")));
        for (String token : snippet.split(" ")) assertThat(words).contains(token);
    }

    @Test
    void referenceMatchRanksAfterDirectMatchEvenWithHigherScore() throws Exception {
        String word = word();
        var weight = properties.getReferenceWeight();
        properties.setReferenceWeight(BigDecimal.ONE);
        try {
            long viaAbout = candidateWithAbout("Works on " + word + " programs.", null);
            long viaReference = candidateWithReference(word + " director", false);
            long both = candidateWithReference(word + " director", false);
            ownTitle(both, word);
            long deleted = candidateWithReference(word + " director", true);
            var rows = freeText(word).path("content");
            assertThat(ids(rows)).doesNotContain(deleted);
            assertThat(ids(rows)).containsExactly(both, viaAbout, viaReference);
            assertThat(score(rows, viaReference)).isEqualTo(1.0);
            assertThat(score(rows, viaAbout)).isEqualTo(0.8);
            assertThat(via(rows, viaReference)).isTrue();
            assertThat(via(rows, viaAbout)).isFalse();
            assertThat(via(rows, both)).isFalse();
            var match = matchOf(rows, viaReference);
            assertThat(match.path("kind").asString()).isEqualTo("REFERENCE");
            assertThat(match.path("value").asString()).isEqualTo(word + " director");
        } finally {
            properties.setReferenceWeight(weight);
        }
    }

    @Test
    void referenceUsesDefaultWeightAndEveryKeywordMustComeFromReference() throws Exception {
        String one = word();
        String two = word();
        long onlyReference = candidateWithReference(one + " " + two, false);
        long mixed = candidateWithReference(two + " lead", false);
        ownTitle(mixed, one);
        var rows = freeText(one, two).path("content");
        assertThat(ids(rows)).containsExactly(mixed, onlyReference);
        assertThat(score(rows, onlyReference)).isEqualTo(0.5);
        assertThat(via(rows, onlyReference)).isTrue();
        assertThat(via(rows, mixed)).isFalse();
    }

    @Test
    void weightsComeFromProperties() throws Exception {
        String word = word();
        long candidate = candidateWithAbout("About " + word + " work.", null);
        var weight = properties.getAboutWeight();
        properties.setAboutWeight(new BigDecimal("0.6"));
        try {
            assertThat(score(freeText(word).path("content"), candidate)).isEqualTo(0.6);
        } finally {
            properties.setAboutWeight(weight);
        }
    }

    @Test
    void hometownBonusReordersCandidatesWithEqualScores() throws Exception {
        String word = word();
        // The hometown candidate gets the smaller ID, so only the bonus can put it first.
        long hometown = candidateWithAbout(null, null);
        long location = candidateWithAbout(null, null);
        for (long id : List.of(location, hometown)) ownTitle(id, word);
        setPlaces(location, "Bình Dương", null);
        setPlaces(hometown, "Hà Nội", "Bình Dương");
        indexer.rebuild(location);
        indexer.rebuild(hometown);
        var filtered = post(position(word), "\"provinces\":[\"binh duong\"]", null, null);
        assertThat(ids(filtered.path("content"))).containsExactly(hometown, location);
        assertThat(score(filtered.path("content"), hometown)).isEqualTo(1.05);
        assertThat(score(filtered.path("content"), location)).isEqualTo(1.0);
        var plain = freeText(word).path("content");
        assertThat(score(plain, hometown)).isEqualTo(1.0);
        // Tie without a bonus: higher candidate ID first.
        assertThat(ids(plain)).containsExactly(location, hometown);
        assertThat(hometown).isLessThan(location);
        assertThat(score(plain, location)).isEqualTo(1.0);
    }

    @Test
    void keysetPaginationCrossesTheReferenceBoundaryWithoutGapsOrDuplicates() throws Exception {
        String word = word();
        var expected = new ArrayList<Long>();
        var direct = new ArrayList<Long>();
        var reference = new ArrayList<Long>();
        for (int n = 0; n < 3; n++) {
            long id = candidateWithAbout(null, null);
            ownTitle(id, word);
            direct.add(id);
        }
        for (int n = 0; n < 3; n++) reference.add(candidateWithReference(word + " head", false));
        direct.sort(java.util.Comparator.reverseOrder());
        reference.sort(java.util.Comparator.reverseOrder());
        expected.addAll(direct);
        expected.addAll(reference);
        var seen = new ArrayList<Long>();
        String cursor = null;
        do {
            var page = post(position(word), "", 2, cursor);
            seen.addAll(ids(page.path("content")));
            cursor = page.path("hasNext").asBoolean() ? page.path("nextCursor").asString() : null;
        } while (cursor != null);
        assertThat(seen).isEqualTo(expected);
    }

    @Test
    void candidateWithoutExperienceMatchesThroughObjectiveAndReference() throws Exception {
        String word = word();
        String other = word();
        long objective = candidateWithoutExperience(null, "Fresh graduate in " + word + ".", null);
        long reference = candidateWithoutExperience(null, null, other + " manager");
        long unrelated = candidateWithoutExperience("Nothing relevant.", null, null);
        var first = freeText(word).path("content");
        assertThat(ids(first)).contains(objective).doesNotContain(reference, unrelated);
        assertThat(score(first, objective)).isEqualTo(0.8);
        assertThat(via(first, objective)).isFalse();
        assertThat(kind(first, objective)).isEqualTo("OBJECTIVE");
        assertThat(row(first, objective).path("bestExperience").isNull()).isTrue();
        var second = freeText(other).path("content");
        assertThat(ids(second)).contains(reference);
        assertThat(via(second, reference)).isTrue();
        assertThat(kind(second, reference)).isEqualTo("REFERENCE");
    }

    @Test
    void referenceNeverRepresentsACandidateWithADirectMatch() throws Exception {
        String word = word();
        var weight = properties.getReferenceWeight();
        properties.setReferenceWeight(BigDecimal.ONE);
        try {
            long candidate = candidateWithReference(word + " director", false);
            jdbc.update(
                    "UPDATE \"CANDIDATE\".\"PROFILES\" SET \"SUMMARY\"=? WHERE \"CANDIDATE_ID\"=?",
                    "Leads " + word + " teams.",
                    candidate);
            indexer.rebuild(candidate);
            var rows = freeText(word).path("content");
            assertThat(via(rows, candidate)).isFalse();
            assertThat(kind(rows, candidate)).isEqualTo("SUMMARY");
        } finally {
            properties.setReferenceWeight(weight);
        }
    }

    @Test
    void fuzzySnippetUsesTheMostSimilarWordInTheRightSource() throws Exception {
        long candidate =
                candidateWithAbout(
                        "Handles planning and budgets.", "Seeking logistics operations work.");
        var rows = freeText("logistcs").path("content");
        assertThat(ids(rows)).contains(candidate);
        assertThat(kind(rows, candidate)).isEqualTo("OBJECTIVE");
        assertThat(matchOf(rows, candidate).path("value").asString()).contains("logistics");
    }

    @Test
    void viaReferenceHoldsWithTitleAnchorWhenOnlyTheReferenceMatches() throws Exception {
        String word = word();
        long role = title(unique("anchor"));
        long direct = candidateWithAbout(null, null);
        long viaReference = candidateWithReference(word + " head", false);
        for (long id : List.of(direct, viaReference)) {
            jdbc.update(
                    "UPDATE \"CANDIDATE\".\"EXPERIENCES\" SET \"TITLE_ID\"=? WHERE \"CANDIDATE_ID\"=?",
                    role,
                    id);
        }
        ownTitle(direct, word);
        jdbc.update(
                "UPDATE \"CANDIDATE\".\"EXPERIENCES\" SET \"TITLE_ID\"=? WHERE \"CANDIDATE_ID\"=?",
                role,
                direct);
        indexer.rebuild(direct);
        indexer.rebuild(viaReference);
        var rows =
                post(
                                "\"titles\":{\"ids\":["
                                        + role
                                        + "],\"equivalent\":false},"
                                        + position(word),
                                "",
                                null,
                                null)
                        .path("content");
        assertThat(ids(rows)).containsExactly(direct, viaReference);
        assertThat(via(rows, viaReference)).isTrue();
        assertThat(via(rows, direct)).isFalse();
    }

    @Test
    void cursorInTheOldFormatIsRejected() throws Exception {
        String oldFormat =
                java.util.Base64.getUrlEncoder()
                        .withoutPadding()
                        .encodeToString(
                                ("1:0.500000:5:" + "a".repeat(64))
                                        .getBytes(java.nio.charset.StandardCharsets.US_ASCII));
        var response = rawPost(position(word()), "", 1, oldFormat);
        assertThat(response.statusCode()).isEqualTo(400);
    }

    private String word() {
        return "kw" + UUID.randomUUID().toString().replace("-", "");
    }

    private JsonNode freeText(String... words) throws Exception {
        return post(position(words), "", null, null);
    }

    private String position(String... words) {
        var quoted = new ArrayList<String>();
        for (String w : words) quoted.add("\"" + w + "\"");
        return "\"freeText\":[" + String.join(",", quoted) + "]";
    }

    private long candidateWithAbout(String summary, String objective) {
        long id = candidate("Synthetic profile", null, null, null, null, null, null, 0);
        jdbc.update(
                "UPDATE \"CANDIDATE\".\"PROFILES\" SET \"SUMMARY\"=?,\"BASIC\"=jsonb_build_object('objective',CAST(? AS text)) WHERE \"CANDIDATE_ID\"=?",
                summary,
                objective,
                id);
        experience(id);
        indexer.rebuild(id);
        return id;
    }

    private long candidateWithoutExperience(String summary, String objective, String reference) {
        long id = candidate("Synthetic profile", null, null, null, null, null, null, 0);
        jdbc.update(
                "UPDATE \"CANDIDATE\".\"PROFILES\" SET \"SUMMARY\"=?,\"BASIC\"=jsonb_build_object('objective',CAST(? AS text)) WHERE \"CANDIDATE_ID\"=?",
                summary,
                objective,
                id);
        if (reference != null) {
            jdbc.update(
                    "INSERT INTO \"CANDIDATE\".\"REFERENCES\" (\"CANDIDATE_ID\",\"STATE\",\"ORIGIN\",\"TITLE_RAW\",\"TITLE_FOLDED\") VALUES (?,'CONFIRMED','USER',?,?)",
                    id,
                    reference,
                    CatalogText.fold(reference));
        }
        indexer.rebuild(id);
        return id;
    }

    private long candidateWithReference(String title, boolean deleted) {
        long id = candidateWithAbout(null, null);
        jdbc.update(
                "INSERT INTO \"CANDIDATE\".\"REFERENCES\" (\"CANDIDATE_ID\",\"STATE\",\"ORIGIN\",\"DELETED\",\"TITLE_RAW\",\"TITLE_FOLDED\") VALUES (?,'CONFIRMED','USER',?,?,?)",
                id,
                deleted,
                title,
                CatalogText.fold(title));
        return id;
    }

    private void experience(long candidate) {
        jdbc.update(
                """
                INSERT INTO "CANDIDATE"."EXPERIENCES"
                  ("ID","CANDIDATE_ID","TITLE_RAW","COMPANY_RAW","DATA","STATE","ORIGIN")
                VALUES (?,?,'Synthetic role','Synthetic company','{}','CONFIRMED','USER')
                """,
                UUID.randomUUID(),
                candidate);
    }

    private void ownTitle(long candidate, String title) {
        jdbc.update(
                "UPDATE \"CANDIDATE\".\"EXPERIENCES\" SET \"TITLE_RAW\"=? WHERE \"CANDIDATE_ID\"=?",
                title,
                candidate);
        indexer.rebuild(candidate);
    }

    private void setPlaces(long id, String location, String hometown) {
        jdbc.update(
                "UPDATE \"CANDIDATE\".\"PROFILES\" SET \"LOCATION\"=?,\"BASIC\"=?::jsonb WHERE \"CANDIDATE_ID\"=?",
                location,
                hometown == null ? "{}" : "{\"hometown\":\"" + hometown + "\"}",
                id);
    }

    private List<Long> ids(JsonNode rows) {
        var result = new ArrayList<Long>();
        rows.forEach(row -> result.add(row.path("id").asLong()));
        return result;
    }

    private JsonNode row(JsonNode rows, long id) {
        for (var row : rows) if (row.path("id").asLong() == id) return row;
        throw new AssertionError("Missing candidate " + id);
    }

    private double score(JsonNode rows, long id) {
        return row(rows, id).path("score").asDouble();
    }

    private boolean via(JsonNode rows, long id) {
        return row(rows, id).path("viaReference").asBoolean();
    }

    private JsonNode matchOf(JsonNode rows, long id) {
        return row(rows, id).path("matches").get(0);
    }

    private String kind(JsonNode rows, long id) {
        return matchOf(rows, id).path("kind").asString();
    }

    private JsonNode post(String position, String filters, Integer limit, String cursor)
            throws Exception {
        var response = rawPost(position, filters, limit, cursor);
        assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
        return json.readTree(response.body());
    }

    private HttpResponse<String> rawPost(
            String position, String filters, Integer limit, String cursor) throws Exception {
        String body =
                "{\"position\":{"
                        + position
                        + "},\"filters\":{"
                        + filters
                        + "}"
                        + (limit == null ? "" : ",\"limit\":" + limit)
                        + (cursor == null ? "" : ",\"cursor\":\"" + cursor + "\"")
                        + "}";
        return client.send(
                session.request(
                                URI.create(
                                        "http://localhost:" + port + "/api/candidates/search/v2"))
                        .header("Content-Type", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofString(body))
                        .build(),
                HttpResponse.BodyHandlers.ofString());
    }
}
