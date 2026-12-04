package com.cvcompass.backend;

import com.cvcompass.backend.search.dto.CandidateSearchV2Request;
import com.cvcompass.backend.search.dto.CandidateSearchV2Request.*;
import java.util.List;
import java.util.Map;

/** Translates fixture names/keys into the same catalog chips sent by HR controls. */
final class SearchQualityV2Query {
    private SearchQualityV2Query() {}

    static CandidateSearchV2Request from(
            SearchQualityFixtures.Catalog catalog,
            Map<String, Long> titleIds,
            Map<String, Long> companyIds,
            Map<String, String> provinces,
            SearchQualityFixtures.Criteria criteria) {
        return new CandidateSearchV2Request(
                new Position(
                        new Titles(criteria.titles().stream().map(titleIds::get).toList(), true),
                        new Companies(
                                criteria.companies().stream()
                                        .map(c -> companyIds.get(c.companyKey()))
                                        .toList(),
                                criteria.companies().stream()
                                        .allMatch(
                                                SearchQualityFixtures.CompanyCriterion
                                                        ::includeGroup)),
                        new Products(
                                criteria.products().stream()
                                        .map(
                                                key ->
                                                        catalog.products().stream()
                                                                .filter(
                                                                        product ->
                                                                                product.key()
                                                                                        .equals(
                                                                                                key))
                                                                .findFirst()
                                                                .orElseThrow()
                                                                .name())
                                        .toList(),
                                criteria.domains()),
                        List.of()),
                new Filters(
                        criteria.provinces().stream()
                                .map(
                                        name -> {
                                            String code =
                                                    provinces.get(
                                                            com.cvcompass.backend.catalog.api
                                                                    .CatalogText.fold(name));
                                            if (code == null)
                                                throw new IllegalStateException(
                                                        "Missing synthetic province mapping");
                                            return code;
                                        })
                                .toList(),
                        criteria.birthYear() == null
                                ? null
                                : new BirthYear(
                                        criteria.birthYear().from(), criteria.birthYear().to()),
                        criteria.gender(),
                        criteria.languages()),
                30);
    }
}
