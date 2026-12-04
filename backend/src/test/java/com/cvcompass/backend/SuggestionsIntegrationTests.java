package com.cvcompass.backend;

import static org.assertj.core.api.Assertions.assertThat;

import com.cvcompass.backend.catalog.api.CatalogText;
import com.cvcompass.backend.search.config.SearchV2Properties;
import com.cvcompass.backend.search.repository.SuggestionRepository;
import com.cvcompass.backend.search.service.SuggestionService;
import java.math.BigDecimal;
import java.net.URI;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;

@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
            "cv.candidate.publication.enabled=false",
            "cv.search.nightly-cron=-",
            "cv.search.v2.enabled=true",
            "cv.search.v2.suggestions-refresh-cron=-",
            "spring.datasource.hikari.maximum-pool-size=2"
        })
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class SuggestionsIntegrationTests extends CandidateSearchTestSupport {
    private static final IsolatedPostgresSchema DATABASE = new IsolatedPostgresSchema();
    @Autowired SuggestionRepository repository;
    @Autowired SuggestionService suggestions;
    @Autowired PlatformTransactionManager transactions;
    @Autowired SearchV2Properties properties;

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) throws Exception {
        DATABASE.configure(registry);
    }

    @AfterAll
    static void cleanup() throws Exception {
        new org.springframework.test.context.TestContextManager(SuggestionsIntegrationTests.class)
                .getTestContext()
                .markApplicationContextDirty(DirtiesContext.HierarchyMode.EXHAUSTIVE);
        DATABASE.close();
    }

    @BeforeEach
    void setup() throws Exception {
        login();
        jdbc.update("DELETE FROM \"SEARCH\".\"SUGGESTIONS\"");
        for (String[] code :
                new String[][] {
                    {"FUNCTION", "IT"}, {"SENIORITY", "MANAGER"}, {"INDUSTRY", "LOGISTICS"}
                }) {
            jdbc.update(
                    """
                    INSERT INTO "CATALOG"."TAXONOMY_CODES" ("KIND","CODE","LABEL_VI","TAXONOMY_VERSION")
                    VALUES (?,?,'Synthetic','cv-taxonomy/0') ON CONFLICT DO NOTHING
                    """,
                    code[0],
                    code[1]);
        }
    }

    @Test
    void refreshCountsDistinctCandidatesDeduplicatesAliasesAndIsRepeatable() throws Exception {
        String marker = unique("S2catalog");
        long parent = company(marker + " Parent", null, "USER");
        long child = company(marker + " Child", parent, "USER");
        long grandchild = company(marker + " Grandchild", child, "USER");
        long title = title(marker + " Title");
        alias("COMPANY", marker + " Parent", parent, "DONE");
        alias("COMPANY", marker + " Parent Alias", parent, "DONE");
        alias("COMPANY", marker + " Pending", null, "PENDING");
        alias("TITLE", marker + " Role", title, "DONE");
        long first = candidate(marker, null, null, null, null, null, null, 0);
        long second = candidate(marker, null, null, null, null, null, null, 0);
        long third = candidate(marker, null, null, null, null, null, null, 0);
        experience(first, parent, title, false);
        experience(first, child, title, false);
        experience(second, child, title, false);
        experience(third, grandchild, null, false);
        experience(third, parent, title, true);

        assertThat(repository.refresh()).isEqualTo(snapshot().size());
        var snapshot = snapshot();
        assertThat(repository.refresh()).isEqualTo(snapshot().size());
        assertThat(snapshot()).isEqualTo(snapshot);
        var companies =
                suggestions.suggest(marker + " Parent", List.of("COMPANY")).stream()
                        .filter(row -> row.id().equals(parent))
                        .toList();
        assertThat(companies).hasSize(1);
        assertThat(companies.getFirst().id()).isEqualTo(parent);
        assertThat(companies.getFirst().candidateCount()).isEqualTo(2);
        assertThat(
                        jdbc.queryForObject(
                                """
                SELECT count(*) FROM "SEARCH"."SUGGESTIONS" WHERE "ENTRY_ID"=?
                """,
                                Integer.class,
                                parent))
                .isEqualTo(2);
        assertThat(suggestions.suggest(marker + " Role", List.of("TITLE")))
                .singleElement()
                .satisfies(
                        row -> {
                            assertThat(row.id()).isEqualTo(title);
                            assertThat(row.label()).isEqualTo(marker + " Title");
                            assertThat(row.candidateCount()).isEqualTo(2);
                        });
        assertThat(suggestions.suggest(marker + " Child", List.of("COMPANY")))
                .filteredOn(row -> row.id().equals(child))
                .singleElement()
                .satisfies(
                        row -> {
                            assertThat(row.parentName()).isEqualTo(marker + " Parent");
                            assertThat(row.candidateCount()).isEqualTo(3);
                        });
        assertThat(
                        jdbc.queryForObject(
                                """
                SELECT count(*) FROM "SEARCH"."SUGGESTIONS" WHERE "TEXT_FOLDED"=?
                """,
                                Integer.class,
                                CatalogText.fold(marker + " Pending")))
                .isZero();
        var response =
                post(
                        json.writeValueAsString(
                                Map.of("text", marker + " Parent", "kinds", List.of("COMPANY"))));
        assertThat(response.statusCode()).isEqualTo(200);
        JsonNode row = json.readTree(response.body()).get(0);
        assertThat(row.path("kind").asString()).isEqualTo("COMPANY");
        assertThat(row.path("id").asLong()).isEqualTo(parent);
        assertThat(row.path("candidateCount").asInt()).isEqualTo(2);
    }

    @Test
    void productsAndDomainsRespectSoftDeletionAndOnlyApprovedIndustryCodes() {
        String name = unique("S2Pródúct");
        String alternateName = name.toLowerCase(java.util.Locale.ROOT);
        // PostgreSQL chooses the minimum raw label using the database's collation.
        String expectedLabel =
                jdbc.queryForObject(
                        "SELECT min(label) FROM (VALUES (?::text),(?::text)) labels(label)",
                        String.class,
                        name,
                        alternateName);
        long company = company(unique("S2Industry"), null, "USER");
        jdbc.update(
                "UPDATE \"CATALOG\".\"ENTRIES\" SET \"INDUSTRY_CODE\"='LOGISTICS' WHERE \"ID\"=?",
                company);
        long first = candidate(name, null, null, null, null, null, null, 0);
        long second = candidate(name, null, null, null, null, null, null, 0);
        UUID active = experience(first, company, null, false);
        UUID duplicate = experience(first, company, null, false);
        UUID other = experience(second, null, null, false);
        UUID deleted = experience(second, null, null, true);
        product(first, active, name, "LOGISTICS", false);
        product(first, duplicate, alternateName, "LOGISTICS", false);
        product(second, other, name, "LOGISTICS", false);
        product(second, deleted, name + " Deleted Position", "LOGISTICS", false);
        product(second, other, name + " Deleted Product", "LOGISTICS", true);
        assertThat(repository.refresh()).isEqualTo(snapshot().size());
        assertThat(suggestions.suggest(name, List.of("PRODUCT")))
                .singleElement()
                .satisfies(
                        row -> {
                            assertThat(row.id()).isNull();
                            assertThat(row.label()).isEqualTo(expectedLabel);
                            assertThat(row.label()).isNotEqualTo(CatalogText.fold(expectedLabel));
                            assertThat(row.candidateCount()).isEqualTo(2);
                        });
        assertThat(domainCount("LOGISTICS")).isEqualTo(2);
        assertThat(
                        jdbc.queryForObject(
                                """
                SELECT count(*) FROM "SEARCH"."SUGGESTIONS" WHERE "KIND"='DOMAIN' AND "CODE"='OTHER'
                """,
                                Integer.class))
                .isZero();
        assertThat(suggestions.suggest("ngân hàng", List.of("DOMAIN")))
                .anySatisfy(
                        row -> {
                            assertThat(row.code()).isEqualTo("BANKING");
                            assertThat(row.candidateCount()).isZero();
                        });
        jdbc.update(
                "UPDATE \"CANDIDATE\".\"EXPERIENCE_PRODUCTS\" SET \"DELETED\"=true WHERE \"NAME_FOLDED\"=?",
                CatalogText.fold(name));
        repository.refresh();
        assertThat(suggestions.suggest(name, List.of("PRODUCT"))).isEmpty();
        assertThat(domainCount("LOGISTICS")).isEqualTo(1);

        for (String code :
                List.of(
                        "FMCG",
                        "FOOD_BEVERAGE",
                        "LOGISTICS",
                        "AGRICULTURE",
                        "MANUFACTURING",
                        "CONSTRUCTION_REAL_ESTATE",
                        "BANKING")) {
            int before = domainCount(code);
            jdbc.update(
                    """
                    INSERT INTO "CATALOG"."TAXONOMY_CODES" ("KIND","CODE","LABEL_VI","TAXONOMY_VERSION")
                    VALUES ('INDUSTRY',?,'Synthetic','cv-taxonomy/0') ON CONFLICT DO NOTHING
                    """,
                    code);
            long entry = company(unique("S2Industry " + code), null, "USER");
            jdbc.update(
                    "UPDATE \"CATALOG\".\"ENTRIES\" SET \"INDUSTRY_CODE\"=? WHERE \"ID\"=?",
                    code,
                    entry);
            long candidate = candidate(name, null, null, null, null, null, null, 0);
            experience(candidate, entry, null, false);
            repository.refresh();
            assertThat(domainCount(code))
                    .as(code)
                    .isEqualTo(before + (code.equals("BANKING") ? 0 : 1));
        }
        jdbc.update(
                """
                UPDATE "CATALOG"."TAXONOMY_CODES" SET "ACTIVE"=false WHERE "KIND"='DOMAIN' AND "CODE"='GOVERNMENT'
                """);
        repository.refresh();
        assertThat(
                        jdbc.queryForObject(
                                """
                SELECT count(*) FROM "SEARCH"."SUGGESTIONS" WHERE "KIND"='DOMAIN' AND "CODE"='GOVERNMENT'
                """,
                                Integer.class))
                .isZero();
    }

    @Test
    void prefixOutranksFuzzyAndAliasesProduceOneResultWithConfiguredLimit() {
        long fuzzy = company("Masan Synthetic", null, "USER");
        alias("COMPANY", "masan", fuzzy, "DONE");
        long prefix = company("Massan Synthetic Long Name", null, "USER");
        repository.refresh();
        assertThat(repository.prefix("massan", List.of("COMPANY"), 8))
                .extracting(row -> row.id())
                .containsExactly(prefix);
        var result = suggestions.suggest("massan", List.of("COMPANY"));
        assertThat(result).extracting(row -> row.id()).containsExactly(prefix, fuzzy);
        assertThat(suggestions.suggest("masan", List.of("COMPANY")))
                .filteredOn(row -> row.id().equals(fuzzy))
                .hasSize(1);
        for (int i = 0; i < 12; i++) company("S2limit " + i, null, "USER");
        repository.refresh();
        assertThat(suggestions.suggest("s2limit", List.of("COMPANY"))).hasSize(8);
        assertThat(suggestions.suggest("x", null)).isEmpty();
    }

    @Test
    void orderingUsesSimilarityThenCountThenLabelAndId() {
        long lowerId = company("S2Tie", null, "USER");
        long higherId = title("S2Tie");
        insertSuggestion("COMPANY", lowerId, "S2Tie", "s2order ax", 2);
        insertSuggestion("TITLE", higherId, "S2Tie", "s2order ax", 2);
        insertSuggestion("PRODUCT", null, "S2 A", "s2order by", 2);
        insertSuggestion("PRODUCT", null, "S2 Popular", "s2order cz", 3);
        insertSuggestion("PRODUCT", null, "S2 Less Similar", "s2order long", 100);
        assertThat(suggestions.suggest("s2order", null))
                .extracting(row -> row.label())
                .containsExactly("S2 Popular", "S2 A", "S2Tie", "S2Tie", "S2 Less Similar");
        assertThat(suggestions.suggest("s2order", null))
                .filteredOn(row -> row.id() != null)
                .extracting(row -> row.id())
                .containsExactly(lowerId, higherId);
    }

    @Test
    void literalPrefixEscapesWildcardCharacters() {
        for (String text : List.of("s2%", "s2_", "s2\\")) {
            insertSuggestion("PRODUCT", null, text + " literal", text + " literal", 1);
        }
        insertSuggestion("PRODUCT", null, "s2 wildcard", "s2 wildcard", 100);
        // Inspect only prefix matches: fuzzy deliberately treats punctuation as word separators.
        for (String text : List.of("s2%", "s2_", "s2\\")) {
            assertThat(repository.prefix(text, List.of("PRODUCT"), 8))
                    .singleElement()
                    .satisfies(row -> assertThat(row.label()).isEqualTo(text + " literal"));
        }
    }

    @Test
    void lockContentionSkipsWithoutChangesAndRefreshRollsBackAtomically() {
        insertSuggestion("PRODUCT", null, "S2 Before", "s2 before", 7);
        var before = snapshot();
        new TransactionTemplate(transactions)
                .executeWithoutResult(
                        status -> {
                            assertThat(repository.refresh()).isEqualTo(snapshot().size());
                            var refreshed = snapshot();
                            try (var executor = Executors.newSingleThreadExecutor()) {
                                assertThat(
                                                executor.submit(() -> repository.refresh())
                                                        .get(10, TimeUnit.SECONDS))
                                        .isEqualTo(SuggestionRepository.REFRESH_SKIPPED);
                            } catch (Exception e) {
                                throw new AssertionError(e);
                            }
                            assertThat(snapshot()).isEqualTo(refreshed);
                            status.setRollbackOnly();
                        });
        assertThat(snapshot()).isEqualTo(before);
    }

    @Test
    void nullKindsMatchesOmittedKinds() throws Exception {
        insertSuggestion("PRODUCT", null, "S2Null Kinds", "s2null kinds", 3);
        var omitted = post("{\"text\":\"s2null\"}");
        var explicitNull = post("{\"text\":\"s2null\",\"kinds\":null}");
        assertThat(omitted.statusCode()).isEqualTo(200);
        assertThat(explicitNull.statusCode()).isEqualTo(200);
        var expected = json.readTree(omitted.body());
        assertThat(expected.size()).isEqualTo(1);
        assertThat(expected.get(0).path("label").asString()).isEqualTo("S2Null Kinds");
        assertThat(json.readTree(explicitNull.body())).isEqualTo(expected);
    }

    @Test
    void enabledAdminRebuildActuallyRefreshesSuggestions() throws Exception {
        String name = unique("S2Admin");
        long entry = company(name, null, "USER");
        assertThat(snapshot()).isEmpty();
        long total =
                jdbc.queryForObject(
                        "SELECT count(*) FROM \"CANDIDATE\".\"CANDIDATES\"", Long.class);
        jdbc.update(
                "UPDATE \"IDENTITY\".\"USERS\" SET \"ROLE\"='ADMIN' WHERE \"USERNAME\"='synthetic-http'");
        try {
            login();
            var response =
                    client.send(
                            session.request(
                                            URI.create(
                                                    "http://localhost:"
                                                            + port
                                                            + "/api/admin/search/rebuild"))
                                    .POST(HttpRequest.BodyPublishers.noBody())
                                    .build(),
                            HttpResponse.BodyHandlers.ofString());
            assertThat(response.statusCode()).isEqualTo(200);
            var result = json.readTree(response.body());
            assertThat(result.path("rebuilt").asLong()).isEqualTo(total);
            assertThat(result.path("failed").asLong()).isZero();
            assertThat(suggestions.suggest(name, List.of("COMPANY")))
                    .singleElement()
                    .satisfies(
                            row -> {
                                assertThat(row.id()).isEqualTo(entry);
                                assertThat(row.label()).isEqualTo(name);
                            });
        } finally {
            jdbc.update(
                    "UPDATE \"IDENTITY\".\"USERS\" SET \"ROLE\"='USER' WHERE \"USERNAME\"='synthetic-http'");
        }
    }

    @Test
    void similarityOverridesChangeFuzzyResultsWithoutLeakingAcrossTransactions() throws Exception {
        insertSuggestion("PRODUCT", null, "S2Threshold Raw Label", "masan", 1);
        BigDecimal original = properties.getSuggestSimilarity();
        // Reserve one of the two pool connections so every search and probe uses the other one.
        try (var reserved = jdbc.getDataSource().getConnection()) {
            assertThat(reserved.isClosed()).isFalse();
            jdbc.queryForObject("SELECT similarity('massan','masan')", Double.class);
            String baseline =
                    jdbc.queryForObject(
                            "SELECT current_setting('pg_trgm.similarity_threshold')", String.class);
            int backend = jdbc.queryForObject("SELECT pg_backend_pid()", Integer.class);
            try {
                properties.setSuggestSimilarity(new BigDecimal("0.3"));
                assertThat(suggestions.suggest("massan", List.of("PRODUCT")))
                        .extracting(row -> row.label())
                        .containsExactly("S2Threshold Raw Label");
                assertThat(
                                jdbc.queryForObject(
                                        "SELECT current_setting('pg_trgm.similarity_threshold')",
                                        String.class))
                        .isEqualTo(baseline);
                properties.setSuggestSimilarity(new BigDecimal("0.9"));
                assertThat(suggestions.suggest("massan", List.of("PRODUCT"))).isEmpty();
                assertThat(
                                jdbc.queryForObject(
                                        "SELECT current_setting('pg_trgm.similarity_threshold')",
                                        String.class))
                        .isEqualTo(baseline);
                properties.setSuggestSimilarity(new BigDecimal("0.3"));
                assertThat(suggestions.suggest("massan", List.of("PRODUCT")))
                        .extracting(row -> row.label())
                        .containsExactly("S2Threshold Raw Label");
                assertThat(
                                jdbc.queryForObject(
                                        "SELECT current_setting('pg_trgm.similarity_threshold')",
                                        String.class))
                        .isEqualTo(baseline);
                assertThat(jdbc.queryForObject("SELECT pg_backend_pid()", Integer.class))
                        .isEqualTo(backend);
            } finally {
                properties.setSuggestSimilarity(original);
            }
        }
    }

    @Test
    void invalidRequestsUseSearchErrorsAndAuthenticationAndCsrfRemainRequired() throws Exception {
        for (String body :
                List.of(
                        "{}",
                        "{\"text\":null}",
                        "{\"text\":42}",
                        "[]",
                        "{\"text\":\"" + "a".repeat(101) + "\"}")) {
            var response = post(body);
            assertThat(response.statusCode()).isEqualTo(400);
            assertThat(response.body()).contains("VALIDATION_ERROR", "text");
        }
        for (String kinds : List.of("[\"WRONG\"]", "[null]", "[2]", "\"COMPANY\"")) {
            var response = post("{\"text\":\"ab\",\"kinds\":" + kinds + "}");
            assertThat(response.statusCode()).isEqualTo(400);
            assertThat(response.body()).contains("VALIDATION_ERROR", "kinds");
        }
        for (String body : List.of("", "{")) {
            var response = post(body);
            assertThat(response.statusCode()).isEqualTo(400);
            assertThat(response.body()).contains("VALIDATION_ERROR");
        }
        assertThat(
                        client.send(
                                        HttpRequest.newBuilder(uri())
                                                .header("Content-Type", "application/json")
                                                .POST(
                                                        HttpRequest.BodyPublishers.ofString(
                                                                "{\"text\":\"ab\"}"))
                                                .build(),
                                        HttpResponse.BodyHandlers.ofString())
                                .statusCode())
                .isIn(401, 403);
        assertThat(
                        client.send(
                                        session.request(uri())
                                                .setHeader("X-XSRF-TOKEN", "invalid")
                                                .header("Content-Type", "application/json")
                                                .POST(
                                                        HttpRequest.BodyPublishers.ofString(
                                                                "{\"text\":\"ab\"}"))
                                                .build(),
                                        HttpResponse.BodyHandlers.ofString())
                                .statusCode())
                .isEqualTo(403);
    }

    private URI uri() {
        return URI.create("http://localhost:" + port + "/api/candidates/search/v2/suggest");
    }

    private HttpResponse<String> post(String body) throws Exception {
        return client.send(
                session.request(uri())
                        .header("Content-Type", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofString(body))
                        .build(),
                HttpResponse.BodyHandlers.ofString());
    }

    private UUID experience(long candidate, Long company, Long title, boolean deleted) {
        UUID id = UUID.randomUUID();
        jdbc.update(
                """
                INSERT INTO "CANDIDATE"."EXPERIENCES"
                  ("ID","CANDIDATE_ID","COMPANY_ID","TITLE_ID","DATA","STATE","ORIGIN","DELETED")
                VALUES (?,?,?,?,'{}','CONFIRMED','USER',?)
                """,
                id,
                candidate,
                company,
                title,
                deleted);
        return id;
    }

    private void product(
            long candidate, UUID experience, String name, String domain, boolean deleted) {
        jdbc.update(
                """
                INSERT INTO "CANDIDATE"."EXPERIENCE_PRODUCTS"
                  ("CANDIDATE_ID","EXPERIENCE_ID","NAME_RAW","NAME_FOLDED","DOMAIN_CODE","STATE","ORIGIN","DELETED")
                VALUES (?,?,?,?,?,'CONFIRMED','USER',?)
                """,
                candidate,
                experience,
                name,
                CatalogText.fold(name),
                domain,
                deleted);
    }

    private void insertSuggestion(String kind, Long id, String label, String folded, int count) {
        jdbc.update(
                """
                INSERT INTO "SEARCH"."SUGGESTIONS"
                  ("KIND","ENTRY_ID","LABEL","TEXT_FOLDED","CANDIDATE_COUNT","UPDATED_AT")
                VALUES (?,?,?,?,?,now())
                """,
                kind,
                id,
                label,
                folded,
                count);
    }

    private int domainCount(String code) {
        return jdbc.queryForObject(
                """
                SELECT "CANDIDATE_COUNT" FROM "SEARCH"."SUGGESTIONS" WHERE "KIND"='DOMAIN' AND "CODE"=?
                """,
                Integer.class,
                code);
    }

    private List<Map<String, Object>> snapshot() {
        return jdbc.queryForList(
                """
                SELECT "KIND","ENTRY_ID","CODE","LABEL","TEXT_FOLDED","PARENT_NAME","CANDIDATE_COUNT"
                FROM "SEARCH"."SUGGESTIONS" ORDER BY "KIND","ENTRY_ID","CODE","TEXT_FOLDED"
                """);
    }
}
