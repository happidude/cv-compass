package com.cvcompass.backend;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.util.List;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

class SearchQualityFixtureTests {
    @Test
    void missingProductAtMatchingTitleAndCompanyIsUnknownRatherThanACrossTrap() throws Exception {
        var json = new ObjectMapper();
        var catalog = SearchQualityFixtures.dataset(json).catalog();
        var criteria =
                SearchQualityFixtures.question(SearchQualityFixtures.questions(json), "SQ21")
                        .criteria();
        var other =
                new SearchQualityFixtures.Experience(
                        "md", "m", null, null, List.of("sp"), "2010-01-01", "2011-01-01");
        var known =
                new SearchQualityFixtures.Experience(
                        "sd", "s", null, null, List.of("sa"), "2012-01-01", "2013-01-01");
        var unknown =
                new SearchQualityFixtures.Experience(
                        "sd", "s", null, null, List.of(), "2012-01-01", "2013-01-01");
        assertThat(
                        SearchQualityFixtures.structuralCrossTrap(
                                catalog, criteria, trapProfile(List.of(other, known))))
                .isTrue();
        assertThat(
                        SearchQualityFixtures.positionHasUnknownProductOrDomain(
                                catalog, criteria, unknown))
                .isTrue();
        assertThat(
                        SearchQualityFixtures.structuralCrossTrap(
                                catalog, criteria, trapProfile(List.of(other, unknown))))
                .isFalse();
    }

    @Test
    void missingProductsAndNoMatchingIndustryMakeDomainUnknownRatherThanACrossTrap()
            throws Exception {
        var json = new ObjectMapper();
        var original = SearchQualityFixtures.dataset(json).catalog();
        var criteria =
                SearchQualityFixtures.question(SearchQualityFixtures.questions(json), "SQ36")
                        .criteria();
        for (String industry : java.util.Arrays.asList(null, "OTHER", "FMCG", "ERP")) {
            var catalog =
                    new SearchQualityFixtures.Catalog(
                            List.of(
                                    new SearchQualityFixtures.Company(
                                            "t",
                                            "Synthetic S0b Company",
                                            null,
                                            industry,
                                            List.of())),
                            original.titles(),
                            original.products(),
                            original.domains());
            var other =
                    new SearchQualityFixtures.Experience(
                            "md", "t", null, null, List.of("tp"), "2010-01-01", "2011-01-01");
            var known =
                    new SearchQualityFixtures.Experience(
                            "td", "t", null, null, List.of("ta"), "2012-01-01", "2013-01-01");
            var unknown =
                    new SearchQualityFixtures.Experience(
                            "td", "t", null, null, List.of(), "2012-01-01", "2013-01-01");
            assertThat(
                            SearchQualityFixtures.structuralCrossTrap(
                                    catalog, criteria, trapProfile(List.of(other, known))))
                    .isTrue();
            assertThat(
                            SearchQualityFixtures.positionHasUnknownProductOrDomain(
                                    catalog, criteria, unknown))
                    .isTrue();
            assertThat(
                            SearchQualityFixtures.structuralCrossTrap(
                                    catalog, criteria, trapProfile(List.of(other, unknown))))
                    .isFalse();
        }
    }

    private static SearchQualityFixtures.Profile trapProfile(
            List<SearchQualityFixtures.Experience> experiences) {
        return new SearchQualityFixtures.Profile(
                "synthetic-trap",
                "Synthetic S0b Profile",
                "synthetic@example.test",
                null,
                new SearchQualityFixtures.Basic(null, null),
                List.of(),
                100,
                "Synthetic cross-position evidence",
                experiences);
    }

