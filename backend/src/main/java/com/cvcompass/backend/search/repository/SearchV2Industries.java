package com.cvcompass.backend.search.repository;

import java.util.List;
import java.util.stream.Collectors;

final class SearchV2Industries {
    static final List<String> CODES =
            List.of(
                    "FMCG",
                    "FOOD_BEVERAGE",
                    "LOGISTICS",
                    "AGRICULTURE",
                    "MANUFACTURING",
                    "CONSTRUCTION_REAL_ESTATE");
    static final String SQL =
            CODES.stream().map(code -> "'" + code + "'").collect(Collectors.joining(",", "(", ")"));

    private SearchV2Industries() {}
}
