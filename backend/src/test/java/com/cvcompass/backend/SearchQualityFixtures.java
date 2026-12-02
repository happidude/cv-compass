package com.cvcompass.backend;

import java.io.IOException;
import java.util.List;
import java.util.Map;
import tools.jackson.databind.ObjectMapper;

final class SearchQualityFixtures {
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
        var actual =
                catalog.titles().stream()
                        .filter(t -> t.key().equals(experience.titleKey()))
                        .findFirst()
                        .orElseThrow();
        return criteria.titles().isEmpty()
                || catalog.titles().stream()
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

    static boolean companyMatches(Catalog catalog, Criteria criteria, Experience experience) {
        return criteria.companies().isEmpty()
                || criteria.companies().stream()
                        .anyMatch(
                                c -> {
                                    String key = experience.companyKey();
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
        return criteria.domains().isEmpty()
                || catalog.products().stream()
                        .filter(product -> experience.products().contains(product.key()))
                        .anyMatch(
                                product ->
                                        product.domainCode() != null
                                                && criteria.domains()
                                                        .contains(product.domainCode()));
    }
}