    @Test
    void crossTrapsRequireKnownPositionEvidenceAndRespectKnownPersonalFilters() throws Exception {
        var json = new ObjectMapper();
        var dataset = SearchQualityFixtures.dataset(json);
        var questions = SearchQualityFixtures.questions(json);
        var criteria = SearchQualityFixtures.question(questions, "SQ26").criteria();
        var rawOnly =
                new SearchQualityFixtures.Experience(
                        null,
                        null,
                        "Chief Technology Officer",
                        "Synthetic S0b Company",
                        List.of(),
                        "2010-01-01",
                        "2011-01-01");
        assertThat(SearchQualityFixtures.titleMatches(dataset.catalog(), criteria, rawOnly))
                .isTrue();
        assertThat(SearchQualityFixtures.companyMatches(dataset.catalog(), criteria, rawOnly))
                .isFalse();
        assertThat(SearchQualityFixtures.productMatches(criteria, rawOnly)).isFalse();
        var erp = SearchQualityFixtures.question(questions, "SQ16").criteria();
        assertThat(SearchQualityFixtures.domainMatches(dataset.catalog(), erp, rawOnly)).isFalse();
        assertThat(
                        SearchQualityFixtures.crossTraps(
                                dataset, SearchQualityFixtures.question(questions, "SQ31")))
                .containsExactly("p10");
        assertThat(
                        SearchQualityFixtures.crossTraps(
                                dataset, SearchQualityFixtures.question(questions, "SQ40")))
                .containsExactly("p81");
    }

    @Test
    void rawCatalogNamesAndAliasesCountAsEvidenceForRecruitingJudgments() throws Exception {
        var json = new ObjectMapper();
        var dataset = SearchQualityFixtures.dataset(json);
        var questions = SearchQualityFixtures.questions(json);
        var criteria = SearchQualityFixtures.question(questions, "SQ21").criteria();
        var company =
                dataset.catalog().companies().stream()
                        .filter(c -> c.key().equals("s"))
                        .findFirst()
                        .orElseThrow();
        var equivalentTitle =
                dataset.catalog().titles().stream()
                        .filter(t -> t.key().equals("se"))
                        .findFirst()
                        .orElseThrow();
        for (String rawCompany : List.of(company.name(), company.aliases().getFirst())) {
            for (String rawTitle :
                    List.of(equivalentTitle.name(), equivalentTitle.aliases().getFirst())) {
                var raw =
                        new SearchQualityFixtures.Experience(
                                null,
                                null,
                                "  " + rawTitle.toUpperCase(java.util.Locale.ROOT) + "  ",
                                com.cvcompass.backend.catalog.api.CatalogText.fold(rawCompany),
                                List.of("sp"),
                                "2010-01-01",
                                "2011-01-01");
                assertThat(SearchQualityFixtures.positionMatches(dataset.catalog(), criteria, raw))
                        .isTrue();
            }
        }
        var unknown =
                new SearchQualityFixtures.Experience(
                        null,
                        null,
                        "Synthetic S0b Unrecognized Role",
                        "Synthetic S0b Unrecognized Organization",
                        List.of("sp"),
                        "2010-01-01",
                        "2011-01-01");
        assertThat(SearchQualityFixtures.titleMatches(dataset.catalog(), criteria, unknown))
                .isFalse();
        assertThat(SearchQualityFixtures.companyMatches(dataset.catalog(), criteria, unknown))
                .isFalse();
    }

    @Test
    void allMatchingAndUnknownProductProfilesHaveALabelOrReasonedExclusion() throws Exception {
        var json = new ObjectMapper();
        validateJudgments(
                SearchQualityFixtures.dataset(json), SearchQualityFixtures.questions(json));
    }

