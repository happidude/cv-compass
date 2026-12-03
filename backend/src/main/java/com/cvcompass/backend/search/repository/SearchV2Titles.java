package com.cvcompass.backend.search.repository;

final class SearchV2Titles {
    // Both aliases refer to catalog titles, never stale taxonomy on experience rows.
    static final String EQUIVALENT =
            """
            actual."KIND"='TITLE' AND actual."SENIORITY_CODE"<>'OTHER'
              AND chosen."SENIORITY_CODE"=actual."SENIORITY_CODE"
              AND array_remove(chosen."FUNCTION_CODES",'OTHER')
                && array_remove(actual."FUNCTION_CODES",'OTHER')
            """;

    private SearchV2Titles() {}
}
