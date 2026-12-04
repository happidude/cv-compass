package com.cvcompass.backend;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Map;

/** Models the query an HR user can express through the existing D4a controls. */
final class SearchQualityD4aQuery {
    private SearchQualityD4aQuery() {}

    static String from(
            SearchQualityFixtures.Catalog catalog,
            Map<String, Long> companyIds,
            SearchQualityFixtures.Criteria criteria) {
        var parameters = new ArrayList<String>();
        if (!criteria.titles().isEmpty()) {
            String key = criteria.titles().getFirst();
            String name =
                    catalog.titles().stream()
                            .filter(title -> title.key().equals(key))
                            .findFirst()
                            .orElseThrow()
                            .name();
            parameters.add("title=" + encode(name));
        }
        if (!criteria.companies().isEmpty()) {
            parameters.add(
                    "companyId=" + companyIds.get(criteria.companies().getFirst().companyKey()));
        }
        String industry =
                criteria.domains().stream()
                        .filter(SearchQualityFixtures.INDUSTRY_DOMAINS::contains)
                        .findFirst()
                        .orElse(null);
        if (industry != null) parameters.add("industry=" + industry);
        // D4a does not index products. Adding q to structured filters would hide valid hits.
        if (criteria.titles().isEmpty() && criteria.companies().isEmpty()) {
            if (!criteria.products().isEmpty()) {
                String key = criteria.products().getFirst();
                String name =
                        catalog.products().stream()
                                .filter(product -> product.key().equals(key))
                                .findFirst()
                                .orElseThrow()
                                .name();
                parameters.add("q=" + encode(name));
            } else if (!criteria.domains().isEmpty() && industry == null) {
                String code = criteria.domains().getFirst();
                String label =
                        catalog.domains().stream()
                                .filter(domain -> domain.code().equals(code))
                                .findFirst()
                                .orElseThrow()
                                .label();
                parameters.add("q=" + encode(label));
            }
        }
        for (String province : criteria.provinces()) {
            parameters.add("province=" + encode(province));
        }
        return parameters.isEmpty() ? "" : String.join("&", parameters) + "&limit=30";
    }

    private static String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }
}