    static void validateJudgments(
            SearchQualityFixtures.Dataset dataset, List<SearchQualityFixtures.Question> questions) {
        for (var question : questions) {
            var criteria = question.criteria();
            assertThat(question.excluded()).as(question.id()).isNotNull();
            assertThat(question.relevant().values()).as(question.id()).contains(2);
            assertThat(question.excluded().keySet())
                    .as(question.id())
                    .doesNotContainAnyElementsOf(question.relevant().keySet());
            for (var entry : question.excluded().entrySet()) {
                assertThat(entry.getValue() != null && !entry.getValue().isBlank())
                        .as("%s exclusion reason %s", question.id(), entry.getKey())
                        .isTrue();
            }
            for (var profile : dataset.profiles()) {
                String key = profile.profileKey();
                if (question.relevant().containsKey(key)) {
                    assertThat(
                                    SearchQualityFixtures.structuralCrossTrap(
                                            dataset.catalog(), criteria, profile))
                            .as(
                                    "%s relevant profile is not a structural trap %s",
                                    question.id(), key)
                            .isFalse();
                    assertThat(SearchQualityFixtures.filtersAllow(criteria, profile))
                            .as("%s known personal filters %s", question.id(), key)
                            .isTrue();
                    if (!criteria.provinces().isEmpty() && profile.province() == null) {
                        assertThat(question.relevant().get(key))
                                .as("%s unknown province %s", question.id(), key)
                                .isEqualTo(1);
                    }
                    if (!criteria.domains().isEmpty()) {
                        var matchingPositions =
                                profile.experiences().stream()
                                        .filter(
                                                e ->
                                                        SearchQualityFixtures.positionMatches(
                                                                dataset.catalog(), criteria, e))
                                        .toList();
                        boolean onlyIndustryWithDifferentProducts =
                                !matchingPositions.isEmpty()
                                        && matchingPositions.stream()
                                                .allMatch(
                                                        e ->
                                                                !e.products().isEmpty()
                                                                        && dataset
                                                                                .catalog()
                                                                                .products()
                                                                                .stream()
                                                                                .filter(
                                                                                        p ->
                                                                                                e.products()
                                                                                                        .contains(
                                                                                                                p
                                                                                                                        .key()))
                                                                                .allMatch(
                                                                                        p ->
                                                                                                p
                                                                                                                        .domainCode()
                                                                                                                != null
                                                                                                        && !criteria.domains()
                                                                                                                .contains(
                                                                                                                        p
                                                                                                                                .domainCode())));
                        if (onlyIndustryWithDifferentProducts) {
                            assertThat(question.relevant().get(key))
                                    .as(
                                            "%s industry with different product domain %s",
                                            question.id(), key)
                                    .isEqualTo(1);
                        }
                    }
                    if (criteria.titles().contains("md")
                            && profile.experiences().stream()
                                    .map(e -> SearchQualityFixtures.title(dataset.catalog(), e))
                                    .anyMatch(t -> t != null && t.key().equals("mx"))
                            && profile.experiences().stream()
                                    .noneMatch(
                                            e ->
                                                    SearchQualityFixtures.exactTitleMatches(
                                                            dataset.catalog(), criteria, e))) {
                        assertThat(question.relevant().get(key))
                                .as("%s marketing director for head role %s", question.id(), key)
                                .isEqualTo(1);
                    }
                }
                if (SearchQualityFixtures.filtersAllow(criteria, profile)
                        && profile.experiences().stream()
                                .anyMatch(
                                        e ->
                                                SearchQualityFixtures.positionMatches(
                                                        dataset.catalog(), criteria, e))) {
                    assertThat(
                                    question.relevant().containsKey(key)
                                            || question.excluded().containsKey(key))
                            .as("%s complete recruiting labels %s", question.id(), key)
                            .isTrue();
                }
                if (SearchQualityFixtures.filtersAllow(criteria, profile)
                        && profile.experiences().stream()
                                .anyMatch(
                                        e ->
                                                SearchQualityFixtures
                                                        .positionHasUnknownProductOrDomain(
                                                                dataset.catalog(), criteria, e))
                        && profile.experiences().stream()
                                .noneMatch(
                                        e ->
                                                SearchQualityFixtures.positionMatches(
                                                        dataset.catalog(), criteria, e))) {
                    assertThat(
                                    Integer.valueOf(1).equals(question.relevant().get(key))
                                            || question.excluded().containsKey(key))
                            .as("%s complete unknown product/domain labels %s", question.id(), key)
                            .isTrue();
                }
            }
        }
    }

