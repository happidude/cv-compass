package com.cvcompass.backend.search.repository;

import com.cvcompass.backend.catalog.api.CatalogText;
import com.cvcompass.backend.search.config.SearchV2Properties;
import com.cvcompass.backend.search.dto.CandidateSearchV2Request.Companies;
import java.util.List;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;

/** Companies whose folded name starts with a whole chosen company name plus a space. */
final class SearchV2Families {
    private SearchV2Families() {}

    static Long[] ids(
            NamedParameterJdbcTemplate jdbc, SearchV2Properties properties, Companies companies) {
        if (!companies.includeGroup() || companies.ids().isEmpty()) return new Long[0];
        var stopwords =
                properties.getCompanyFamilyStopwords().stream()
                        .map(CatalogText::fold)
                        .toArray(String[]::new);
        // starts_with avoids LIKE escaping; the catalog is small enough for a scan.
        List<Long> found =
                jdbc.queryForList(
                        """
                        SELECT DISTINCT f."ID" FROM "CATALOG"."ENTRIES" c
                        JOIN "CATALOG"."ENTRIES" f ON f."KIND"='COMPANY'
                          AND starts_with(f."NAME_FOLDED",c."NAME_FOLDED"||' ')
                        WHERE c."ID"=ANY(CAST(:ids AS bigint[])) AND c."KIND"='COMPANY'
                          AND length(c."NAME_FOLDED")>=3
                          AND NOT c."NAME_FOLDED"=ANY(CAST(:stopwords AS text[]))
                          AND NOT f."ID"=ANY(CAST(:ids AS bigint[]))
                        """,
                        new MapSqlParameterSource()
                                .addValue("ids", companies.ids().toArray(Long[]::new))
                                .addValue("stopwords", stopwords),
                        Long.class);
        return found == null ? new Long[0] : found.toArray(Long[]::new);
    }
}
