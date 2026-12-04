package com.cvcompass.backend;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import com.cvcompass.backend.search.config.SearchV2Properties;
import com.cvcompass.backend.search.dto.CandidateSearchV2Request;
import com.cvcompass.backend.search.dto.CandidateSearchV2Request.*;
import com.cvcompass.backend.search.repository.CandidateSearchV2Repository;
import com.cvcompass.backend.search.service.SuggestionService;
import java.net.URI;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
            "cv.candidate.publication.enabled=false",
            "cv.search.nightly-cron=-",
            "cv.search.v2.enabled=true",
            "cv.search.v2.suggestions-refresh-cron=-"
        })
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class SearchV2PerformanceIntegrationTests extends CandidateSearchTestSupport {
    private static final IsolatedPostgresSchema DATABASE = new IsolatedPostgresSchema();
    @Autowired SuggestionService suggestions;
    @Autowired CandidateSearchV2Repository repository;
    @Autowired SearchV2Properties properties;
    @Autowired PlatformTransactionManager transactions;

    @BeforeAll
    static void optIn() {
        // Before test instance preparation: default suites must not create this database.
        assumeTrue(
                "true".equalsIgnoreCase(System.getenv("CV_SEARCH_PERF")),
                "Set CV_SEARCH_PERF=true to generate 100k synthetic profiles");
    }

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) throws Exception {
        DATABASE.configure(registry);
    }

    @AfterAll
    static void cleanup() throws Exception {
        if (!"true".equalsIgnoreCase(System.getenv("CV_SEARCH_PERF"))) return;
        new org.springframework.test.context.TestContextManager(
                        SearchV2PerformanceIntegrationTests.class)
                .getTestContext()
                .markApplicationContextDirty(DirtiesContext.HierarchyMode.EXHAUSTIVE);
        DATABASE.close();
    }

    @Test
    void hundredThousandSyntheticProfilesMeetHttpBudgets() throws Exception {
        var companies = new ArrayList<Long>();
        var titles = new ArrayList<Long>();
        long parent = company("Synthetic Perf Parent", null, "USER");
        for (int i = 0; i < 25; i++) {
            companies.add(company("Synthetic Perf Company " + i, parent, "USER"));
            titles.add(title("Synthetic Perf Title " + i));
        }
        seed(companies, titles);
        assertThat(suggestions.refresh()).isTrue();
        for (String table :
                List.of(
                        "\"CANDIDATE\".\"PROFILES\"",
                        "\"CANDIDATE\".\"EXPERIENCES\"",
                        "\"CANDIDATE\".\"EXPERIENCE_PRODUCTS\"",
                        "\"SEARCH\".\"CANDIDATE_INDEX\"",
                        "\"SEARCH\".\"EXPERIENCE_INDEX\"",
                        "\"SEARCH\".\"SUGGESTIONS\"",
                        "\"CATALOG\".\"ENTRIES\"")) {
            jdbc.execute("ANALYZE " + table);
        }
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM \"CANDIDATE\".\"PROFILES\"", Long.class))
                .isEqualTo(100_000);
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM \"CANDIDATE\".\"EXPERIENCES\"", Long.class))
                .isEqualTo(500_000);
        login();
        var requests = new ArrayList<CandidateSearchV2Request>();
        var texts = new ArrayList<String>();
        for (int i = 0; i < 25; i++) {
            int kind = i % 5;
            requests.add(
                    new CandidateSearchV2Request(
                            new Position(
                                    new Titles(kind < 2 ? List.of(titles.get(i)) : List.of(), true),
                                    new Companies(
                                            kind == 1
                                                    ? List.of(parent)
                                                    : kind == 2
                                                            ? List.of(companies.get(i))
                                                            : List.of(),
                                            true),
                                    new Products(
                                            kind == 2 || kind == 3
                                                    ? List.of("synthetic product " + i)
                                                    : List.of(),
                                            kind == 3 ? List.of("FMCG") : List.of()),
                                    kind == 4 ? List.of("synthetic perf title " + i) : List.of()),
                            new Filters(
                                    List.of(),
                                    kind == 0 ? new BirthYear(1980, 1990) : null,
                                    kind == 1 ? "FEMALE" : null,
                                    kind == 2 ? List.of("en") : List.of()),
                            30));
            texts.add(i % 2 == 0 ? "synthetic perf title " + i : "synthetc product " + i);
        }
        var searchMs = new ArrayList<Double>();
        var suggestMs = new ArrayList<Double>();
        // One full warmup, then three measured rounds: 75 samples per endpoint.
        for (int round = 0; round < 4; round++) {
            for (int i = 0; i < requests.size(); i++) {
                long started = System.nanoTime();
                var result = post("", requests.get(i));
                double elapsed = (System.nanoTime() - started) / 1_000_000.0;
                assertThat(result.path("content").size()).isBetween(1, 30);
                if (round > 0) searchMs.add(elapsed);
                started = System.nanoTime();
                var suggest = post("/suggest", java.util.Map.of("text", texts.get(i)));
                elapsed = (System.nanoTime() - started) / 1_000_000.0;
                assertThat(suggest.size()).isBetween(1, 8);
                if (round > 0) suggestMs.add(elapsed);
            }
        }
        double search95 = percentile(searchMs, .95);
        double suggest95 = percentile(suggestMs, .95);
        System.out.printf(
                Locale.ROOT,
                "SEARCH_V2_PERF profiles=100000 positions=500000 queries=25 samples=75 search_p50_ms=%.3f search_p95_ms=%.3f suggest_p50_ms=%.3f suggest_p95_ms=%.3f%n",
                percentile(searchMs, .5),
                search95,
                percentile(suggestMs, .5),
                suggest95);
        if (search95 >= 1000 || suggest95 >= 150) explain(requests);
        var softly = new org.assertj.core.api.SoftAssertions();
        softly.assertThat(search95).as("search p95 ms").isLessThan(1000);
        softly.assertThat(suggest95).as("suggest p95 ms").isLessThan(150);
        softly.assertAll();
    }

    private tools.jackson.databind.JsonNode post(String suffix, Object body) throws Exception {
        var response =
                client.send(
                        session.request(
                                        URI.create(
                                                "http://localhost:"
                                                        + port
                                                        + "/api/candidates/search/v2"
                                                        + suffix))
                                .header("Content-Type", "application/json")
                                .POST(
                                        HttpRequest.BodyPublishers.ofString(
                                                json.writeValueAsString(body)))
                                .build(),
                        HttpResponse.BodyHandlers.ofString());
        assertThat(response.statusCode()).isEqualTo(200);
        return json.readTree(response.body());
    }

    private void seed(List<Long> companies, List<Long> titles) {
        // SQL bulk generation avoids 100k per-candidate indexer transactions. Every
        // (company,title) pair is unique within a candidate, so group_id=experience_id.
        jdbc.execute(
                """
                WITH candidates AS (
                  INSERT INTO "CANDIDATE"."CANDIDATES" ("CREATED_AT")
                  SELECT now() FROM generate_series(1,100000) RETURNING "ID"
                )
                INSERT INTO "CANDIDATE"."PROFILES" ("CANDIDATE_ID","FULL_NAME")
                SELECT "ID",'Synthetic Perf Profile' FROM candidates
                """);
        jdbc.update(
                """
                INSERT INTO "CANDIDATE"."EXPERIENCES"
                  ("ID","CANDIDATE_ID","COMPANY_ID","TITLE_ID","COMPANY_RAW","TITLE_RAW",
                   "START_DATE","END_DATE","DATA","STATE","ORIGIN")
                SELECT gen_random_uuid(),p."CANDIDATE_ID",
                  (CAST(? AS bigint[]))[1+((p."CANDIDATE_ID"+n)%25)::int],
                  (CAST(? AS bigint[]))[1+((p."CANDIDATE_ID"*7+n)%25)::int],
                  'Synthetic Perf Company ' || ((p."CANDIDATE_ID"+n)%25),
                  'Synthetic Perf Title ' || ((p."CANDIDATE_ID"*7+n)%25),
                  make_date(2000+n*4,1,1),make_date(2003+n*4,12,31),'{}','CONFIRMED','USER'
                FROM "CANDIDATE"."PROFILES" p CROSS JOIN generate_series(0,4) n
                """,
                companies.toArray(Long[]::new), titles.toArray(Long[]::new));
        jdbc.execute(
                """
                INSERT INTO "CANDIDATE"."EXPERIENCE_PRODUCTS"
                  ("CANDIDATE_ID","EXPERIENCE_ID","NAME_RAW","NAME_FOLDED","DOMAIN_CODE","STATE","ORIGIN")
                SELECT "CANDIDATE_ID","ID",'synthetic product ' || ("CANDIDATE_ID"%25),
                  'synthetic product ' || ("CANDIDATE_ID"%25),'FMCG','CONFIRMED','USER'
                FROM "CANDIDATE"."EXPERIENCES" WHERE "CANDIDATE_ID"%10>=3
                """);
        jdbc.execute(
                """
                INSERT INTO "SEARCH"."EXPERIENCE_INDEX"
                  ("EXPERIENCE_ID","CANDIDATE_ID","GROUP_ID","TITLE_FOLDED","COMPANY_FOLDED","UPDATED_AT")
                SELECT "ID","CANDIDATE_ID","ID",lower("TITLE_RAW"),lower("COMPANY_RAW"),now()
                FROM "CANDIDATE"."EXPERIENCES"
                """);
        jdbc.execute(
                """
                INSERT INTO "SEARCH"."CANDIDATE_INDEX"
                  ("CANDIDATE_ID","SEARCH_TEXT","SEARCH_TSV","BIRTH_YEAR","GENDER","LANGUAGE_CODES","UPDATED_AT")
                SELECT "CANDIDATE_ID",'synthetic perf',to_tsvector('simple','synthetic perf'),
                  CASE WHEN "CANDIDATE_ID"%10=0 THEN NULL ELSE 1970+("CANDIDATE_ID"%35)::int END,
                  CASE WHEN "CANDIDATE_ID"%10=0 THEN NULL WHEN "CANDIDATE_ID"%2=0 THEN 'FEMALE' ELSE 'MALE' END,
                  CASE WHEN "CANDIDATE_ID"%10=0 THEN NULL ELSE '{en}'::text[] END,now()
                FROM "CANDIDATE"."PROFILES"
                """);
    }

    private void explain(List<CandidateSearchV2Request> requests) {
        new TransactionTemplate(transactions)
                .executeWithoutResult(
                        status -> {
                            var named = new NamedParameterJdbcTemplate(jdbc);
                            var summary = new ArrayList<String>();
                            for (int i = 0; i < requests.size(); i++) {
                                var query = repository.prepare(requests.get(i), properties, 30);
                                jdbc.execute(
                                        "SET LOCAL pg_trgm.word_similarity_threshold='"
                                                + properties
                                                        .getProductSimilarity()
                                                        .min(properties.getFreeTextSimilarity())
                                                + "'");
                                var plan =
                                        named.queryForList(
                                                "EXPLAIN (ANALYZE, BUFFERS, FORMAT JSON) "
                                                        + query.sql(),
                                                query.parameters(),
                                                String.class);
                                // Plans contain only synthetic fixture values. Keep full plans out
                                // of stdout.
                                try {
                                    var path =
                                            java.nio.file.Path.of(
                                                    "build/reports/search-v2-perf/" + i + ".json");
                                    java.nio.file.Files.createDirectories(path.getParent());
                                    java.nio.file.Files.writeString(path, String.join("\n", plan));
                                    var root = json.readTree(plan.getFirst()).path(0);
                                    summary.add(
                                            "query="
                                                    + i
                                                    + " node="
                                                    + root.path("Plan").path("Node Type").asString()
                                                    + " execution_ms="
                                                    + root.path("Execution Time").asDouble()
                                                    + " rows="
                                                    + root.path("Plan")
                                                            .path("Actual Rows")
                                                            .asLong());
                                    java.nio.file.Files.write(
                                            path.getParent().resolve("summary.txt"), summary);
                                } catch (java.io.IOException e) {
                                    throw new java.io.UncheckedIOException(e);
                                }
                            }
                        });
    }

    private static double percentile(List<Double> values, double percentile) {
        return values.stream()
                .sorted()
                .toList()
                .get((int) Math.ceil(values.size() * percentile) - 1);
    }
}