    @Test
    void seededPermutationsAreRepeatableAndPreserveEveryProfile() throws Exception {
        var profiles = SearchQualityFixtures.dataset(new ObjectMapper()).profiles();
        for (int seed = 1; seed <= 10; seed++) {
            var first = SearchQualityFixtures.permutation(profiles, seed);
            var second = SearchQualityFixtures.permutation(profiles, seed);
            assertThat(first.stream().map(SearchQualityFixtures.Profile::profileKey).toList())
                    .isEqualTo(
                            second.stream().map(SearchQualityFixtures.Profile::profileKey).toList())
                    .containsExactlyInAnyOrderElementsOf(
                            profiles.stream()
                                    .map(SearchQualityFixtures.Profile::profileKey)
                                    .toList());
        }
        assertThat(
                        SearchQualityFixtures.permutation(profiles, 1).stream()
                                .map(SearchQualityFixtures.Profile::profileKey)
                                .toList())
                .isNotEqualTo(
                        SearchQualityFixtures.permutation(profiles, 2).stream()
                                .map(SearchQualityFixtures.Profile::profileKey)
                                .toList());
    }

    @Test
    void industryEvidenceMakesTheReviewedPositionsRelevantRatherThanCrossTraps() throws Exception {
        var json = new ObjectMapper();
        var dataset = SearchQualityFixtures.dataset(json);
        var questions = SearchQualityFixtures.questions(json);
        for (var entry :
                java.util.Map.of(
                                "SQ12", List.of("p21", "p42"),
                                "SQ14", List.of("p36", "p41", "p42", "p84"),
                                "SQ34", List.of("p41"),
                                "SQ40", List.of("p84"))
                        .entrySet()) {
            var question = SearchQualityFixtures.question(questions, entry.getKey());
            for (String key : entry.getValue()) {
                var profile =
                        dataset.profiles().stream()
                                .filter(p -> p.profileKey().equals(key))
                                .findFirst()
                                .orElseThrow();
                assertThat(
                                profile.experiences().stream()
                                        .anyMatch(
                                                e ->
                                                        SearchQualityFixtures.positionMatches(
                                                                dataset.catalog(),
                                                                question.criteria(),
                                                                e)))
                        .as("%s industry evidence %s", question.id(), key)
                        .isTrue();
                assertThat(question.relevant()).containsEntry(key, 1);
                assertThat(question.crossTraps()).doesNotContain(key);
            }
        }
        assertThat(SearchQualityFixtures.question(questions, "SQ12").crossTraps()).contains("p22");
        assertThat(SearchQualityFixtures.question(questions, "SQ14").crossTraps()).contains("p32");
        assertThat(SearchQualityFixtures.question(questions, "SQ34").crossTraps()).contains("p32");
        assertThat(SearchQualityFixtures.question(questions, "SQ40").crossTraps()).contains("p81");
    }

    @Test
    void directCompanyCriteriaPreserveStrongRecruitingLabelsAndNegativeSummariesAreExcluded()
            throws Exception {
        var questions = SearchQualityFixtures.questions(new ObjectMapper());
        for (var entry :
                java.util.Map.of(
                                "SQ21", "p02", "SQ22", "p14", "SQ24", "p34", "SQ25", "p44", "SQ26",
                                "p52", "SQ27", "p60", "SQ28", "p66", "SQ30", "p79")
                        .entrySet()) {
            assertThat(SearchQualityFixtures.question(questions, entry.getKey()).relevant())
                    .containsEntry(entry.getValue(), 2);
        }
        var exclusions =
                java.util.Map.of(
                        "SQ22",
                        List.of("p16"),
                        "SQ13",
                        List.of("p26"),
                        "SQ23",
                        List.of("p26"),
                        "SQ15",
                        List.of("p46"),
                        "SQ25",
                        List.of("p46"),
                        "SQ16",
                        List.of("p54"),
                        "SQ26",
                        List.of("p54"),
                        "SQ24",
                        List.of("p36"),
                        "SQ11",
                        List.of("p07"),
                        "SQ21",
                        List.of("p07"));
        for (var entry : exclusions.entrySet()) {
            var question = SearchQualityFixtures.question(questions, entry.getKey());
            for (String key : entry.getValue()) {
                assertThat(question.relevant()).doesNotContainKey(key);
                assertThat(question.excluded()).containsKey(key);
            }
        }
    }

