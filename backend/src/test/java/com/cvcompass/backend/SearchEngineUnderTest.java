package com.cvcompass.backend;

import java.util.List;

/** Adapters return profile keys in API order so later slices can use the same judgments. */
@FunctionalInterface
interface SearchEngineUnderTest {
    List<String> search(SearchQualityFixtures.Question question) throws Exception;
}
