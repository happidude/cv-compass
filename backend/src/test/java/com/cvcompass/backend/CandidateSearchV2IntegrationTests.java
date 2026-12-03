package com.cvcompass.backend;

import static org.assertj.core.api.Assertions.assertThat;

import com.cvcompass.backend.catalog.api.CatalogText;
import com.cvcompass.backend.search.config.SearchV2Properties;
import com.cvcompass.backend.search.dto.CandidateSearchV2Request;
import com.cvcompass.backend.search.repository.CandidateSearchV2Repository;
import com.cvcompass.backend.search.service.SearchIndexer;
import java.math.BigDecimal;
import java.net.URI;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;

@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
            "cv.candidate.publication.enabled=false", "cv.search.nightly-cron=-",
            "cv.search.v2.enabled=true", "cv.search.v2.suggestions-refresh-cron=-"
        })
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class CandidateSearchV2IntegrationTests extends CandidateSearchTestSupport {
    private static final IsolatedPostgresSchema DATABASE = new IsolatedPostgresSchema();
    @Autowired SearchIndexer indexer;
    @Autowired CandidateSearchV2Repository repository;
    @Autowired SearchV2Properties properties;
    @Autowired PlatformTransactionManager transactions;

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) throws Exception {
        DATABASE.configure(registry);
    }

    @AfterAll
    static void cleanup() throws Exception {
        new org.springframework.test.context.TestContextManager(
                        CandidateSearchV2IntegrationTests.class)
                .getTestContext()
                .markApplicationContextDirty(DirtiesContext.HierarchyMode.EXHAUSTIVE);
        DATABASE.close();
    }

    @BeforeEach
    void setup() throws Exception {
        login();
    }

    @Test
    void titleCompanyAndProductsCannotBeBorrowedFromAnotherPosition() throws Exception {
        long title = title(unique("S3 role"));
        long a = company(unique("S3 A"), null, "USER");
        long b = company(unique("S3 B"), null, "USER");
        long candidate = profile();
        UUID first = experience(candidate, a, title);
        UUID second = experience(candidate, b, null);
        product(candidate, first, "unrelated", "FMCG", false);
        product(candidate, second, "omachi", "FOOD_BEVERAGE", false);
        indexer.rebuild(candidate);
        assertThat(resultIds(query(titles(title) + ",\"companies\":{\"ids\":[" + b + "]}", "")))
                .doesNotContain(candidate);
        assertThat(resultIds(query(titles(title) + ",\"products\":{\"text\":[\"omachi\"]}", "")))
                .doesNotContain(candidate);
        var match =
                query(
                        titles(title)
                                + ",\"companies\":{\"ids\":["
                                + a
                                + "]},\"products\":{\"text\":[\"unrelated\"],\"domains\":[\"FMCG\"]}",
                        "");
        assertThat(resultIds(match)).containsExactly(candidate);
        assertThat(match.path("content").get(0).path("score").asDouble()).isEqualTo(1.0);
    }

    @Test
    void equivalenceUsesCatalogPairsAndNeverMixesSelectedTitlesOrOtherCodes() throws Exception {
        long salesDirector = mappedTitle("SALES", "DIRECTOR");
        long financeManager = mappedTitle("FINANCE", "MANAGER");
        long salesManager = mappedTitle("SALES", "MANAGER");
        long equivalent = mappedTitle("SALES", "DIRECTOR");
        long other = mappedTitle("OTHER", "DIRECTOR");
        long exactCandidate = profile();
        long equivalentCandidate = profile();
        long mixedCandidate = profile();
        long otherCandidate = profile();
        experience(exactCandidate, null, salesDirector);
        experience(equivalentCandidate, null, equivalent);
        UUID mixed = experience(mixedCandidate, null, salesManager);
        // Stale experience taxonomy must not override the linked catalog title.
        jdbc.update(
                "UPDATE \"CANDIDATE\".\"EXPERIENCES\" SET"
                        + " \"FUNCTION_CODES\"='[\"SALES\"]',\"SENIORITY_CODE\"='DIRECTOR' WHERE"
                        + " \"ID\"=?",
                mixed);
        experience(otherCandidate, null, other);
        rebuild(exactCandidate, equivalentCandidate, mixedCandidate, otherCandidate);
        String selected = "\"titles\":{\"ids\":[" + salesDirector + "," + financeManager + "]}";
        var rows = query(selected, "").path("content");
        assertThat(rows.size()).isEqualTo(2);
        assertThat(rows.get(0).path("id").asLong()).isEqualTo(exactCandidate);
        assertThat(rows.get(0).path("group").asString()).isEqualTo("EXACT");
        assertThat(rows.get(1).path("id").asLong()).isEqualTo(equivalentCandidate);
        assertThat(rows.get(1).path("group").asString()).isEqualTo("EQUIVALENT");
        assertThat(resultIds(query(titles(salesDirector), ""))).containsExactly(exactCandidate);
        assertThat(resultIds(query("\"titles\":{\"ids\":[" + other + "]}", "")))
                .containsExactly(otherCandidate);
    }

    @Test
    void parentCompanyHasConfiguredScoreAndCanBeDisabled() throws Exception {
        long parent = company(unique("S3 parent"), null, "USER");
        long child = company(unique("S3 child"), parent, "USER");
        long direct = profile();
        long indirect = profile();
        experience(direct, parent, null);
        experience(indirect, child, null);
        rebuild(direct, indirect);
        var rows = query("\"companies\":{\"ids\":[" + parent + "]}", "").path("content");
        assertThat(rows.get(0).path("id").asLong()).isEqualTo(direct);
        assertThat(rows.get(1).path("id").asLong()).isEqualTo(indirect);
        assertThat(rows.get(1).path("score").asDouble()).isEqualTo(0.7);
        assertThat(rows.get(1).path("companyMatch").asString()).isEqualTo("GROUP");
        assertThat(
                        resultIds(
                                query(
                                        "\"companies\":{\"ids\":["
                                                + parent
                                                + "],\"includeGroup\":false}",
                                        "")))
                .containsExactly(direct);
    }

    @Test
    void twoDocumentsShareGroupAndCriterionMaximaWithoutDuplicatingCandidate() throws Exception {
        long role = title(unique("S3 duplicate"));
        long company = company(unique("S3 duplicate company"), null, "USER");
        long candidate = profile();
        UUID first = experience(candidate, company, role);
        UUID second = experience(candidate, company, role);
        for (UUID row : List.of(first, second)) {
            long document =
                    jdbc.queryForObject(
                            """
                            INSERT INTO "INGESTION"."DOCUMENTS"
                              ("CANDIDATE_ID","ORIGINAL_FILENAME","STORAGE_PATH","FILE_SIZE","MIME_TYPE","SHA256","STATUS")
                            VALUES (?,'synthetic.pdf','synthetic.pdf',1,'application/pdf',?,'COMPLETED') RETURNING "ID"
                            """,
                            Long.class,
                            candidate,
                            "0".repeat(64));
            jdbc.update(
                    "UPDATE \"CANDIDATE\".\"EXPERIENCES\" SET"
                            + " \"DOCUMENT_ID\"=?,\"START_DATE\"='2020-01-01',\"START_PRECISION\"='DAY',\"END_DATE\"='2021-01-01',\"END_PRECISION\"='DAY'"
                            + " WHERE \"ID\"=?",
                    document,
                    row);
        }
        product(candidate, first, "omachi", "FMCG", false);
        product(candidate, second, "other product", "LOGISTICS", false);
        indexer.rebuild(candidate);
        assertThat(
                        jdbc.queryForList(
                                "SELECT DISTINCT \"GROUP_ID\" FROM \"SEARCH\".\"EXPERIENCE_INDEX\""
                                        + " WHERE \"CANDIDATE_ID\"=?",
                                UUID.class,
                                candidate))
                .hasSize(1);
        var result =
                query(
                        titles(role)
                                + ",\"products\":{\"text\":[\"wrong\",\"omachi\"],\"domains\":[\"LOGISTICS\"]}",
                        "");
        assertThat(resultIds(result)).containsExactly(candidate);
        assertThat(result.path("content").get(0).path("score").asDouble()).isEqualTo(1.0);
        assertThat(result.path("content").get(0).path("bestExperience").path("id").asString())
                .isIn(first.toString(), second.toString());
        UUID representative =
                jdbc.queryForList(
                                "SELECT DISTINCT \"GROUP_ID\" FROM \"SEARCH\".\"EXPERIENCE_INDEX\" WHERE \"CANDIDATE_ID\"=?",
                                UUID.class,
                                candidate)
                        .getFirst();
        jdbc.update(
                "DELETE FROM \"SEARCH\".\"EXPERIENCE_INDEX\" WHERE \"EXPERIENCE_ID\"=?",
                representative);
        String ownText = representative.equals(first) ? "omachi" : "other product";
        String otherDomain = representative.equals(first) ? "LOGISTICS" : "FMCG";
        assertThat(
                        resultIds(
                                query(
                                        titles(role)
                                                + ",\"products\":{\"text\":[\""
                                                + ownText
                                                + "\"],\"domains\":[\""
                                                + otherDomain
                                                + "\"]}",
                                        "")))
                .doesNotContain(candidate);
    }

    @Test
    void missingProductsAreUnknownOnlyWithAnAnchorAndKnownMismatchIsNo() throws Exception {
        long role = title(unique("S3 unknown"));
        long missing = profile();
        long mismatch = profile();
        long match = profile();
        experience(missing, null, role);
        UUID no = experience(mismatch, null, role);
        UUID yes = experience(match, null, role);
        product(mismatch, no, "unrelated", "LOGISTICS", false);
        product(match, yes, "omachi", "FMCG", false);
        rebuild(missing, mismatch, match);
        String products = "\"products\":{\"text\":[\"omachi\"],\"domains\":[\"FMCG\"]}";
        var anchored = query(titles(role) + "," + products, "");
        assertThat(resultIds(anchored)).containsExactly(match, missing);
        var unknown = anchored.path("content").get(1);
        assertThat(unknown.path("group").asString()).isEqualTo("UNKNOWN");
        assertThat(unknown.path("score").asDouble()).isEqualTo(0.333333);
        assertThat(resultIds(query(products, "")))
                .contains(match)
                .doesNotContain(missing, mismatch);
        assertThat(resultIds(query("\"products\":{\"domains\":[\"FMCG\"]}", "")))
                .contains(match)
                .doesNotContain(missing, mismatch);
    }

    @Test
    void domainsUseOnlyTheSixApprovedIndustryCodesAndProductsAreIndependentCriteria()
            throws Exception {
        for (String domain :
                List.of(
                        "FMCG",
                        "FOOD_BEVERAGE",
                        "LOGISTICS",
                        "AGRICULTURE",
                        "MANUFACTURING",
                        "CONSTRUCTION_REAL_ESTATE",
                        "BANKING")) {
            jdbc.update(
                    "INSERT INTO \"CATALOG\".\"TAXONOMY_CODES\""
                            + " (\"KIND\",\"CODE\",\"LABEL_VI\",\"TAXONOMY_VERSION\") VALUES"
                            + " ('INDUSTRY',?,'Synthetic','cv-taxonomy/0') ON CONFLICT DO NOTHING",
                    domain);
            long company = company(unique("S3 industry"), null, "USER");
            jdbc.update(
                    "UPDATE \"CATALOG\".\"ENTRIES\" SET \"INDUSTRY_CODE\"=? WHERE \"ID\"=?",
                    domain,
                    company);
            long candidate = profile();
            experience(candidate, company, null);
            indexer.rebuild(candidate);
            var ids = resultIds(query("\"products\":{\"domains\":[\"" + domain + "\"]}", ""));
            if (domain.equals("BANKING")) assertThat(ids).doesNotContain(candidate);
            else assertThat(ids).contains(candidate);
        }
    }

    @Test
    void filtersKeepNullUnknownRejectKnownMismatchAndDoNotAffectScore() throws Exception {
        long role = title(unique("S3 filters"));
        long known = profile();
        long missing = profile();
        long wrong = profile();
        for (long id : List.of(known, missing, wrong)) experience(id, null, role);
        jdbc.update(
                "UPDATE \"CANDIDATE\".\"PROFILES\" SET \"LOCATION\"='Bình"
                        + " Dương',\"BASIC\"='{\"gender\":\"nữ\",\"dateOfBirth\":\"1985\"}' WHERE"
                        + " \"CANDIDATE_ID\"=?",
                known);
        jdbc.update(
                "INSERT INTO \"CANDIDATE\".\"LANGUAGES\""
                        + " (\"CANDIDATE_ID\",\"STATE\",\"ORIGIN\",\"LANGUAGE_RAW\",\"LANGUAGE_FOLDED\",\"LANGUAGE_CODE\")"
                        + " VALUES (?,'CONFIRMED','USER','English','english','en')",
                known);
        rebuild(known, missing, wrong);
        jdbc.update(
                "UPDATE \"SEARCH\".\"CANDIDATE_INDEX\" SET"
                        + " \"PROVINCE_CODE\"='01',\"BIRTH_YEAR\"=1970,\"GENDER\"='MALE',\"LANGUAGE_CODES\"='{fr}'"
                        + " WHERE \"CANDIDATE_ID\"=?",
                wrong);
        String filters =
                "\"provinces\":[\"79\"],\"birthYear\":{\"from\":1980,\"to\":1990},\"gender\":\"FEMALE\",\"languages\":[\"en\"]";
        var rows = query(titles(role), filters).path("content");
        assertThat(rows.size()).isEqualTo(2);
        assertThat(rows.get(0).path("id").asLong()).isEqualTo(known);
        assertThat(rows.get(0).path("group").asString()).isEqualTo("EXACT");
        assertThat(rows.get(1).path("id").asLong()).isEqualTo(missing);
        assertThat(rows.get(1).path("group").asString()).isEqualTo("UNKNOWN");
        assertThat(rows.get(0).path("score").asDouble())
                .isEqualTo(rows.get(1).path("score").asDouble())
                .isEqualTo(1.0);
        for (String filter :
                List.of(
                        "\"provinces\":[\"79\"]",
                        "\"birthYear\":{\"from\":1980}",
                        "\"gender\":\"FEMALE\"",
                        "\"languages\":[\"en\"]")) {
            assertThat(resultIds(query(titles(role), filter)))
                    .contains(known, missing)
                    .doesNotContain(wrong);
        }
        jdbc.update("DELETE FROM \"SEARCH\".\"CANDIDATE_INDEX\" WHERE \"CANDIDATE_ID\"=?", missing);
        assertThat(resultIds(query(titles(role), filters)))
                .contains(known, missing)
                .doesNotContain(wrong);
        var filterOnly = query("", filters);
        assertThat(resultIds(filterOnly)).contains(known, missing).doesNotContain(wrong);
        for (var row : filterOnly.path("content"))
            assertThat(row.path("score").asDouble()).isZero();
    }

    @Test
    void freeTextRequiresEveryTermInSameGroupAndUsesProductText() throws Exception {
        long candidate = profile();
        UUID one = experience(candidate, null, null);
        UUID two = experience(candidate, null, null);
        jdbc.update(
                "UPDATE \"CANDIDATE\".\"EXPERIENCES\" SET"
                        + " \"TITLE_RAW\"='spectacularrole',\"COMPANY_RAW\"='spectacularcompany' WHERE"
                        + " \"ID\"=?",
                one);
        product(candidate, one, "spectacularproduct", "FMCG", false);
        product(candidate, two, "distantproduct", "FMCG", false);
        indexer.rebuild(candidate);
        assertThat(
                        resultIds(
                                query(
                                        "\"freeText\":[\" spectacularrole"
                                                + " \",\"spectacularcompany\",\"spectacularproduct\"]",
                                        "")))
                .containsExactly(candidate);
        assertThat(resultIds(query("\"freeText\":[\"spectacularrole\",\"distantproduct\"]", "")))
                .doesNotContain(candidate);
    }

    @Test
    void deletedRowsCannotMatchAndMissingExperienceIndexFallsBackToOwnId() throws Exception {
        long role = title(unique("S3 deleted"));
        long candidate = profile();
        UUID active = experience(candidate, null, role);
        UUID deleted = experience(candidate, null, role);
        product(candidate, active, "deletedproduct", "FMCG", true);
        product(candidate, deleted, "deletedposition", "FMCG", false);
        jdbc.update(
                "UPDATE \"CANDIDATE\".\"EXPERIENCES\" SET \"DELETED\"=true WHERE \"ID\"=?",
                deleted);
        indexer.rebuild(candidate);
        assertThat(resultIds(query("\"freeText\":[\"deletedposition\"]", "")))
                .doesNotContain(candidate);
        assertThat(resultIds(query("\"products\":{\"text\":[\"deletedproduct\"]}", "")))
                .doesNotContain(candidate);
        jdbc.update(
                "DELETE FROM \"SEARCH\".\"EXPERIENCE_INDEX\" WHERE \"EXPERIENCE_ID\"=?", active);
        var result = query(titles(role), "").path("content").get(0);
        assertThat(result.path("id").asLong()).isEqualTo(candidate);
        assertThat(result.path("groupId").asString()).isEqualTo(active.toString());
        assertThat(result.path("bestExperience").path("id").asString())
                .isEqualTo(active.toString());
    }

    @Test
    void rankingUsesBestPositionThenCandidateIdAndFetchesOneExtra() throws Exception {
        long role = title(unique("S3 ordering"));
        long first = profile();
        long second = profile();
        experience(first, null, role);
        experience(first, null, role);
        experience(second, null, role);
        rebuild(first, second);
        String body = "{\"position\":{" + titles(role) + "},\"limit\":1}";
        var response = post(body);
        assertThat(response.statusCode()).isEqualTo(200);
        var page = json.readTree(response.body());
        assertThat(resultIds(page)).containsExactly(second);
        assertThat(page.path("hasNext").asBoolean()).isTrue();
        var all = query(titles(role), "");
        assertThat(resultIds(all)).containsExactly(second, first);
        assertThat(all.path("hasNext").asBoolean()).isFalse();
        assertThat(all.path("content").get(1).path("score").asDouble()).isEqualTo(1.0);
    }

    @Test
    void fourRanksPrecedeScoresAndUnknownExactPrecedesUnknownEquivalent() throws Exception {
        long exact = mappedTitle("FINANCE", "DIRECTOR");
        long equivalent = mappedTitle("FINANCE", "DIRECTOR");
        long parent = company(unique("S3 rank parent"), null, "USER");
        long child = company(unique("S3 rank child"), parent, "USER");
        long rank1 = profile();
        long rank2 = profile();
        long rank3 = profile();
        long rank4 = profile();
        UUID one = experience(rank1, child, exact);
        UUID two = experience(rank2, parent, equivalent);
        experience(rank3, parent, exact);
        experience(rank4, parent, equivalent);
        // A worse second position must not add to, or replace, the candidate's best rank.
        experience(rank1, parent, equivalent);
        product(rank1, one, "rankproduct", "FMCG", false);
        product(rank2, two, "rankproduct", "FMCG", false);
        rebuild(rank1, rank2, rank3, rank4);
        var page =
                query(
                        "\"titles\":{\"ids\":["
                                + exact
                                + "]},\"companies\":{\"ids\":["
                                + parent
                                + "]},\"products\":{\"text\":[\"rankproduct\"]}",
                        "");
        assertThat(resultIds(page)).containsExactly(rank1, rank2, rank3, rank4);
        var rows = page.path("content");
        assertThat(rows.get(0).path("group").asString()).isEqualTo("EXACT");
        assertThat(rows.get(1).path("group").asString()).isEqualTo("EQUIVALENT");
        assertThat(rows.get(2).path("group").asString()).isEqualTo("UNKNOWN");
        assertThat(rows.get(3).path("group").asString()).isEqualTo("UNKNOWN");
        assertThat(rows.get(0).path("score").asDouble()).isEqualTo(0.9);
        assertThat(rows.get(1).path("score").asDouble()).isEqualTo(1.0);
        assertThat(rows.get(2).path("score").asDouble()).isEqualTo(0.666667);
    }

    @Test
    void filterOnlyIncludesProfilesWithoutExperiencesAndGroupTieUsesSmallestId() throws Exception {
        long empty = profile();
        indexer.rebuild(empty);
        jdbc.update("DELETE FROM \"SEARCH\".\"CANDIDATE_INDEX\" WHERE \"CANDIDATE_ID\"=?", empty);
        var filterOnly = query("", "\"birthYear\":{\"to\":2000}");
        assertThat(resultIds(filterOnly)).contains(empty);
        for (var result : filterOnly.path("content")) {
            if (result.path("id").asLong() == empty) {
                assertThat(result.path("group").asString()).isEqualTo("UNKNOWN");
                assertThat(result.path("score").asDouble()).isZero();
                assertThat(result.path("bestExperience").isNull()).isTrue();
            }
        }
        long role = title(unique("S3 tie"));
        long id = profile();
        experience(id, null, role);
        experience(id, null, role);
        indexer.rebuild(id);
        UUID expected =
                jdbc.queryForList(
                                "SELECT \"GROUP_ID\" FROM \"SEARCH\".\"EXPERIENCE_INDEX\" WHERE \"CANDIDATE_ID\"=? ORDER BY \"GROUP_ID\"",
                                UUID.class,
                                id)
                        .getFirst();
        assertThat(query(titles(role), "").path("content").get(0).path("groupId").asString())
                .isEqualTo(expected.toString());
    }

    @Test
    void configuredThresholdsAndLimitsApplyWithoutLeakingTransactionSettings() throws Exception {
        long company = company(unique("S3 settings"), null, "USER");
        long child = company(unique("S3 settings child"), company, "USER");
        long candidate = profile();
        UUID row = experience(candidate, child, null);
        product(candidate, row, "masan", "FMCG", false);
        indexer.rebuild(candidate);
        jdbc.queryForObject("SELECT word_similarity('synthetic','synthetic')", Double.class);
        String originalThreshold =
                jdbc.queryForObject(
                        "SELECT current_setting('pg_trgm.word_similarity_threshold')",
                        String.class);
        var productThreshold = properties.getProductSimilarity();
        var freeThreshold = properties.getFreeTextSimilarity();
        var groupScore = properties.getGroupScore();
        int defaultLimit = properties.getDefaultLimit();
        int maxLimit = properties.getMaxLimit();
        try {
            properties.setProductSimilarity(new BigDecimal("0.2"));
            properties.setFreeTextSimilarity(new BigDecimal("0.2"));
            assertThat(resultIds(query("\"products\":{\"text\":[\"massan\"]}", "")))
                    .contains(candidate);
            assertThat(resultIds(query("\"freeText\":[\"massan\"]", ""))).contains(candidate);
            properties.setProductSimilarity(new BigDecimal("0.99"));
            properties.setFreeTextSimilarity(new BigDecimal("0.99"));
            assertThat(resultIds(query("\"products\":{\"text\":[\"massan\"]}", "")))
                    .doesNotContain(candidate);
            assertThat(resultIds(query("\"freeText\":[\"massan\"]", ""))).doesNotContain(candidate);
            properties.setGroupScore(new BigDecimal("0.6"));
            assertThat(
                            query("\"companies\":{\"ids\":[" + company + "]}", "")
                                    .path("content")
                                    .get(0)
                                    .path("score")
                                    .asDouble())
                    .isEqualTo(0.6);
            long second = profile();
            experience(second, company, null);
            indexer.rebuild(second);
            properties.setDefaultLimit(1);
            properties.setMaxLimit(1);
            var limited = query("\"companies\":{\"ids\":[" + company + "]}", "");
            assertThat(resultIds(limited)).containsExactly(second);
            assertThat(limited.path("hasNext").asBoolean()).isTrue();
            assertThat(post("{\"filters\":{\"gender\":\"MALE\"},\"limit\":2}").statusCode())
                    .isEqualTo(400);
            assertThat(
                            jdbc.queryForObject(
                                    "SELECT current_setting('pg_trgm.word_similarity_threshold')",
                                    String.class))
                    .isEqualTo(originalThreshold);
        } finally {
            properties.setProductSimilarity(productThreshold);
            properties.setFreeTextSimilarity(freeThreshold);
            properties.setGroupScore(groupScore);
            properties.setDefaultLimit(defaultLimit);
            properties.setMaxLimit(maxLimit);
        }
    }

    @Test
    void validationReturnsSpecificFieldsAndRejectsUnknownFieldsAtEveryLevel() throws Exception {
        long wrongKind = company(unique("S3 wrong kind"), null, "USER");
        var cases = new java.util.LinkedHashMap<String, String>();
        cases.put("{}", "body");
        cases.put("[]", "body");
        cases.put("{\"surprise\":true}", "surprise");
        cases.put("{\"position\":{\"surprise\":1}}", "position.surprise");
        cases.put("{\"position\":{\"titles\":{\"surprise\":1}}}", "position.titles.surprise");
        cases.put("{\"position\":{\"companies\":{\"surprise\":1}}}", "position.companies.surprise");
        cases.put("{\"position\":{\"products\":{\"surprise\":1}}}", "position.products.surprise");
        cases.put("{\"filters\":{\"surprise\":1}}", "filters.surprise");
        cases.put("{\"filters\":{\"birthYear\":{\"surprise\":1}}}", "filters.birthYear.surprise");
        for (String value :
                List.of(
                        "0",
                        "-1",
                        "9223372036854775808",
                        "1.5",
                        "null",
                        "\"1\"",
                        "9223372036854775807",
                        Long.toString(wrongKind))) {
            cases.put(
                    "{\"position\":{\"titles\":{\"ids\":[" + value + "]}}}",
                    "position.titles.ids[0]");
        }
        long title = title(unique("S3 wrong company kind"));
        cases.put(
                "{\"position\":{\"companies\":{\"ids\":[" + title + "]}}}",
                "position.companies.ids[0]");
        cases.put(
                "{\"position\":{\"freeText\":["
                        + String.join(",", java.util.Collections.nCopies(11, "\"term\""))
                        + "]}}",
                "position");
        for (String text : List.of("", "  ", "a".repeat(101))) {
            cases.put(
                    json.writeValueAsString(Map.of("position", Map.of("freeText", List.of(text)))),
                    "position.freeText[0]");
            cases.put(
                    json.writeValueAsString(
                            Map.of("position", Map.of("products", Map.of("text", List.of(text))))),
                    "position.products.text[0]");
        }
        for (String code : List.of("OTHER", "WRONG", "fmcg"))
            cases.put(
                    "{\"position\":{\"products\":{\"domains\":[\"" + code + "\"]}}}",
                    "position.products.domains[0]");
        cases.put("{\"filters\":{\"provinces\":[\"HCM\"]}}", "filters.provinces[0]");
        cases.put("{\"filters\":{\"birthYear\":{}}}", "filters.birthYear");
        cases.put("{\"filters\":{\"birthYear\":{\"from\":1899}}}", "filters.birthYear.from");
        cases.put("{\"filters\":{\"birthYear\":{\"to\":9999}}}", "filters.birthYear.to");
        cases.put("{\"filters\":{\"birthYear\":{\"from\":2000,\"to\":1999}}}", "filters.birthYear");
        cases.put("{\"filters\":{\"gender\":\"male\"}}", "filters.gender");
        for (String code : List.of("EN", "eng", "e1"))
            cases.put("{\"filters\":{\"languages\":[\"" + code + "\"]}}", "filters.languages[0]");
        cases.put(
                "{\"filters\":{\"languages\":["
                        + String.join(",", java.util.Collections.nCopies(11, "\"en\""))
                        + "]}}",
                "filters.languages");
        for (String limit : List.of("0", "51", "1.1", "\"30\""))
            cases.put("{\"filters\":{\"gender\":\"MALE\"},\"limit\":" + limit + "}", "limit");
        for (var entry : cases.entrySet()) {
            var response = post(entry.getKey());
            assertThat(response.statusCode()).as(entry.getValue()).isEqualTo(400);
            assertThat(response.body())
                    .contains("VALIDATION_ERROR", "\"field\":\"" + entry.getValue() + "\"");
        }
        jdbc.update(
                "UPDATE \"CATALOG\".\"TAXONOMY_CODES\" SET \"ACTIVE\"=false WHERE \"KIND\"='DOMAIN'"
                        + " AND \"CODE\"='FMCG'");
        jdbc.update("UPDATE \"CATALOG\".\"PROVINCES\" SET \"ACTIVE\"=false WHERE \"CODE\"='01'");
        try {
            assertThat(post("{\"position\":{\"products\":{\"domains\":[\"FMCG\"]}}}").statusCode())
                    .isEqualTo(400);
            assertThat(post("{\"filters\":{\"provinces\":[\"01\"]}}").statusCode()).isEqualTo(400);
        } finally {
            jdbc.update(
                    "UPDATE \"CATALOG\".\"TAXONOMY_CODES\" SET \"ACTIVE\"=true WHERE"
                            + " \"KIND\"='DOMAIN' AND \"CODE\"='FMCG'");
            jdbc.update("UPDATE \"CATALOG\".\"PROVINCES\" SET \"ACTIVE\"=true WHERE \"CODE\"='01'");
        }
    }

    @Test
    void actualPreparedStatementCanUseTitleCompanyAndTrigramIndexes() throws Exception {
        long role = title(unique("S3 explain"));
        long company = company(unique("S3 explain company"), null, "USER");
        long candidate = profile();
        UUID row = experience(candidate, company, role);
        jdbc.update(
                "UPDATE \"CANDIDATE\".\"EXPERIENCES\" SET \"TITLE_RAW\"='explainneedle' WHERE"
                        + " \"ID\"=?",
                row);
        product(candidate, row, "explainproduct", "FMCG", false);
        indexer.rebuild(candidate);
        explain("{\"position\":{" + titles(role) + "}}", "IDX_EXPERIENCES_TITLE_ID");
        explain(
                "{\"position\":{\"companies\":{\"ids\":[" + company + "],\"includeGroup\":false}}}",
                "IDX_EXPERIENCES_COMPANY_ID");
        explain(
                "{\"position\":{\"freeText\":[\"explainneedle\"]}}",
                "IX_EXPERIENCE_INDEX_TITLE_TRGM");
        explain(
                "{\"position\":{\"products\":{\"text\":[\"explainproduct\"]}}}",
                "IX_EXPERIENCE_PRODUCTS_NAME_TRGM");
    }

    private void explain(String body, String index) {
        var request = CandidateSearchV2Request.from(json.readTree(body));
        new TransactionTemplate(transactions)
                .executeWithoutResult(
                        status -> {
                            var rows = repository.search(request, properties, 30);
                            assertThat(rows).isNotEmpty();
                            var prepared = repository.prepare(request, properties, 30);
                            var named = new NamedParameterJdbcTemplate(jdbc);
                            String plan =
                                    String.join(
                                            "\n",
                                            named.queryForList(
                                                    "EXPLAIN " + prepared.sql(),
                                                    prepared.parameters(),
                                                    String.class));
                            if (!plan.contains(index)) {
                                // As in D4a, small fixtures may prefer scans; prove index
                                // eligibility explicitly.
                                jdbc.execute("SET LOCAL enable_seqscan=off");
                                jdbc.execute("SET LOCAL enable_indexscan=off");
                                plan =
                                        String.join(
                                                "\n",
                                                named.queryForList(
                                                        "EXPLAIN " + prepared.sql(),
                                                        prepared.parameters(),
                                                        String.class));
                            }
                            assertThat(plan).contains(index);
                        });
    }

    private long profile() {
        return candidate("Synthetic S3 profile", null, null, null, null, null, null, 0);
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

    private void product(
            long candidate, UUID experience, String text, String domain, boolean deleted) {
        jdbc.update(
                """
                INSERT INTO "CANDIDATE"."EXPERIENCE_PRODUCTS"
                  ("CANDIDATE_ID","EXPERIENCE_ID","NAME_RAW","NAME_FOLDED","DOMAIN_CODE","STATE","ORIGIN","DELETED")
                VALUES (?,?,?,?,?,'CONFIRMED','USER',?)
                """,
                candidate,
                experience,
                text,
                CatalogText.fold(text),
                domain,
                deleted);
    }

    private long mappedTitle(String function, String seniority) {
        long id = title(unique("S3 mapped"));
        jdbc.update(
                "UPDATE \"CATALOG\".\"ENTRIES\" SET"
                        + " \"FUNCTION_CODES\"=?::text[],\"SENIORITY_CODE\"=?,\"PROPOSED_LABEL\"='Synthetic'"
                        + " WHERE \"ID\"=?",
                new String[] {function},
                seniority,
                id);
        return id;
    }

    private void rebuild(long... ids) {
        for (long id : ids) indexer.rebuild(id);
    }

    private String titles(long id) {
        return "\"titles\":{\"ids\":[" + id + "],\"equivalent\":false}";
    }

    private JsonNode query(String position, String filters) throws Exception {
        var response = post("{\"position\":{" + position + "},\"filters\":{" + filters + "}}");
        assertThat(response.statusCode()).isEqualTo(200);
        return json.readTree(response.body());
    }

    private HttpResponse<String> post(String body) throws Exception {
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