    @Test
    void judgmentsIncludeCredibleCallsAcrossSeniorityAndDoNotEncodeMatchGroups() throws Exception {
        var json = new ObjectMapper();
        var dataset = SearchQualityFixtures.dataset(json);
        var questions = SearchQualityFixtures.questions(json);
        for (var entry :
                java.util.Map.of(
                                "SQ07", "p12", "SQ08", "p19", "SQ09", "p29", "SQ10", "p39", "SQ17",
                                "p62", "SQ18", "p68")
                        .entrySet()) {
            var question = SearchQualityFixtures.question(questions, entry.getKey());
            var profile =
                    dataset.profiles().stream()
                            .filter(p -> p.profileKey().equals(entry.getValue()))
                            .findFirst()
                            .orElseThrow();
            assertThat(question.relevant()).containsEntry(entry.getValue(), 1);
            assertThat(
                            profile.experiences().stream()
                                    .noneMatch(
                                            e ->
                                                    SearchQualityFixtures.titleMatches(
                                                            dataset.catalog(),
                                                            question.criteria(),
                                                            e)))
                    .isTrue();
        }
        assertThat(SearchQualityFixtures.question(questions, "SQ04").relevant())
                .containsEntry("p39", 1);
        assertThat(SearchQualityFixtures.question(questions, "SQ20").relevant())
                .containsEntry("p52", 2);
        assertThat(SearchQualityFixtures.question(questions, "SQ11").relevant())
                .containsEntry("p02", 2);
        assertThat(SearchQualityFixtures.question(questions, "SQ11").relevant())
                .containsEntry("p03", 1);
        assertThat(SearchQualityFixtures.question(questions, "SQ15").relevant())
                .containsEntry("p45", 2);
    }

    @Test
    void industryFallbackUsesOnlyIdenticalCodesAndProductsStillMatchOtherDomains() {
        for (String code :
                List.of(
                        "FMCG",
                        "FOOD_BEVERAGE",
                        "LOGISTICS",
                        "AGRICULTURE",
                        "MANUFACTURING",
                        "CONSTRUCTION_REAL_ESTATE",
                        "OTHER",
                        "ERP",
                        "PHARMA_MEDICAL")) {
            var catalog =
                    new SearchQualityFixtures.Catalog(
                            List.of(
                                    new SearchQualityFixtures.Company(
                                            "c", "Synthetic S0b Company", null, code, List.of())),
                            List.of(),
                            List.of(
                                    new SearchQualityFixtures.Product(
                                            "p", "Synthetic S0b Product", code)),
                            List.of());
            var criteria =
                    new SearchQualityFixtures.Criteria(
                            List.of(),
                            List.of(),
                            List.of(),
                            List.of(code),
                            List.of(),
                            null,
                            null,
                            List.of());
            var empty =
                    new SearchQualityFixtures.Experience(
                            null, "c", null, null, List.of(), "2010-01-01", "2011-01-01");
            assertThat(SearchQualityFixtures.domainMatches(catalog, criteria, empty))
                    .as(code)
                    .isEqualTo(SearchQualityFixtures.INDUSTRY_DOMAINS.contains(code));
            var product =
                    new SearchQualityFixtures.Experience(
                            null, null, null, null, List.of("p"), "2010-01-01", "2011-01-01");
            assertThat(SearchQualityFixtures.domainMatches(catalog, criteria, product)).isTrue();
        }
    }

    @Test
    void syntheticJudgmentsReferenceExistingProfilesAndRealCrossPositionTraps() throws Exception {
        var json = new ObjectMapper();
        validate(SearchQualityFixtures.dataset(json), SearchQualityFixtures.questions(json));
    }

