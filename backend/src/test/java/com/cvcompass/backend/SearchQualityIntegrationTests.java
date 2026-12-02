package com.cvcompass.backend;

import static org.assertj.core.api.Assertions.assertThat;

import com.cvcompass.backend.catalog.api.CatalogText;
import com.cvcompass.backend.search.service.SearchIndexer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"cv.candidate.publication.enabled=false", "cv.search.nightly-cron=-"})
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class SearchQualityIntegrationTests extends CandidateSearchTestSupport {
    private static final IsolatedPostgresSchema DATABASE = new IsolatedPostgresSchema();
    @Autowired SearchIndexer indexer;

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) throws Exception {
        DATABASE.configure(registry);
    }

    @AfterAll
    static void cleanup() throws Exception {
        new org.springframework.test.context.TestContextManager(SearchQualityIntegrationTests.class)
                .getTestContext()
                .markApplicationContextDirty(DirtiesContext.HierarchyMode.EXHAUSTIVE);
        DATABASE.close();
    }

    @Test
    void measureD4aAgainstIndependentSyntheticJudgments() throws Exception {
        var dataset = SearchQualityFixtures.dataset(json);
        var questions = SearchQualityFixtures.questions(json);
        SearchQualityFixtureTests.validate(dataset, questions);
        var companyIds = loadCompanies(dataset.catalog().companies());
        var titleIds = loadTitles(dataset.catalog().titles());
        var products =
                dataset.catalog().products().stream()
                        .collect(
                                Collectors.toMap(
                                        SearchQualityFixtures.Product::key, Function.identity()));
        var titles =
                dataset.catalog().titles().stream()
                        .collect(
                                Collectors.toMap(
                                        SearchQualityFixtures.Title::key, Function.identity()));
        var companies =
                dataset.catalog().companies().stream()
                        .collect(
                                Collectors.toMap(
                                        SearchQualityFixtures.Company::key, Function.identity()));
        Map<Long, String> profileKeys = new HashMap<>();
        for (var profile : dataset.profiles()) {
            long id =
                    jdbc.queryForObject(
                            "INSERT INTO \"CANDIDATE\".\"CANDIDATES\" DEFAULT VALUES RETURNING \"ID\"",
                            Long.class);
            profileKeys.put(id, profile.profileKey());
            jdbc.update(
                    """
                    INSERT INTO "CANDIDATE"."PROFILES"
                      ("CANDIDATE_ID","FULL_NAME","EMAIL","LOCATION","LOCATION_PROVINCE",
                       "SUMMARY","BASIC","BASIC_STATE","BASIC_ORIGIN")
                    VALUES (?,?,?,?,?,?,?::jsonb,'CONFIRMED','USER')
                    """,
                    id,
                    profile.fullName(),
                    profile.email(),
                    profile.province(),
                    profile.province(),
                    profile.summary(),
                    json.writeValueAsString(profile.basic()));
            int position = 0;
            for (var experience : profile.experiences()) {
                UUID experienceId =
                        UUID.nameUUIDFromBytes(
                                (profile.profileKey() + ":" + position++)
                                        .getBytes(StandardCharsets.UTF_8));
                String company = companies.get(experience.companyKey()).name();
                var title = titles.get(experience.titleKey());
                // Store raw English aliases on some rows while retaining the catalog link.
                String rawTitle =
                        title.aliases().isEmpty() ? title.name() : title.aliases().getFirst();
                String data =
                        json.writeValueAsString(
                                Map.of(
                                        "company",
                                        Map.of("raw", company),
                                        "title",
                                        Map.of("raw", rawTitle)));
                jdbc.update(
                        """
                        INSERT INTO "CANDIDATE"."EXPERIENCES"
                          ("ID","CANDIDATE_ID","COMPANY_RAW","COMPANY_NORMALIZED","TITLE_RAW",
                           "COMPANY_ID","TITLE_ID","FUNCTION_CODES","SENIORITY_CODE",
                           "INDUSTRY_CODES","SCOPE_CODE","NORMALIZATION_ORIGIN","DATA","STATE","ORIGIN",
                           "START_DATE","START_PRECISION","END_DATE","END_PRECISION")
                        VALUES (?,?,?,?,?,?,?,?::jsonb,?,?::jsonb,?,'USER',?::jsonb,'CONFIRMED','USER',?,'DAY',?,'DAY')
                        """,
                        experienceId,
                        id,
                        company,
                        company,
                        rawTitle,
                        companyIds.get(experience.companyKey()),
                        titleIds.get(experience.titleKey()),
                        json.writeValueAsString(title.functionCodes()),
                        title.seniorityCode(),
                        json.writeValueAsString(
                                List.of(companies.get(experience.companyKey()).industryCode())),
                        title.scopeCode(),
                        data,
                        LocalDate.parse(experience.startDate()),
                        LocalDate.parse(experience.endDate()));
                for (String productKey : experience.products()) {
                    var product = products.get(productKey);
                    jdbc.update(
                            """
                            INSERT INTO "CANDIDATE"."EXPERIENCE_PRODUCTS"
                              ("CANDIDATE_ID","EXPERIENCE_ID","NAME_RAW","NAME_FOLDED",
                               "DOMAIN_CODE","STATE","ORIGIN")
                            VALUES (?,?,?,?,?,'CONFIRMED','USER')
                            """,
                            id,
                            experienceId,
                            product.name(),
                            CatalogText.fold(product.name()),
                            product.domainCode());
                }
            }
            for (String language : profile.languages()) {
                jdbc.update(
                        """
                        INSERT INTO "CANDIDATE"."LANGUAGES"
                          ("CANDIDATE_ID","LANGUAGE_RAW","LANGUAGE_FOLDED","LANGUAGE_CODE","STATE","ORIGIN")
                        VALUES (?,?,?,?,'CONFIRMED','USER')
                        """,
                        id,
                        language,
                        CatalogText.fold(language),
                        language);
            }
            indexer.rebuild(id);
        }
        login();
        SearchEngineUnderTest engine =
                question -> {
                    String query =
                            SearchQualityD4aQuery.from(
                                    dataset.catalog(), companyIds, question.criteria());
                    if (query.isEmpty()) return List.of();
                    var ranked = new ArrayList<String>();
                    for (Long id : resultIds(search(query))) {
                        String key = profileKeys.get(id);
                        if (key == null)
                            throw new IllegalStateException("Result outside synthetic fixture");
                        ranked.add(key);
                    }
                    return ranked;
                };
        var all = new ArrayList<SearchQualityMetrics.Scores>();
        var core = new ArrayList<SearchQualityMetrics.Scores>();
        var csv = new ArrayList<String>();
        csv.add("id,p10,ndcg10,recall30,crossMatches");
        for (var question : questions) {
            var scores =
                    SearchQualityMetrics.measure(
                            engine.search(question), question.relevant(), question.crossTraps());
            assertThat(scores.p10()).as(question.id()).isBetween(0.0, 1.0);
            assertThat(scores.ndcg10()).as(question.id()).isBetween(0.0, 1.0);
            assertThat(scores.recall30()).as(question.id()).isBetween(0.0, 1.0);
            all.add(scores);
            if (question.criteria().d4aSupported()) core.add(scores);
            csv.add(
                    String.format(
                            Locale.ROOT,
                            "%s,%.9f,%.9f,%.9f,%d",
                            question.id(),
                            scores.p10(),
                            scores.ndcg10(),
                            scores.recall30(),
                            scores.crossMatches()));
        }
        assertThat(all).hasSize(questions.size());
        Path report = Path.of("build/reports/search-quality/d4a.csv");
        Files.createDirectories(report.getParent());
        Files.write(report, csv, StandardCharsets.UTF_8);
        report("core", core);
        report("all", all);
    }

    private Map<String, Long> loadCompanies(List<SearchQualityFixtures.Company> companies) {
        var ids = new HashMap<String, Long>();
        // Parents precede children in the fixture; FK constraints enforce that ordering.
        for (var company : companies) {
            long id =
                    jdbc.queryForObject(
                            """
                    INSERT INTO "CATALOG"."ENTRIES"
                      ("KIND","NAME","NAME_FOLDED","PARENT_ID","INDUSTRY_CODE","ORIGIN")
                    VALUES ('COMPANY',?,?,?,?,'USER') RETURNING "ID"
                    """,
                            Long.class,
                            company.name(),
                            CatalogText.fold(company.name()),
                            company.parentKey() == null ? null : ids.get(company.parentKey()),
                            company.industryCode());
            ids.put(company.key(), id);
            alias("COMPANY", company.name(), id, "DONE");
            for (String name : company.aliases()) alias("COMPANY", name, id, "DONE");
        }
        return ids;
    }

    private Map<String, Long> loadTitles(List<SearchQualityFixtures.Title> titles) {
        var ids = new HashMap<String, Long>();
        for (var title : titles) {
            long id =
                    jdbc.queryForObject(
                            """
                    INSERT INTO "CATALOG"."ENTRIES"
                      ("KIND","NAME","NAME_FOLDED","FUNCTION_CODES","SENIORITY_CODE","SCOPE_CODE","ORIGIN")
                    VALUES ('TITLE',?,?,?::text[],?,?,'USER') RETURNING "ID"
                    """,
                            Long.class,
                            title.name(),
                            CatalogText.fold(title.name()),
                            title.functionCodes().toArray(String[]::new),
                            title.seniorityCode(),
                            title.scopeCode());
            ids.put(title.key(), id);
            alias("TITLE", title.name(), id, "DONE");
            for (String name : title.aliases()) alias("TITLE", name, id, "DONE");
        }
        return ids;
    }

    private void report(String subset, List<SearchQualityMetrics.Scores> scores) {
        System.out.printf(
                Locale.ROOT,
                "SEARCH_QUALITY engine=d4a subset=%s questions=%d p10=%.6f ndcg10=%.6f recall30=%.6f cross=%d%n",
                subset,
                scores.size(),
                scores.stream()
                        .mapToDouble(SearchQualityMetrics.Scores::p10)
                        .average()
                        .orElseThrow(),
                scores.stream()
                        .mapToDouble(SearchQualityMetrics.Scores::ndcg10)
                        .average()
                        .orElseThrow(),
                scores.stream()
                        .mapToDouble(SearchQualityMetrics.Scores::recall30)
                        .average()
                        .orElseThrow(),
                scores.stream().mapToInt(SearchQualityMetrics.Scores::crossMatches).sum());
    }
}
