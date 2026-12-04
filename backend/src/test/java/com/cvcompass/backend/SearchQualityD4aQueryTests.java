package com.cvcompass.backend;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

class SearchQualityD4aQueryTests {
    @Test
    void onlyTheSixIdenticalDomainCodesAreSentAsIndustry() throws Exception {
        var catalog = SearchQualityFixtures.dataset(new ObjectMapper()).catalog();
        for (String code : SearchQualityFixtures.INDUSTRY_DOMAINS) {
            var domainOnly = criteria(List.of(), List.of(), List.of(), List.of(code));
            assertThat(SearchQualityD4aQuery.from(catalog, Map.of(), domainOnly))
                    .isEqualTo("industry=" + code + "&limit=30");
            var withTitle = criteria(List.of("sd", "bd"), List.of(), List.of(), List.of(code));
            assertThat(
                            java.net.URLDecoder.decode(
                                    SearchQualityD4aQuery.from(catalog, Map.of(), withTitle),
                                    java.nio.charset.StandardCharsets.UTF_8))
                    .isEqualTo("title=Giám đốc kinh doanh FMCG&industry=" + code + "&limit=30");
        }
        for (String code : List.of("OTHER", "ERP", "PHARMA_MEDICAL")) {
            assertThat(
                            SearchQualityD4aQuery.from(
                                    catalog,
                                    Map.of(),
                                    criteria(List.of("sd"), List.of(), List.of(), List.of(code))))
                    .doesNotContain("industry=", "q=");
        }
    }

    @Test
    void structuredFiltersDoNotSendProductsAsAnAdditionalAndCondition() throws Exception {
        var json = new ObjectMapper();
        var catalog = SearchQualityFixtures.dataset(json).catalog();
        var questions = SearchQualityFixtures.questions(json);
        String query =
                SearchQualityD4aQuery.from(
                        catalog,
                        Map.of("s", 101L),
                        SearchQualityFixtures.question(questions, "SQ21").criteria());
        assertThat(query)
                .startsWith("title=")
                .contains("&companyId=101", "&limit=30")
                .doesNotContain("q=");
        assertThat(query.split("&province=", -1).length - 1).isEqualTo(3);
        assertThat(SearchQualityFixtures.question(questions, "SQ21").criteria().d4aSupported())
                .isFalse();
        assertThat(SearchQualityFixtures.question(questions, "SQ01").criteria().d4aSupported())
                .isTrue();
    }

    @Test
    void emptyTitleOrCompanyArraysAreAllowedAndOnlyTheFirstTitleIsSent() throws Exception {
        var catalog = SearchQualityFixtures.dataset(new ObjectMapper()).catalog();
        var titleOnly = criteria(List.of("sd", "bd"), List.of(), List.of("sp"), List.of());
        String query = SearchQualityD4aQuery.from(catalog, Map.of(), titleOnly);
        assertThat(query)
                .startsWith("title=")
                .endsWith("&limit=30")
                .doesNotContain("companyId=", "q=", "&title=");
        var companyOnly =
                criteria(
                        List.of(),
                        List.of(new SearchQualityFixtures.CompanyCriterion("s", true)),
                        List.of("sp"),
                        List.of());
        assertThat(SearchQualityD4aQuery.from(catalog, Map.of("s", 101L), companyOnly))
                .isEqualTo("companyId=101&limit=30");
        assertThat(titleOnly.d4aSupported()).isFalse();
        assertThat(
                        criteria(
                                        List.of("sd"),
                                        List.of(
                                                new SearchQualityFixtures.CompanyCriterion(
                                                        "s", false)),
                                        List.of(),
                                        List.of())
                                .d4aSupported())
                .isFalse();
    }

    @Test
    void productAndDomainOnlySearchesUseTheirHumanReadableText() throws Exception {
        var catalog = SearchQualityFixtures.dataset(new ObjectMapper()).catalog();
        String product =
                SearchQualityD4aQuery.from(
                        catalog,
                        Map.of(),
                        criteria(List.of(), List.of(), List.of("sp"), List.of()));
        String domain =
                SearchQualityD4aQuery.from(
                        catalog,
                        Map.of(),
                        criteria(List.of(), List.of(), List.of(), List.of("ERP")));
        assertThat(product)
                .startsWith("q=")
                .contains("&limit=30")
                .doesNotContain("title=", "companyId=");
        assertThat(java.net.URLDecoder.decode(product, java.nio.charset.StandardCharsets.UTF_8))
                .isEqualTo("q=Bột giặt Lụa Mây ảo&limit=30");
        assertThat(java.net.URLDecoder.decode(domain, java.nio.charset.StandardCharsets.UTF_8))
                .isEqualTo("q=ERP / Quản trị doanh nghiệp&limit=30");
    }

    @Test
    void noExpressibleCriteriaProduceNoQuery() throws Exception {
        var catalog = SearchQualityFixtures.dataset(new ObjectMapper()).catalog();
        var personalOnly =
                new SearchQualityFixtures.Criteria(
                        List.of(),
                        List.of(),
                        List.of(),
                        List.of(),
                        List.of(),
                        new SearchQualityFixtures.BirthYear(1970, 1980),
                        "FEMALE",
                        List.of("en"));
        assertThat(SearchQualityD4aQuery.from(catalog, Map.of(), personalOnly)).isEmpty();
        assertThat(personalOnly.d4aSupported()).isFalse();
    }

    private SearchQualityFixtures.Criteria criteria(
            List<String> titles,
            List<SearchQualityFixtures.CompanyCriterion> companies,
            List<String> products,
            List<String> domains) {
        return new SearchQualityFixtures.Criteria(
                titles, companies, products, domains, List.of(), null, null, List.of());
    }
}