    @Test
    void domainEvidenceInAnotherPositionCannotCompleteTheTitleCriterion() throws Exception {
        var json = new ObjectMapper();
        var dataset = SearchQualityFixtures.dataset(json);
        var criteria =
                SearchQualityFixtures.question(SearchQualityFixtures.questions(json), "SQ16")
                        .criteria();
        var positions =
                dataset.profiles().stream()
                        .filter(profile -> profile.profileKey().equals("p64"))
                        .findFirst()
                        .orElseThrow()
                        .experiences();
        assertThat(
                        positions.stream()
                                .anyMatch(
                                        e ->
                                                SearchQualityFixtures.titleMatches(
                                                        dataset.catalog(), criteria, e)))
                .isTrue();
        assertThat(
                        positions.stream()
                                .anyMatch(
                                        e ->
                                                SearchQualityFixtures.domainMatches(
                                                        dataset.catalog(), criteria, e)))
                .isTrue();
        assertThat(
                        positions.stream()
                                .noneMatch(
                                        e ->
                                                SearchQualityFixtures.titleMatches(
                                                                dataset.catalog(), criteria, e)
                                                        && SearchQualityFixtures.domainMatches(
                                                                dataset.catalog(), criteria, e)))
                .isTrue();
    }

    @Test
    void absentCompanyAndProductCriteriaDoNotCreateAnArtificialCrossTrap() throws Exception {
        var json = new ObjectMapper();
        var dataset = SearchQualityFixtures.dataset(json);
        var criteria =
                SearchQualityFixtures.question(SearchQualityFixtures.questions(json), "SQ12")
                        .criteria();
        var positions =
                dataset.profiles().stream()
                        .filter(profile -> profile.profileKey().equals("p20"))
                        .findFirst()
                        .orElseThrow()
                        .experiences();
        assertThat(
                        positions.stream()
                                .anyMatch(
                                        e ->
                                                SearchQualityFixtures.titleMatches(
                                                                dataset.catalog(), criteria, e)
                                                        && SearchQualityFixtures.companyMatches(
                                                                dataset.catalog(), criteria, e)
                                                        && SearchQualityFixtures.productMatches(
                                                                criteria, e)
                                                        && SearchQualityFixtures.domainMatches(
                                                                dataset.catalog(), criteria, e)))
                .isTrue();
        var unknownDomain =
                new SearchQualityFixtures.Experience(
                        "fd", "t", null, null, List.of("un"), "2010-01-01", "2019-12-31");
        assertThat(SearchQualityFixtures.domainMatches(dataset.catalog(), criteria, unknownDomain))
                .isFalse();
    }

