package com.cvcompass.backend;

import com.cvcompass.backend.catalog.api.CatalogText;
import java.io.IOException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import tools.jackson.databind.ObjectMapper;

final class SearchQualityFixtures {
    static final Set<String> INDUSTRY_DOMAINS =
            Set.of(
                    "FMCG",
                    "FOOD_BEVERAGE",
                    "LOGISTICS",
                    "AGRICULTURE",
                    "MANUFACTURING",
                    "CONSTRUCTION_REAL_ESTATE");

    private SearchQualityFixtures() {}

    record Dataset(
            String taxonomyVersion,
            String domainVersion,
            String provenance,
            Catalog catalog,
            List<Profile> profiles) {}

    record Catalog(
            List<Company> companies,
            List<Title> titles,
            List<Product> products,
            List<Domain> domains) {}

    record Domain(String code, String label) {}

    record Company(
            String key, String name, String parentKey, String industryCode, List<String> aliases) {}

    record Title(
            String key,
            String name,
            List<String> aliases,
            List<String> functionCodes,
            String seniorityCode,
            String scopeCode) {}

    record Product(String key, String name, String domainCode) {}

    record Basic(String gender, String dateOfBirth) {}

    record Profile(
            String profileKey,
            String fullName,
            String email,
            String province,
            Basic basic,
            List<String> languages,
            int salaryMillionVndPerMonth,
            String summary,
            List<Experience> experiences) {}

    record Experience(
            String titleKey,
            String companyKey,
            String titleRaw,
            String companyRaw,
            List<String> products,
            String startDate,
            String endDate) {}

    record CompanyCriterion(String companyKey, boolean includeGroup) {}

    record BirthYear(int from, int to) {}

    record Criteria(
            List<String> titles,
            List<CompanyCriterion> companies,
            List<String> products,
            List<String> domains,
            List<String> provinces,
            BirthYear birthYear,
            String gender,
            List<String> languages) {
        boolean d4aSupported() {
            // Core uses only title/company (including subsidiaries) and old province names.
            // Product/domain, OR titles, group exclusion and personal filters exceed D4a.
            return titles.size() <= 1
                    && companies.size() <= 1
                    && companies.stream().allMatch(CompanyCriterion::includeGroup)
                    && (!titles.isEmpty() || !companies.isEmpty() || !provinces.isEmpty())
                    && products.isEmpty()
                    && domains.isEmpty()
                    && birthYear == null
                    && gender == null
                    && languages.isEmpty();
        }
    }

    record Question(
            String id,
            String text,
            Criteria criteria,
            Map<String, Integer> relevant,
            Map<String, String> excluded,
            List<String> crossTraps,
            String judgment) {}

    static Dataset dataset(ObjectMapper json) throws IOException {
        try (var input =
                SearchQualityFixtures.class.getResourceAsStream("/search-quality/profiles.json")) {
            if (input == null) throw new IOException("Missing synthetic profile fixture");
            return json.readValue(input, Dataset.class);
        }
    }

    static List<Question> questions(ObjectMapper json) throws IOException {
        try (var input =
                SearchQualityFixtures.class.getResourceAsStream("/search-quality/questions.json")) {
            if (input == null) throw new IOException("Missing synthetic question fixture");
            return List.of(json.readValue(input, Question[].class));
        }
    }

    static boolean titleMatches(Catalog catalog, Criteria criteria, Experience experience) {
        if (criteria.titles().isEmpty()) return true;
        var actual = title(catalog, experience);
        return actual != null
                && catalog.titles().stream()
                        .filter(t -> criteria.titles().contains(t.key()))
                        .anyMatch(
                                t ->
                                        t.key().equals(actual.key())
                                                || (t.seniorityCode().equals(actual.seniorityCode())
                                                        && t.functionCodes().stream()
                                                                .anyMatch(
                                                                        actual.functionCodes()
                                                                                ::contains)));
    }

    static Title title(Catalog catalog, Experience experience) {
        return catalog.titles().stream()
                .filter(
                        t ->
                                experience.titleKey() != null
                                        ? t.key().equals(experience.titleKey())
                                        : rawMatches(experience.titleRaw(), t.name(), t.aliases()))
                .findFirst()
                .orElse(null);
    }

    static Company company(Catalog catalog, Experience experience) {
        return catalog.companies().stream()
                .filter(
                        c ->
                                experience.companyKey() != null
                                        ? c.key().equals(experience.companyKey())
                                        : rawMatches(
                                                experience.companyRaw(), c.name(), c.aliases()))
                .findFirst()
                .orElse(null);
    }

    private static boolean rawMatches(String raw, String name, List<String> aliases) {
        if (raw == null || raw.isBlank()) return false;
        String folded = CatalogText.fold(raw);
        return folded.equals(CatalogText.fold(name))
                || aliases.stream().anyMatch(alias -> folded.equals(CatalogText.fold(alias)));
    }

