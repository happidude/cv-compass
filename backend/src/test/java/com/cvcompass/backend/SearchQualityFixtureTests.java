package com.cvcompass.backend;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.util.List;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

class SearchQualityFixtureTests {
    @Test
    void syntheticJudgmentsReferenceExistingProfilesAndRealCrossPositionTraps() throws Exception {
        var json = new ObjectMapper();
        validate(SearchQualityFixtures.dataset(json), SearchQualityFixtures.questions(json));
    }

    @Test
    void domainEvidenceInAnotherPositionCannotCompleteTheTitleCriterion() throws Exception {
        var json = new ObjectMapper();
        var dataset = SearchQualityFixtures.dataset(json);
        var criteria = SearchQualityFixtures.questions(json).get(15).criteria();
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
        var criteria = SearchQualityFixtures.questions(json).get(11).criteria();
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
                        "fd", "f", List.of("un"), "2010-01-01", "2019-12-31");
        assertThat(SearchQualityFixtures.domainMatches(dataset.catalog(), criteria, unknownDomain))
                .isFalse();
    }

    static void validate(
            SearchQualityFixtures.Dataset dataset, List<SearchQualityFixtures.Question> questions) {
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
                assertThat(titles).contains(experience.titleKey());
                assertThat(companies).contains(experience.companyKey());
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
                    .containsAll(question.crossTraps());
            assertThat(question.relevant().values())
                    .hasSizeBetween(2, 12)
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
            for (String key : question.crossTraps()) {
                assertThat(question.relevant()).doesNotContainKey(key);
                var positions = profiles.get(key).experiences();
                assertThat(
                                positions.stream()
                                        .anyMatch(
                                                e ->
                                                        SearchQualityFixtures.titleMatches(
                                                                catalog, criteria, e)))
                        .as("%s title coverage %s", question.id(), key)
                        .isTrue();
                assertThat(
                                positions.stream()
                                        .anyMatch(
                                                e ->
                                                        SearchQualityFixtures.companyMatches(
                                                                catalog, criteria, e)))
                        .as("%s company coverage %s", question.id(), key)
                        .isTrue();
                assertThat(
                                positions.stream()
                                        .anyMatch(
                                                e ->
                                                        SearchQualityFixtures.productMatches(
                                                                criteria, e)))
                        .as("%s product coverage %s", question.id(), key)
                        .isTrue();
                assertThat(
                                positions.stream()
                                        .anyMatch(
                                                e ->
                                                        SearchQualityFixtures.domainMatches(
                                                                catalog, criteria, e)))
                        .as("%s domain coverage %s", question.id(), key)
                        .isTrue();
                assertThat(
                                positions.stream()
                                        .noneMatch(
                                                e ->
                                                        SearchQualityFixtures.titleMatches(
                                                                        catalog, criteria, e)
                                                                && SearchQualityFixtures
                                                                        .companyMatches(
                                                                                catalog, criteria,
                                                                                e)
                                                                && SearchQualityFixtures
                                                                        .productMatches(criteria, e)
                                                                && SearchQualityFixtures
                                                                        .domainMatches(
                                                                                catalog, criteria,
                                                                                e)))
                        .as("%s single-position trap check %s", question.id(), key)
                        .isTrue();
            }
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
        double missingProducts =
                positions.stream().filter(e -> e.products().isEmpty()).count()
                        / (double) positions.size();
        assertThat(missingProducts).isBetween(0.35, 0.45);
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