    static void validate(
            SearchQualityFixtures.Dataset dataset, List<SearchQualityFixtures.Question> questions) {
        validateJudgments(dataset, questions);
        assertThat(dataset.taxonomyVersion()).isEqualTo("cv-taxonomy/0");
        assertThat(dataset.profiles().size()).isBetween(80, 90);
        assertThat(questions.size()).isBetween(36, 40);
        assertThat(questions)
                .extracting(SearchQualityFixtures.Question::id)
                .doesNotHaveDuplicates();
        var profiles =
                dataset.profiles().stream()
                        .collect(
                                Collectors.toMap(
                                        SearchQualityFixtures.Profile::profileKey,
                                        profile -> profile));
        var catalog = dataset.catalog();
        var companies =
                catalog.companies().stream()
                        .map(SearchQualityFixtures.Company::key)
                        .collect(Collectors.toSet());
        var titles =
                catalog.titles().stream()
                        .map(SearchQualityFixtures.Title::key)
                        .collect(Collectors.toSet());
        var products =
                catalog.products().stream()
                        .map(SearchQualityFixtures.Product::key)
                        .collect(Collectors.toSet());
        var domains =
                catalog.domains().stream()
                        .map(SearchQualityFixtures.Domain::code)
                        .collect(Collectors.toSet());
        for (var product : catalog.products()) {
            if (product.domainCode() != null) assertThat(domains).contains(product.domainCode());
        }
        for (var company : catalog.companies()) {
            if (company.parentKey() != null) assertThat(companies).contains(company.parentKey());
        }
        for (var profile : dataset.profiles()) {
            assertThat(profile.email()).endsWith("@example.test");
            assertThat(profile.salaryMillionVndPerMonth()).isBetween(50, 200);
            assertThat(profile.experiences().size()).isBetween(2, 4);
            LocalDate previousEnd = null;
            for (var experience : profile.experiences()) {
                if (experience.titleKey() == null) {
                    assertThat(experience.titleRaw() != null && !experience.titleRaw().isBlank())
                            .isTrue();
                } else {
                    assertThat(titles).contains(experience.titleKey());
                }
                if (experience.companyKey() == null) {
                    assertThat(
                                    experience.companyRaw() != null
                                            && !experience.companyRaw().isBlank())
                            .isTrue();
                } else {
                    assertThat(companies).contains(experience.companyKey());
                }
                assertThat(products).containsAll(experience.products());
                LocalDate start = LocalDate.parse(experience.startDate());
                LocalDate end = LocalDate.parse(experience.endDate());
                assertThat(start).isBeforeOrEqualTo(end);
                if (previousEnd != null) assertThat(start).isAfter(previousEnd);
                previousEnd = end;
            }
        }
        for (var question : questions) {
            var criteria = question.criteria();
            assertThat(question.id()).matches("SQ[0-9]{2}");
            // Assertions use IDs only, so a failure never prints the sentence or profile contents.
            assertThat(question.text() != null && !question.text().isBlank())
                    .as(question.id())
                    .isTrue();
            assertThat(titles).containsAll(criteria.titles());
            assertThat(products).containsAll(criteria.products());
            assertThat(domains).containsAll(criteria.domains());
            assertThat(criteria.companies()).allMatch(c -> companies.contains(c.companyKey()));
            assertThat(profiles.keySet())
                    .containsAll(question.relevant().keySet())
                    .containsAll(question.excluded().keySet())
                    .containsAll(question.crossTraps());
            assertThat(question.relevant().values())
                    .hasSizeBetween(2, dataset.profiles().size())
                    .allMatch(rel -> rel == 1 || rel == 2);
            assertThat(question.crossTraps()).doesNotHaveDuplicates();
            int positionCriteria =
                    (criteria.titles().isEmpty() ? 0 : 1)
                            + (criteria.companies().isEmpty() ? 0 : 1)
                            + (criteria.products().isEmpty() ? 0 : 1)
                            + (criteria.domains().isEmpty() ? 0 : 1);
            if (positionCriteria >= 2) {
                assertThat(question.crossTraps()).as(question.id()).isNotEmpty();
            } else {
                assertThat(question.crossTraps()).as(question.id()).isEmpty();
            }
            assertThat(question.crossTraps())
                    .as("%s complete cross-position trap set", question.id())
                    .containsExactlyInAnyOrderElementsOf(
                            SearchQualityFixtures.crossTraps(dataset, question));
        }
        assertThat(questions.stream().filter(q -> q.criteria().d4aSupported()).count())
                .isBetween(1L, (long) questions.size() - 1);
        assertThat(
                        dataset.profiles().stream()
                                .map(SearchQualityFixtures.Profile::summary)
                                .distinct()
                                .count())
                .isEqualTo(dataset.profiles().size());
        var positions =
                dataset.profiles().stream()
                        .flatMap(profile -> profile.experiences().stream())
                        .toList();
        var targetTitles =
                questions.stream()
                        .filter(
                                q ->
                                        !q.criteria().products().isEmpty()
                                                || !q.criteria().domains().isEmpty())
                        .flatMap(q -> q.criteria().titles().stream())
                        .collect(Collectors.toSet());
        var targets =
                positions.stream()
                        .filter(
                                e -> {
                                    var title = SearchQualityFixtures.title(catalog, e);
                                    return title != null && targetTitles.contains(title.key());
                                })
                        .toList();
        double missingProducts =
                targets.stream().filter(e -> e.products().isEmpty()).count()
                        / (double) targets.size();
        assertThat(missingProducts).isBetween(0.35, 0.45);
        var relevantTargets =
                dataset.profiles().stream()
                        .flatMap(
                                p ->
                                        p.experiences().stream()
                                                .filter(
                                                        e ->
                                                                questions.stream()
                                                                        .anyMatch(
                                                                                q ->
                                                                                        q.relevant()
                                                                                                        .containsKey(
                                                                                                                p
                                                                                                                        .profileKey())
                                                                                                && SearchQualityFixtures
                                                                                                        .exactTitleMatches(
                                                                                                                catalog,
                                                                                                                q
                                                                                                                        .criteria(),
                                                                                                                e)
                                                                                                && SearchQualityFixtures
                                                                                                        .companyMatches(
                                                                                                                catalog,
                                                                                                                q
                                                                                                                        .criteria(),
                                                                                                                e))))
                        .toList();
        double missingLinks =
                relevantTargets.stream()
                                .filter(e -> e.titleKey() == null || e.companyKey() == null)
                                .count()
                        / (double) relevantTargets.size();
        assertThat(missingLinks).isBetween(0.10, 0.15);
        assertThat(relevantTargets.stream().anyMatch(e -> e.titleKey() == null)).isTrue();
        assertThat(relevantTargets.stream().anyMatch(e -> e.companyKey() == null)).isTrue();
        assertThat(
                        dataset.profiles().stream()
                                .filter(
                                        p ->
                                                p.experiences().stream()
                                                        .anyMatch(
                                                                e ->
                                                                        (e.titleKey() == null
                                                                                        || e
                                                                                                        .companyKey()
                                                                                                == null)
                                                                                && relevantTargets
                                                                                        .contains(
                                                                                                e)))
                                .count())
                .isBetween(6L, 8L);
        assertThat(
                        questions.stream()
                                .filter(q -> q.criteria().d4aSupported())
                                .anyMatch(
                                        q ->
                                                dataset.profiles().stream()
                                                        .anyMatch(
                                                                p ->
                                                                        q.relevant()
                                                                                        .containsKey(
                                                                                                p
                                                                                                        .profileKey())
                                                                                && p
                                                                                        .experiences()
                                                                                        .stream()
                                                                                        .anyMatch(
                                                                                                e ->
                                                                                                        (e
                                                                                                                                        .titleKey()
                                                                                                                                == null
                                                                                                                        || e
                                                                                                                                        .companyKey()
                                                                                                                                == null)
                                                                                                                && SearchQualityFixtures
                                                                                                                        .exactTitleMatches(
                                                                                                                                catalog,
                                                                                                                                q
                                                                                                                                        .criteria(),
                                                                                                                                e)
                                                                                                                && SearchQualityFixtures
                                                                                                                        .companyMatches(
                                                                                                                                catalog,
                                                                                                                                q
                                                                                                                                        .criteria(),
                                                                                                                                e)))))
                .isTrue();
        assertThat(dataset.profiles().stream().filter(p -> p.province() == null).count())
                .isBetween(5L, 8L);
        assertThat(dataset.profiles().stream().anyMatch(p -> p.basic().dateOfBirth() == null))
                .isTrue();
        assertThat(dataset.profiles().stream().anyMatch(p -> p.basic().gender() == null)).isTrue();
        assertThat(dataset.profiles().stream().anyMatch(p -> p.languages().isEmpty())).isTrue();
        assertThat(questions.stream().filter(q -> q.criteria().titles().size() > 1).count())
                .isGreaterThanOrEqualTo(3);
        assertThat(
                        questions.stream()
                                .filter(
                                        q ->
                                                q.criteria().companies().stream()
                                                        .anyMatch(c -> !c.includeGroup()))
                                .count())
                .isGreaterThanOrEqualTo(2);
        assertThat(
                        questions.stream()
                                .filter(
                                        q ->
                                                !q.criteria().titles().isEmpty()
                                                        && q.criteria().companies().isEmpty()
                                                        && q.criteria().products().isEmpty()
                                                        && q.criteria().domains().isEmpty()
                                                        && !q.criteria().provinces().isEmpty())
                                .count())
                .isGreaterThanOrEqualTo(4);
    }
}