    static boolean exactTitleMatches(Catalog catalog, Criteria criteria, Experience experience) {
        var actual = title(catalog, experience);
        return actual != null && criteria.titles().contains(actual.key());
    }

    static boolean companyMatches(Catalog catalog, Criteria criteria, Experience experience) {
        return criteria.companies().isEmpty()
                || criteria.companies().stream()
                        .anyMatch(
                                c -> {
                                    var actual = company(catalog, experience);
                                    String key = actual == null ? null : actual.key();
                                    while (key != null) {
                                        if (key.equals(c.companyKey())) return true;
                                        if (!c.includeGroup()) return false;
                                        String current = key;
                                        key =
                                                catalog.companies().stream()
                                                        .filter(e -> e.key().equals(current))
                                                        .findFirst()
                                                        .orElseThrow()
                                                        .parentKey();
                                    }
                                    return false;
                                });
    }

    static boolean productMatches(Criteria criteria, Experience experience) {
        return criteria.products().isEmpty()
                || criteria.products().stream().anyMatch(experience.products()::contains);
    }

    static boolean domainMatches(Catalog catalog, Criteria criteria, Experience experience) {
        var actualCompany = company(catalog, experience);
        return criteria.domains().isEmpty()
                || (actualCompany != null
                        && actualCompany.industryCode() != null
                        && INDUSTRY_DOMAINS.contains(actualCompany.industryCode())
                        && criteria.domains().contains(actualCompany.industryCode()))
                || catalog.products().stream()
                        .filter(product -> experience.products().contains(product.key()))
                        .anyMatch(
                                product ->
                                        product.domainCode() != null
                                                && criteria.domains()
                                                        .contains(product.domainCode()));
    }

    static Question question(List<Question> questions, String id) {
        return questions.stream().filter(q -> q.id().equals(id)).findFirst().orElseThrow();
    }

    // Every engine uses these same ten load orders, independent of its ranking implementation.
    static <T> List<T> permutation(List<T> values, long seed) {
        var result = new ArrayList<>(values);
        Collections.shuffle(result, new Random(seed));
        return List.copyOf(result);
    }

    static boolean filtersAllow(Criteria criteria, Profile profile) {
        if (!criteria.provinces().isEmpty()
                && profile.province() != null
                && !criteria.provinces().contains(profile.province())) return false;
        if (criteria.gender() != null
                && profile.basic().gender() != null
                && !criteria.gender().equals(profile.basic().gender())) return false;
        if (criteria.birthYear() != null && profile.basic().dateOfBirth() != null) {
            int year = LocalDate.parse(profile.basic().dateOfBirth()).getYear();
            if (year < criteria.birthYear().from() || year > criteria.birthYear().to())
                return false;
        }
        return profile.languages().isEmpty()
                || profile.languages().containsAll(criteria.languages());
    }

    static boolean positionMatches(Catalog catalog, Criteria criteria, Experience experience) {
        return titleMatches(catalog, criteria, experience)
                && companyMatches(catalog, criteria, experience)
                && productMatches(criteria, experience)
                && domainMatches(catalog, criteria, experience);
    }

    static Set<String> crossTraps(Dataset dataset, Question question) {
        var criteria = question.criteria();
        return dataset.profiles().stream()
                .filter(p -> !question.relevant().containsKey(p.profileKey()))
                .filter(p -> structuralCrossTrap(dataset.catalog(), criteria, p))
                .map(Profile::profileKey)
                .collect(java.util.stream.Collectors.toSet());
    }

    static boolean positionHasUnknownProductOrDomain(
            Catalog catalog, Criteria criteria, Experience experience) {
        // Unknown product evidence requires a real title/company anchor (plan section 7.5).
        return (!criteria.titles().isEmpty() || !criteria.companies().isEmpty())
                && experience.products().isEmpty()
                && titleMatches(catalog, criteria, experience)
                && companyMatches(catalog, criteria, experience)
                && (!criteria.products().isEmpty()
                        || (!criteria.domains().isEmpty()
                                && !domainMatches(catalog, criteria, experience)));
    }

    static boolean structuralCrossTrap(Catalog catalog, Criteria criteria, Profile profile) {
        var positions = profile.experiences();
        return filtersAllow(criteria, profile)
                && positions.stream().anyMatch(e -> titleMatches(catalog, criteria, e))
                && positions.stream().anyMatch(e -> companyMatches(catalog, criteria, e))
                && positions.stream().anyMatch(e -> productMatches(criteria, e))
                && positions.stream().anyMatch(e -> domainMatches(catalog, criteria, e))
                && positions.stream()
                        .noneMatch(
                                e ->
                                        positionMatches(catalog, criteria, e)
                                                || positionHasUnknownProductOrDomain(
                                                        catalog, criteria, e));
    }
}
