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
            "cv.candidate.publication.enabled=false",
            "cv.search.nightly-cron=-",
            "cv.search.v2.enabled=true",
            // Legacy assertions pin full-match groups; PARTIAL is covered by
            // CandidateSearchV2PartialIntegrationTests.
            "cv.search.v2.partial-enabled=false",
            "cv.search.v2.suggestions-refresh-cron=-"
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
        assertThat(match(rows.get(1), "COMPANY").path("kind").asString()).isEqualTo("GROUP");
        assertThat(match(rows.get(1), "COMPANY").path("score").asDouble()).isEqualTo(0.7);
        assertThat(match(rows.get(0), "COMPANY").path("kind").asString()).isEqualTo("DIRECT");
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
        jdbc.update(
                "UPDATE \"CANDIDATE\".\"EXPERIENCE_PRODUCTS\" pd SET \"DOCUMENT_ID\"=e.\"DOCUMENT_ID\" FROM \"CANDIDATE\".\"EXPERIENCES\" e WHERE e.\"ID\"=pd.\"EXPERIENCE_ID\" AND e.\"CANDIDATE_ID\"=?",
                candidate);
        indexer.rebuild(candidate);
        assertThat(
                        jdbc.queryForList(
                                "SELECT DISTINCT \"GROUP_ID\" FROM \"SEARCH\".\"EXPERIENCE_INDEX\""
                                        + " WHERE \"CANDIDATE_ID\"=?",
                                UUID.class,
                                candidate))
                .hasSize(1);
        var productOnly = query(titles(role) + ",\"products\":{\"text\":[\"omachi\"]}", "");
        assertThat(result(productOnly, candidate).path("bestExperience").path("id").asString())
                .isEqualTo(first.toString());
        var result =
                query(
                        titles(role)
                                + ",\"products\":{\"text\":[\"wrong\",\"omachi\"],\"domains\":[\"LOGISTICS\"]}",
                        "");
        assertThat(resultIds(result)).containsExactly(candidate);
        assertThat(result.path("content").get(0).path("score").asDouble()).isEqualTo(1.0);
        assertThat(result.path("content").get(0).path("bestExperience").path("id").asString())
                .isEqualTo(
                        List.of(first.toString(), second.toString()).stream()
                                .sorted()
                                .findFirst()
                                .orElseThrow());
        var titleEvidence = match(result.path("content").get(0), "TITLE").path("evidence");
        assertThat(titleEvidence.path("documentId").asLong()).isPositive();
        assertThat(
                        result.path("content")
                                .get(0)
                                .path("bestExperience")
                                .path("startDate")
                                .asString())
                .isEqualTo("2020-01-01");
        assertThat(result.path("content").get(0).path("bestExperience").path("endDate").asString())
                .isEqualTo("2021-01-01");
        assertThat(
                        match(result.path("content").get(0), "PRODUCT")
                                .path("evidence")
                                .path("documentId")
                                .asLong())
                .isEqualTo(
                        jdbc.queryForObject(
                                "SELECT \"DOCUMENT_ID\" FROM \"CANDIDATE\".\"EXPERIENCES\" WHERE \"ID\"=?",
                                Long.class,
                                first));
        assertThat(
                        match(result.path("content").get(0), "PRODUCT")
                                .path("evidence")
                                .path("experienceId")
                                .asString())
                .isEqualTo(first.toString());
        assertThat(
                        match(result.path("content").get(0), "DOMAIN")
                                .path("evidence")
                                .path("experienceId")
                                .asString())
                .isEqualTo(second.toString());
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
    void provinceFilterUsesTheCvNameForFormerProvincesAndHometownWithSource() throws Exception {
        long role = title(unique("S12 province"));
        long oldName = profile();
        long merged = profile();
        long hometownOnly = profile();
        long both = profile();
        long none = profile();
        for (long id : List.of(oldName, merged, hometownOnly, both, none))
            experience(id, null, role);
        setPlaces(oldName, "Bình Dương", null);
        setPlaces(merged, "Hồ Chí Minh", null);
        setPlaces(hometownOnly, "Hà Nội", "Bình Dương");
        setPlaces(both, "Bình Dương", "Bình Dương");
        rebuild(oldName, merged, hometownOnly, both, none);

        var former = query(titles(role), "\"provinces\":[\"binh duong\"]").path("content");
        assertThat(resultIds(query(titles(role), "\"provinces\":[\"binh duong\"]")))
                .contains(oldName, hometownOnly, both, none)
                .doesNotContain(merged);
        for (var row : former) {
            long id = row.path("id").asLong();
            if (id == oldName || id == both) {
                assertThat(row.path("province").path("source").asString()).isEqualTo("LOCATION");
                assertThat(row.path("province").path("code").asString()).isEqualTo("binh duong");
                assertThat(row.path("province").path("name").asString()).isEqualTo("Bình Dương");
            }
            if (id == hometownOnly)
                assertThat(row.path("province").path("source").asString()).isEqualTo("HOMETOWN");
            if (id == none) {
                assertThat(strings(row.path("unknown"))).containsExactly("PROVINCE");
                assertThat(row.path("province").isNull()).isTrue();
            }
        }
        // The current unit does not pull in the provinces merged into it.
        assertThat(resultIds(query(titles(role), "\"provinces\":[\"ho chi minh\"]")))
                .contains(merged, none)
                .doesNotContain(oldName, hometownOnly, both);
        // Without a province filter the address is shown first, then the hometown.
        for (var row : query(titles(role), "").path("content")) {
            long id = row.path("id").asLong();
            if (id == hometownOnly)
                assertThat(row.path("province").path("name").asString()).isEqualTo("Hà Nội");
        }
    }

    @Test
    void hueAndThuaThienHueShareTheSameFilterKey() throws Exception {
        long role = title(unique("S12 hue"));
        long modern = profile();
        long old = profile();
        for (long id : List.of(modern, old)) experience(id, null, role);
        setPlaces(modern, "Huế", null);
        setPlaces(old, "Thừa Thiên Huế", null);
        rebuild(modern, old);
        assertThat(resultIds(query(titles(role), "\"provinces\":[\"hue\"]"))).contains(modern, old);
    }

    @Test
    void multiProvinceFilterIsAnOrAcrossCurrentAndFormerAndDoesNotDuplicateCandidates()
            throws Exception {
        long role = title(unique("S12 multi"));
        long current = profile();
        long former = profile();
        long both = profile();
        long other = profile();
        for (long id : List.of(current, former, both, other)) experience(id, null, role);
        setPlaces(current, "Hà Nội", null);
        setPlaces(former, "Hà Tây", null);
        setPlaces(both, "Hà Nội", "Bình Dương");
        setPlaces(other, "Đà Nẵng", null);
        rebuild(current, former, both, other);
        var page = query(titles(role), "\"provinces\":[\"ha noi\",\"binh duong\"]");
        var ids = resultIds(page);
        assertThat(ids).contains(current, both).doesNotContain(other);
        assertThat(ids).doesNotHaveDuplicates();
        for (var row : page.path("content"))
            if (row.path("id").asLong() == both)
                assertThat(row.path("province").path("source").asString()).isEqualTo("LOCATION");
    }

    @Test
    void unlistedLocationWithMatchingHometownIsReturnedAsHometown() throws Exception {
        long role = title(unique("S12 unlisted"));
        long candidate = profile();
        experience(candidate, null, role);
        setPlaces(candidate, "Synthetic Nowhere", "Bình Dương");
        rebuild(candidate);
        assertThat(
                        jdbc.queryForObject(
                                "SELECT \"LOCATION_PROVINCE_KEY\" FROM \"SEARCH\".\"CANDIDATE_INDEX\" WHERE \"CANDIDATE_ID\"=?",
                                String.class,
                                candidate))
                .isNull();
        var rows = query(titles(role), "\"provinces\":[\"binh duong\"]").path("content");
        assertThat(rows.size()).isEqualTo(1);
        assertThat(rows.get(0).path("province").path("source").asString()).isEqualTo("HOMETOWN");
    }

    @Test
    void provinceCodeIsStillWrittenButUnknownProvinceKeysAreRejected() throws Exception {
        long role = title(unique("S12 code"));
        long candidate = profile();
        experience(candidate, null, role);
        setPlaces(candidate, "Hồ Chí Minh", null);
        rebuild(candidate);
        assertThat(
                        jdbc.queryForObject(
                                "SELECT \"PROVINCE_CODE\" FROM \"SEARCH\".\"CANDIDATE_INDEX\" WHERE \"CANDIDATE_ID\"=?",
                                String.class,
                                candidate))
                .isEqualTo("79");
        // Current behaviour: a key that is not in PROVINCE_NAMES (including old numeric codes) is a
        // 400.
        var response = post("{\"filters\":{\"provinces\":[\"no such key\"]}}");
        assertThat(response.statusCode()).isEqualTo(400);
        assertThat(response.body()).contains("VALIDATION_ERROR", "filters.provinces[0]");
        assertThat(post("{\"filters\":{\"provinces\":[\"79\"]}}").statusCode()).isEqualTo(400);
    }

    @Test
    void aliasTextIsIndexedUnderTheKeyTheOptionsAliasPointsAt() throws Exception {
        long id = profile();
        setPlaces(id, "Vũng Tàu", null);
        rebuild(id);
        assertThat(
                        jdbc.queryForObject(
                                "SELECT \"LOCATION_PROVINCE_KEY\" FROM \"SEARCH\".\"CANDIDATE_INDEX\" WHERE \"CANDIDATE_ID\"=?",
                                String.class,
                                id))
                .isEqualTo("ba ria - vung tau");
    }

    private void setPlaces(long id, String location, String hometown) {
        jdbc.update(
                "UPDATE \"CANDIDATE\".\"PROFILES\" SET \"LOCATION\"=?,\"BASIC\"=?::jsonb WHERE \"CANDIDATE_ID\"=?",
                location,
                hometown == null ? "{}" : "{\"hometown\":\"" + hometown + "\"}",
                id);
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
                        + " \"LOCATION_PROVINCE_KEY\"='ha noi',\"BIRTH_YEAR\"=1970,\"GENDER\"='MALE',\"LANGUAGE_CODES\"='{fr}'"
                        + " WHERE \"CANDIDATE_ID\"=?",
                wrong);
        String filters =
                "\"provinces\":[\"binh duong\"],\"birthYear\":{\"from\":1980,\"to\":1990},\"gender\":\"FEMALE\",\"languages\":[\"en\"]";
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
                        "\"provinces\":[\"binh duong\"]",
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
        // Only a hometown inside the selected provinces earns the bonus; nothing else adds score.
        for (var row : filterOnly.path("content")) {
            // The index row of one candidate was deleted above, so it has no hometown key.
            var keys =
                    jdbc.queryForList(
                            "SELECT \"HOMETOWN_PROVINCE_KEY\" FROM \"SEARCH\".\"CANDIDATE_INDEX\" WHERE \"CANDIDATE_ID\"=?",
                            String.class,
                            row.path("id").asLong());
            String hometown = keys.isEmpty() ? null : keys.getFirst();
            assertThat(row.path("score").asDouble())
                    .isEqualTo("binh duong".equals(hometown) ? 0.05 : 0.0);
        }
        for (var row : query("", "\"gender\":\"FEMALE\"").path("content"))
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
        assertThat(bestGroup(result)).isEqualTo(active);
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
        assertThat(bestGroup(query(titles(role), "").path("content").get(0))).isEqualTo(expected);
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
            assertThat(post("{\"filters\":{\"provinces\":[\"ha noi\"]}}").statusCode())
                    .isEqualTo(400);
        } finally {
            jdbc.update("UPDATE \"CATALOG\".\"PROVINCES\" SET \"ACTIVE\"=true WHERE \"CODE\"='01'");
            jdbc.update(
                    "UPDATE \"CATALOG\".\"TAXONOMY_CODES\" SET \"ACTIVE\"=true WHERE"
                            + " \"KIND\"='DOMAIN' AND \"CODE\"='FMCG'");
        }
    }

    @Test
    void unlinkedTitlesMatchOnlySelectedNamesAndDoneAliasesAtExactRank() throws Exception {
        String name = unique("S6 selected title");
        String spelling = unique("S6 title alias");
        String pending = unique("S6 pending title");
        long selected = title(name);
        alias("TITLE", spelling, selected, "DONE");
        alias("TITLE", pending, null, "PENDING");
        String equivalentName = unique("S6 equivalent title");
        long equivalent = title(equivalentName);
        long wrongKind = company(unique("S6 wrong kind"), null, "USER");
        String companyAlias = unique("S6 company only alias");
        alias("COMPANY", companyAlias, wrongKind, "DONE");
        var matching = new java.util.HashMap<Long, UUID>();
        for (String raw :
                List.of(
                        name,
                        spelling,
                        spelling + " extra",
                        pending,
                        equivalentName,
                        companyAlias)) {
            long candidate = profile();
            UUID row = experience(candidate, null, null);
            rawNames(row, raw, "unrelated company");
            indexer.rebuild(candidate);
            if (raw.equals(name) || raw.equals(spelling)) matching.put(candidate, row);
        }
        long linkedElsewhere = profile();
        UUID linked = experience(linkedElsewhere, null, equivalent);
        rawNames(linked, spelling, "unrelated company");
        indexer.rebuild(linkedElsewhere);
        var page = query(titles(selected), "");
        assertThat(resultIds(page)).containsExactlyInAnyOrderElementsOf(matching.keySet());
        for (var entry : matching.entrySet()) {
            var row = result(page, entry.getKey());
            assertThat(row.path("group").asString()).isEqualTo("EXACT");
            assertThat(row.path("score").asDouble()).isEqualTo(1);
            assertThat(row.path("aiSuggested").asBoolean()).isFalse();
            var reason = match(row, "TITLE");
            assertThat(reason.path("kind").asString()).isEqualTo("ALIAS");
            assertThat(reason.path("score").asDouble()).isEqualTo(1);
            assertThat(reason.path("value").asLong()).isEqualTo(selected);
            assertThat(reason.path("evidence").path("field").asString()).isEqualTo("TITLE");
            assertThat(reason.path("evidence").path("experienceId").asString())
                    .isEqualTo(entry.getValue().toString());
        }
        // Equivalent catalog metadata never supplies aliases for an unlinked title.
        var withEquivalents =
                query("\"titles\":{\"ids\":[" + selected + "],\"equivalent\":true}", "");
        assertThat(resultIds(withEquivalents)).containsAll(matching.keySet());
        for (var row : withEquivalents.path("content")) {
            if (row.path("bestExperience").path("titleId").isNull()) {
                assertThat(matching).containsKey(row.path("id").asLong());
            }
        }
    }

    @Test
    void unlinkedCompanyNamesAndAliasesKeepDirectAndGroupScoresWithoutIndustryInference()
            throws Exception {
        String parentName = unique("S6 parent name");
        String childName = unique("S6 child name");
        String parentAlias = unique("S6 parent alias");
        String childAlias = unique("S6 child alias");
        long parent = company(parentName, null, "USER");
        long child = company(childName, parent, "USER");
        alias("COMPANY", parentAlias, parent, "DONE");
        alias("COMPANY", childAlias, child, "DONE");
        jdbc.update(
                "UPDATE \"CATALOG\".\"ENTRIES\" SET \"INDUSTRY_CODE\"='FMCG' WHERE \"ID\" IN (?,?)",
                parent,
                child);
        var direct = new java.util.ArrayList<Long>();
        var grouped = new java.util.ArrayList<Long>();
        for (String raw :
                List.of(parentName, parentAlias, childName, childAlias, childName + " extra")) {
            long candidate = profile();
            UUID row = experience(candidate, null, null);
            rawNames(row, "unrelated title", raw);
            product(candidate, row, "synthetic unrelated domain", "LOGISTICS", false);
            indexer.rebuild(candidate);
            if (raw.equals(parentName) || raw.equals(parentAlias)) direct.add(candidate);
            else if (raw.equals(childName) || raw.equals(childAlias)) grouped.add(candidate);
        }
        String companies = "\"companies\":{\"ids\":[" + parent + "],\"includeGroup\":true}";
        var page = query(companies, "");
        var expected = new java.util.ArrayList<>(direct);
        expected.addAll(grouped);
        assertThat(resultIds(page)).containsExactlyInAnyOrderElementsOf(expected);
        for (long candidate : expected) {
            var row = result(page, candidate);
            var reason = match(row, "COMPANY");
            assertThat(row.path("group").asString()).isEqualTo("EXACT");
            assertThat(row.path("score").asDouble()).isEqualTo(direct.contains(candidate) ? 1 : .7);
            assertThat(row.path("aiSuggested").asBoolean()).isFalse();
            assertThat(reason.path("kind").asString())
                    .isEqualTo(direct.contains(candidate) ? "ALIAS" : "GROUP");
            assertThat(reason.path("score").asDouble())
                    .isEqualTo(direct.contains(candidate) ? 1 : .7);
            assertThat(reason.path("value").asLong()).isEqualTo(parent);
            assertThat(reason.path("evidence").path("field").asString()).isEqualTo("COMPANY");
            assertThat(reason.path("evidence").path("experienceId").asString())
                    .isEqualTo(row.path("bestExperience").path("id").asString());
        }
        assertThat(
                        resultIds(
                                query(
                                        "\"companies\":{\"ids\":["
                                                + parent
                                                + "],\"includeGroup\":false}",
                                        "")))
                .containsExactlyInAnyOrderElementsOf(direct);
        assertThat(resultIds(query(companies + ",\"products\":{\"domains\":[\"FMCG\"]}", "")))
                .doesNotContainAnyElementsOf(expected);
    }

    @Test
    void unlinkedAliasesCannotBorrowTitleAndCompanyFromDifferentPositions() throws Exception {
        String titleAlias = unique("S6 same row title");
        String companyName = unique("S6 same row company");
        long selected = title(unique("S6 canonical role"));
        long company = company(companyName, null, "USER");
        alias("TITLE", titleAlias, selected, "DONE");
        long split = profile();
        rawNames(experience(split, null, null), titleAlias, "unrelated first company");
        rawNames(experience(split, null, null), "unrelated second title", companyName);
        long same = profile();
        UUID experience = experience(same, null, null);
        rawNames(experience, titleAlias, companyName);
        rebuild(split, same);
        var page = query(titles(selected) + ",\"companies\":{\"ids\":[" + company + "]}", "");
        assertThat(resultIds(page)).containsExactly(same);
        for (var reason : result(page, same).path("matches")) {
            assertThat(reason.path("kind").asString()).isEqualTo("ALIAS");
            assertThat(reason.path("evidence").path("experienceId").asString())
                    .isEqualTo(experience.toString());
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
        explain(
                "{\"position\":{\"products\":{\"domains\":[\"FMCG\"]}}}",
                "IX_EXPERIENCE_PRODUCTS_DOMAIN");
    }

    @Test
    void actualPreparedStatementCanUseTrigramIndexesForUnlinkedAliases() throws Exception {
        long role = title(unique("S6 explain alias role"));
        long company = company(unique("S6 explain alias company"), null, "USER");
        String titleAlias = unique("S6 explain title alias");
        String companyAlias = unique("S6 explain company alias");
        alias("TITLE", titleAlias, role, "DONE");
        alias("COMPANY", companyAlias, company, "DONE");
        long unlinked = profile();
        UUID unlinkedRow = experience(unlinked, null, null);
        rawNames(unlinkedRow, titleAlias, companyAlias);
        indexer.rebuild(unlinked);
        // Unlinked rows are common; NULL catalog IDs must not look selective to the planner.
        // The class's isolated-schema cleanup also removes this synthetic background data.
        long background = profile();
        jdbc.update(
                """
                WITH background AS (
                  INSERT INTO "CANDIDATE"."EXPERIENCES"
                    ("ID","CANDIDATE_ID","TITLE_ID","COMPANY_ID","TITLE_RAW","COMPANY_RAW",
                     "DATA","STATE","ORIGIN")
                  SELECT gen_random_uuid(),?,NULL,NULL,
                    'synthetic background title ' || md5(n::text),
                    'synthetic background company ' || md5(n::text),'{}','CONFIRMED','USER'
                  FROM generate_series(1,3000) AS g(n)
                  RETURNING "ID","CANDIDATE_ID","TITLE_RAW","COMPANY_RAW"
                )
                INSERT INTO "SEARCH"."EXPERIENCE_INDEX"
                  ("EXPERIENCE_ID","CANDIDATE_ID","GROUP_ID","TITLE_FOLDED","COMPANY_FOLDED","UPDATED_AT")
                SELECT "ID","CANDIDATE_ID","ID",lower("TITLE_RAW"),lower("COMPANY_RAW"),now()
                FROM background
                """,
                background);
        jdbc.execute("ANALYZE \"CANDIDATE\".\"EXPERIENCES\"");
        jdbc.execute("ANALYZE \"SEARCH\".\"EXPERIENCE_INDEX\"");
        assertThat(resultIds(query(titles(role), ""))).containsExactly(unlinked);
        assertThat(resultIds(query("\"companies\":{\"ids\":[" + company + "]}", "")))
                .containsExactly(unlinked);
        explain("{\"position\":{" + titles(role) + "}}", "IX_EXPERIENCE_INDEX_TITLE_TRGM");
        explain(
                "{\"position\":{\"companies\":{\"ids\":[" + company + "],\"includeGroup\":false}}}",
                "IX_EXPERIENCE_INDEX_COMPANY_TRGM");
        long parent = company(unique("S6 explain parent"), null, "USER");
        jdbc.update(
                "UPDATE \"CATALOG\".\"ENTRIES\" SET \"PARENT_ID\"=? WHERE \"ID\"=?",
                parent,
                company);
        explain(
                "{\"position\":{\"companies\":{\"ids\":[" + parent + "],\"includeGroup\":true}}}",
                "IX_EXPERIENCE_INDEX_COMPANY_TRGM");
    }

    @Test
    void unknownListsOnlyRequestedMissingCriteriaInContractOrder() throws Exception {
        long role = title(unique("S3b unknown"));
        long candidate = profile();
        experience(candidate, null, role);
        indexer.rebuild(candidate);
        String filters =
                "\"provinces\":[\"ha noi\"],\"birthYear\":{\"to\":2000},\"gender\":\"MALE\",\"languages\":[\"en\"]";
        var row =
                query(
                                titles(role)
                                        + ",\"products\":{\"text\":[\"missing\"],\"domains\":[\"FMCG\"]}",
                                filters)
                        .path("content")
                        .get(0);
        assertThat(strings(row.path("unknown")))
                .containsExactly(
                        "PRODUCT", "DOMAIN", "PROVINCE", "BIRTH_YEAR", "GENDER", "LANGUAGES");
        assertThat(row.path("group").asString()).isEqualTo("UNKNOWN");
        assertThat(row.path("province").isNull()).isTrue();
        assertThat(row.path("matches").size()).isEqualTo(1);
        for (String criterion :
                List.of("PRODUCT", "DOMAIN", "PROVINCE", "BIRTH_YEAR", "GENDER", "LANGUAGES")) {
            String position = titles(role);
            String filter = "";
            switch (criterion) {
                case "PRODUCT" -> position += ",\"products\":{\"text\":[\"missing\"]}";
                case "DOMAIN" -> position += ",\"products\":{\"domains\":[\"FMCG\"]}";
                case "PROVINCE" -> filter = "\"provinces\":[\"ha noi\"]";
                case "BIRTH_YEAR" -> filter = "\"birthYear\":{\"to\":2000}";
                case "GENDER" -> filter = "\"gender\":\"MALE\"";
                case "LANGUAGES" -> filter = "\"languages\":[\"en\"]";
            }
            var missing = query(position, filter).path("content").get(0);
            assertThat(strings(missing.path("unknown"))).containsExactly(criterion);
            assertThat(missing.path("group").asString()).isEqualTo("UNKNOWN");
        }
        assertThat(strings(query(titles(role), "").path("content").get(0).path("unknown")))
                .isEmpty();
    }

    @Test
    void referencesScoresCatalogNamesProvinceAndAiLinkStatusAreSafe() throws Exception {
        long role = title(unique("S3b safe response"));
        long parent = company(unique("S3b parent"), null, "USER");
        long company = company(unique("S3b company"), parent, "USER");
        long candidate = profile();
        UUID experience = experience(candidate, company, role);
        jdbc.update(
                "UPDATE \"CANDIDATE\".\"EXPERIENCES\" SET \"NORMALIZATION_ORIGIN\"='AI',\"STATE\"='UNVERIFIED',\"DESCRIPTION_RAW\"='PRIVATE_DESCRIPTION_SENTINEL',\"DATA\"='{\"private\":\"PRIVATE_DATA_SENTINEL\"}' WHERE \"ID\"=?",
                experience);
        product(candidate, experience, "PRIVATE_PRODUCT_SENTINEL", "FMCG", false);
        jdbc.update(
                "UPDATE \"CANDIDATE\".\"EXPERIENCE_PRODUCTS\" SET \"NAME_FOLDED\"='omachi',\"EVIDENCE\"='{\"private\":\"PRIVATE_EVIDENCE_SENTINEL\"}' WHERE \"EXPERIENCE_ID\"=?",
                experience);
        indexer.rebuild(candidate);
        jdbc.update(
                "UPDATE \"SEARCH\".\"CANDIDATE_INDEX\" SET \"LOCATION_PROVINCE_KEY\"='ha noi' WHERE \"CANDIDATE_ID\"=?",
                candidate);
        String position =
                titles(role)
                        + ",\"companies\":{\"ids\":["
                        + parent
                        + "]},\"products\":{\"text\":[\"omachi\"],\"domains\":[\"FMCG\"]},\"freeText\":[\"omachi\"]";
        var page = query(position, "");
        var row = page.path("content").get(0);
        assertThat(row.path("aiSuggested").asBoolean()).isTrue();
        assertThat(row.path("province").path("source").asString()).isEqualTo("LOCATION");
        assertThat(row.path("province").path("name").asString()).isEqualTo("Hà Nội");
        assertThat(row.path("bestExperience").path("companyName").asString())
                .isEqualTo(
                        jdbc.queryForObject(
                                "SELECT \"NAME\" FROM \"CATALOG\".\"ENTRIES\" WHERE \"ID\"=?",
                                String.class,
                                company));
        assertThat(row.path("bestExperience").path("parentCompanyName").isNull()).isFalse();
        assertThat(row.path("bestExperience").path("titleName").isNull()).isFalse();
        for (String criterion : List.of("TITLE", "COMPANY", "PRODUCT", "DOMAIN", "FREE_TEXT")) {
            var reason = match(row, criterion);
            assertThat(reason.path("evidence").path("experienceId").asString())
                    .isEqualTo(experience.toString());
            assertThat(reason.path("evidence").path("documentId").isNull()).isTrue();
            assertThat(reason.path("score").asDouble())
                    .isEqualTo(criterion.equals("COMPANY") ? 0.7 : 1.0);
        }
        assertThat(match(row, "PRODUCT").path("value").asString()).isEqualTo("omachi");
        assertThat(match(row, "TITLE").path("kind").asString()).isEqualTo("EXACT");
        assertThat(match(row, "TITLE").path("value").asLong()).isEqualTo(role);
        assertThat(match(row, "TITLE").path("evidence").path("field").asString())
                .isEqualTo("TITLE");
        assertThat(match(row, "COMPANY").path("value").asLong()).isEqualTo(parent);
        assertThat(match(row, "COMPANY").path("evidence").path("field").asString())
                .isEqualTo("COMPANY");
        assertThat(match(row, "PRODUCT").path("kind").asString()).isEqualTo("EXACT");
        assertThat(match(row, "DOMAIN").path("kind").asString()).isEqualTo("EXACT");
        assertThat(match(row, "FREE_TEXT").path("kind").asString()).isEqualTo("EXACT");
        assertThat(match(row, "FREE_TEXT").path("value").asString()).isEqualTo("omachi");
        assertThat(match(row, "PRODUCT").path("evidence").path("productId").asLong()).isPositive();
        assertThat(match(row, "DOMAIN").path("evidence").path("field").asString())
                .isEqualTo("PRODUCT_DOMAIN");
        assertThat(page.toString())
                .doesNotContain(
                        "PRIVATE_DESCRIPTION_SENTINEL",
                        "PRIVATE_DATA_SENTINEL",
                        "PRIVATE_PRODUCT_SENTINEL",
                        "PRIVATE_EVIDENCE_SENTINEL");
        jdbc.update(
                "UPDATE \"CANDIDATE\".\"EXPERIENCES\" SET \"STATE\"='CONFIRMED' WHERE \"ID\"=?",
                experience);
        assertThat(query(position, "").path("content").get(0).path("aiSuggested").asBoolean())
                .isFalse();
        jdbc.update(
                "UPDATE \"CANDIDATE\".\"EXPERIENCES\" SET \"STATE\"='UNVERIFIED' WHERE \"ID\"=?",
                experience);
        for (String origin : List.of("USER", "")) {
            jdbc.update(
                    "UPDATE \"CANDIDATE\".\"EXPERIENCES\" SET \"NORMALIZATION_ORIGIN\"=? WHERE \"ID\"=?",
                    origin.isEmpty() ? null : origin,
                    experience);
            assertThat(query(position, "").path("content").get(0).path("aiSuggested").asBoolean())
                    .isFalse();
        }
    }

    @Test
    void aliasEquivalentFuzzyAndIndustryReasonsUseTheirActualEvidence() throws Exception {
        long chosen = mappedTitle("IT", "DIRECTOR");
        long equivalent = mappedTitle("IT", "DIRECTOR");
        long company = company(unique("S3b industry"), null, "USER");
        jdbc.update(
                "UPDATE \"CATALOG\".\"ENTRIES\" SET \"INDUSTRY_CODE\"='FMCG' WHERE \"ID\"=?",
                company);
        long candidate = profile();
        UUID row = experience(candidate, company, chosen);
        String alias = unique("Synthetic alias");
        alias("TITLE", alias, chosen, "DONE");
        jdbc.update(
                "UPDATE \"CANDIDATE\".\"EXPERIENCES\" SET \"TITLE_RAW\"=? WHERE \"ID\"=?",
                alias,
                row);
        product(candidate, row, "omachi noodles", null, false);
        indexer.rebuild(candidate);
        String products = ",\"products\":{\"text\":[\"omach\"],\"domains\":[\"FMCG\"]}";
        var result = query(titles(chosen) + products, "").path("content").get(0);
        assertThat(match(result, "TITLE").path("kind").asString()).isEqualTo("ALIAS");
        var fuzzy = match(result, "PRODUCT");
        assertThat(fuzzy.path("kind").asString()).isEqualTo("FUZZY");
        double expected =
                jdbc.queryForObject(
                        "SELECT word_similarity('omach','omachi noodles')", Double.class);
        assertThat(fuzzy.path("score").asDouble())
                .isCloseTo(expected, org.assertj.core.data.Offset.offset(0.000001));
        assertThat(fuzzy.path("evidence").path("field").asString()).isEqualTo("PRODUCT_NAME");
        assertThat(match(result, "DOMAIN").path("kind").asString()).isEqualTo("INDUSTRY");
        assertThat(match(result, "DOMAIN").path("score").asDouble()).isEqualTo(1);
        assertThat(match(result, "DOMAIN").path("evidence").path("field").asString())
                .isEqualTo("COMPANY_INDUSTRY");
        assertThat(match(result, "DOMAIN").path("evidence").path("productId").isNull()).isTrue();
        var equivalentResult =
                query("\"titles\":{\"ids\":[" + equivalent + "]}", "").path("content").get(0);
        assertThat(match(equivalentResult, "TITLE").path("kind").asString())
                .isEqualTo("EQUIVALENT");
        assertThat(match(equivalentResult, "TITLE").path("score").asDouble()).isEqualTo(1);
    }

    @Test
    void cursorWalksAllFourRanksIncludingTiesAndRejectsMalformedOrChangedQueries()
            throws Exception {
        long role = mappedTitle("OPERATIONS", "DIRECTOR");
        long equivalent = mappedTitle("OPERATIONS", "DIRECTOR");
        for (int n = 0; n < 12; n++) {
            long candidate = profile();
            UUID row = experience(candidate, null, n % 2 == 0 ? role : equivalent);
            if (n % 4 < 2) product(candidate, row, "cursorproduct", "FMCG", false);
            indexer.rebuild(candidate);
        }
        String position =
                "\"titles\":{\"ids\":[" + role + "]},\"products\":{\"text\":[\"cursorproduct\"]}";
        var expected = resultIds(query(position, ""));
        var actual = new java.util.ArrayList<Long>();
        String cursor = null;
        String firstCursor = null;
        for (int n = 0; n < 10; n++) {
            var response =
                    post(
                            "{\"position\":{"
                                    + position
                                    + "},\"limit\":2,\"cursor\":"
                                    + (cursor == null ? "null" : "\"" + cursor + "\"")
                                    + "}");
            assertThat(response.statusCode()).isEqualTo(200);
            var page = json.readTree(response.body());
            actual.addAll(resultIds(page));
            if (!page.path("hasNext").asBoolean()) {
                assertThat(page.path("nextCursor").isNull()).isTrue();
                break;
            }
            cursor = page.path("nextCursor").asString();
            if (firstCursor == null) firstCursor = cursor;
        }
        assertThat(actual).containsExactlyElementsOf(expected).doesNotHaveDuplicates();
        for (String invalid : List.of("", "!", "eA", firstCursor + "=")) {
            assertCursorError(
                    post("{\"position\":{" + position + "},\"cursor\":\"" + invalid + "\"}"));
        }
        assertCursorError(
                post("{\"position\":{" + titles(role) + "},\"cursor\":\"" + firstCursor + "\"}"));
    }

    @Test
    void otherSeniorityNullDomainAndMissingExperienceIndexHaveExplicitSemantics() throws Exception {
        long chosen = mappedTitle("SALES", "OTHER");
        long other = mappedTitle("SALES", "OTHER");
        long candidate = profile();
        UUID row = experience(candidate, null, other);
        product(candidate, row, "unindexedproduct", null, false);
        indexer.rebuild(candidate);
        assertThat(resultIds(query("\"titles\":{\"ids\":[" + chosen + "]}", "")))
                .doesNotContain(candidate);
        assertThat(resultIds(query(titles(other) + ",\"products\":{\"domains\":[\"FMCG\"]}", "")))
                .doesNotContain(candidate);
        jdbc.update("DELETE FROM \"SEARCH\".\"EXPERIENCE_INDEX\" WHERE \"EXPERIENCE_ID\"=?", row);
        var result = query("\"freeText\":[\"unindexedproduct\"]", "").path("content").get(0);
        assertThat(result.path("id").asLong()).isEqualTo(candidate);
        assertThat(match(result, "FREE_TEXT").path("evidence").path("field").asString())
                .isEqualTo("PRODUCT_NAME");
    }

    @Test
    void filterOnlyDefersExperienceLookupUntilAfterThePageAndUnlinkedAiIsFalse() throws Exception {
        var request =
                CandidateSearchV2Request.from(
                        json.readTree("{\"filters\":{\"birthYear\":{\"to\":2000}}}"));
        String sql = repository.prepare(request, properties, 2).sql();
        assertThat(sql).doesNotContain("EXPERIENCE_PRODUCTS", "array_agg", "bool_or");
        assertThat(sql.indexOf("LIMIT :limit")).isLessThan(sql.indexOf("LATERAL"));
        long candidate = profile();
        UUID row = experience(candidate, null, null);
        jdbc.update(
                "UPDATE \"CANDIDATE\".\"EXPERIENCES\" SET \"TITLE_RAW\"='unlinkedaisentinel',\"NORMALIZATION_ORIGIN\"='AI' WHERE \"ID\"=?",
                row);
        indexer.rebuild(candidate);
        var result = query("\"freeText\":[\"unlinkedaisentinel\"]", "").path("content").get(0);
        assertThat(result.path("id").asLong()).isEqualTo(candidate);
        assertThat(result.path("aiSuggested").asBoolean()).isFalse();
    }

    private void assertCursorError(HttpResponse<String> response) throws Exception {
        assertThat(response.statusCode()).isEqualTo(400);
        assertThat(json.readTree(response.body()).path("details").get(0).path("field").asString())
                .isEqualTo("cursor");
    }

    @Test
    void filterOnlyCursorWalksZeroScoreAcrossKnownAndUnknownRanks() throws Exception {
        for (int n = 0; n < 8; n++) {
            long candidate = profile();
            indexer.rebuild(candidate);
            if (n % 2 == 0)
                jdbc.update(
                        "UPDATE \"SEARCH\".\"CANDIDATE_INDEX\" SET \"BIRTH_YEAR\"=1999 WHERE \"CANDIDATE_ID\"=?",
                        candidate);
        }
        String filters = "\"birthYear\":{\"from\":1999,\"to\":1999}";
        var request =
                CandidateSearchV2Request.from(json.readTree("{\"filters\":{" + filters + "}}"));
        var expected =
                new TransactionTemplate(transactions)
                        .execute(
                                status ->
                                        repository.search(request, properties, 10000).stream()
                                                .map(hit -> hit.result().id())
                                                .toList());
        var ids = new java.util.ArrayList<Long>();
        var groups = new java.util.ArrayList<String>();
        String cursor = null;
        boolean exhausted = false;
        for (int n = 0; n <= expected.size(); n++) {
            var response =
                    post(
                            "{\"filters\":{"
                                    + filters
                                    + "},\"limit\":3,\"cursor\":"
                                    + (cursor == null ? "null" : "\"" + cursor + "\"")
                                    + "}");
            assertThat(response.statusCode()).isEqualTo(200);
            var page = json.readTree(response.body());
            ids.addAll(resultIds(page));
            for (var row : page.path("content")) {
                assertThat(row.path("score").asDouble()).isZero();
                assertThat(row.path("matches").isArray()).isTrue();
                assertThat(row.path("matches").size()).isZero();
                groups.add(row.path("group").asString());
            }
            if (!page.path("hasNext").asBoolean()) {
                assertThat(page.path("nextCursor").isNull()).isTrue();
                exhausted = true;
                break;
            }
            cursor = page.path("nextCursor").asString();
        }
        assertThat(exhausted).isTrue();
        assertThat(ids).containsExactlyElementsOf(expected).doesNotHaveDuplicates();
        assertThat(groups).contains("EXACT", "UNKNOWN");
        assertThat(groups.subList(0, groups.indexOf("UNKNOWN"))).containsOnly("EXACT");
        assertThat(groups.subList(groups.indexOf("UNKNOWN"), groups.size()))
                .containsOnly("UNKNOWN");
    }

    @Test
    void filterOnlyBestExperienceUsesEndThenStartDatesAndId() throws Exception {
        long candidate = profile();
        UUID ended = experience(candidate, null, null);
        UUID currentOld = experience(candidate, null, null);
        UUID currentUnknown = experience(candidate, null, null);
        UUID currentNew = experience(candidate, null, null);
        UUID currentTie = experience(candidate, null, null);
        jdbc.update(
                "UPDATE \"CANDIDATE\".\"EXPERIENCES\" SET \"START_DATE\"='2020-01-01',\"START_PRECISION\"='DAY',\"END_DATE\"='2025-01-01',\"END_PRECISION\"='DAY' WHERE \"ID\"=?",
                ended);
        jdbc.update(
                "UPDATE \"CANDIDATE\".\"EXPERIENCES\" SET \"START_DATE\"='2018-01-01',\"START_PRECISION\"='DAY' WHERE \"ID\"=?",
                currentOld);
        for (UUID row : List.of(currentNew, currentTie))
            jdbc.update(
                    "UPDATE \"CANDIDATE\".\"EXPERIENCES\" SET \"START_DATE\"='2022-01-01',\"START_PRECISION\"='DAY' WHERE \"ID\"=?",
                    row);
        indexer.rebuild(candidate);
        jdbc.update(
                "UPDATE \"SEARCH\".\"CANDIDATE_INDEX\" SET \"BIRTH_YEAR\"=1999 WHERE \"CANDIDATE_ID\"=?",
                candidate);
        String filters = "\"birthYear\":{\"from\":1999,\"to\":1999}";
        String expected =
                List.of(currentNew.toString(), currentTie.toString()).stream()
                        .sorted()
                        .findFirst()
                        .orElseThrow();
        assertThat(
                        result(query("", filters), candidate)
                                .path("bestExperience")
                                .path("id")
                                .asString())
                .isEqualTo(expected);
        for (UUID row : List.of(currentOld, currentUnknown, currentNew, currentTie))
            jdbc.update(
                    "UPDATE \"CANDIDATE\".\"EXPERIENCES\" SET \"END_DATE\"='2024-01-01',\"END_PRECISION\"='DAY' WHERE \"ID\"=?",
                    row);
        assertThat(
                        result(query("", filters), candidate)
                                .path("bestExperience")
                                .path("id")
                                .asString())
                .isEqualTo(ended.toString());
    }

    @Test
    void domainOnlyBestExperienceIsTheMatchingRowWithinItsGroup() throws Exception {
        long candidate = profile();
        long company = company(unique("S3b domain group"), null, "USER");
        long role = title(unique("S3b domain group role"));
        var rows = groupedExperiences(candidate, company, role);
        var sorted = rows.stream().sorted(java.util.Comparator.comparing(UUID::toString)).toList();
        product(candidate, sorted.get(0), "domainmissing", null, false);
        product(candidate, sorted.get(1), "domainmatch", "FMCG", false);
        indexer.rebuild(candidate);
        assertThat(
                        jdbc.queryForList(
                                "SELECT DISTINCT \"GROUP_ID\" FROM \"SEARCH\".\"EXPERIENCE_INDEX\" WHERE \"CANDIDATE_ID\"=?",
                                UUID.class,
                                candidate))
                .hasSize(1);
        var row = result(query("\"products\":{\"domains\":[\"FMCG\"]}", ""), candidate);
        assertThat(row.path("bestExperience").path("id").asString())
                .isEqualTo(sorted.get(1).toString());
        assertThat(match(row, "DOMAIN").path("evidence").path("experienceId").asString())
                .isEqualTo(sorted.get(1).toString());
    }

    @Test
    void batchedMatchesStayWithTheirCandidateAndKeepFreeTextInputOrder() throws Exception {
        long role = title(unique("S3b batch role"));
        long company = company(unique("S3b batch company"), null, "USER");
        var experiences = new java.util.HashMap<Long, UUID>();
        for (int n = 0; n < 3; n++) {
            long candidate = profile();
            UUID experience = experience(candidate, company, role);
            experiences.put(candidate, experience);
            product(candidate, experience, "batchorange", "FMCG", false);
            product(candidate, experience, "batchviolet", "FMCG", false);
            indexer.rebuild(candidate);
        }
        var page =
                query(
                        titles(role)
                                + ",\"companies\":{\"ids\":["
                                + company
                                + "]},\"products\":{\"text\":[\"batchorange\"],\"domains\":[\"FMCG\"]},\"freeText\":[\"batchviolet\",\"batchorange\",\"batchviolet\"]",
                        "");
        assertThat(resultIds(page))
                .containsExactlyElementsOf(
                        experiences.keySet().stream()
                                .sorted(java.util.Comparator.reverseOrder())
                                .toList());
        for (var row : page.path("content")) {
            var criteria = new java.util.ArrayList<String>();
            var values = new java.util.ArrayList<String>();
            for (var reason : row.path("matches")) {
                criteria.add(reason.path("criterion").asString());
                if (reason.path("criterion").asString().equals("FREE_TEXT"))
                    values.add(reason.path("value").asString());
                assertThat(reason.path("evidence").path("experienceId").asString())
                        .isEqualTo(experiences.get(row.path("id").asLong()).toString());
            }
            assertThat(criteria)
                    .containsExactly(
                            "TITLE",
                            "COMPANY",
                            "PRODUCT",
                            "DOMAIN",
                            "FREE_TEXT",
                            "FREE_TEXT",
                            "FREE_TEXT");
            assertThat(values).containsExactly("batchviolet", "batchorange", "batchviolet");
        }
    }

    private JsonNode result(JsonNode page, long candidate) {
        for (var row : page.path("content")) if (row.path("id").asLong() == candidate) return row;
        throw new AssertionError("Missing synthetic candidate");
    }

    private List<UUID> groupedExperiences(long candidate, long company, long role) {
        var rows =
                List.of(experience(candidate, company, role), experience(candidate, company, role));
        for (UUID row : rows) {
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
                    "UPDATE \"CANDIDATE\".\"EXPERIENCES\" SET \"DOCUMENT_ID\"=?,\"START_DATE\"='2020-01-01',\"START_PRECISION\"='DAY',\"END_DATE\"='2021-01-01',\"END_PRECISION\"='DAY' WHERE \"ID\"=?",
                    document,
                    row);
        }
        return rows;
    }

    private List<String> strings(JsonNode array) {
        var values = new java.util.ArrayList<String>();
        for (var value : array) values.add(value.asString());
        return values;
    }

    private JsonNode match(JsonNode row, String criterion) {
        for (var reason : row.path("matches")) {
            if (reason.path("criterion").asString().equals(criterion)) return reason;
        }
        throw new AssertionError("Missing match criterion " + criterion);
    }

    private UUID bestGroup(JsonNode result) {
        UUID experience = UUID.fromString(result.path("bestExperience").path("id").asString());
        var groups =
                jdbc.queryForList(
                        "SELECT \"GROUP_ID\" FROM \"SEARCH\".\"EXPERIENCE_INDEX\" WHERE \"EXPERIENCE_ID\"=?",
                        UUID.class,
                        experience);
        return groups.isEmpty() ? experience : groups.getFirst();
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

    private void rawNames(UUID row, String title, String company) {
        jdbc.update(
                "UPDATE \"CANDIDATE\".\"EXPERIENCES\" SET \"TITLE_RAW\"=?,\"COMPANY_RAW\"=? WHERE \"ID\"=?",
                title,
                company,
                row);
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
