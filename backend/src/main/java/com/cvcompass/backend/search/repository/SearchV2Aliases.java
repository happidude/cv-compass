package com.cvcompass.backend.search.repository;

import java.util.ArrayList;
import org.springframework.jdbc.core.RowCallbackHandler;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;

/** Exact catalog spellings shared by unlinked-row matching and its evidence. */
final class SearchV2Aliases {
    private SearchV2Aliases() {}

    static final String CTE =
            """
            catalog_names AS MATERIALIZED (
              SELECT e."ID" AS entry_id,e."KIND" AS kind,e."PARENT_ID" AS parent_id,n.folded
              FROM "CATALOG"."ENTRIES" e CROSS JOIN LATERAL (
                SELECT e."NAME_FOLDED" AS folded
                UNION
                SELECT a."ALIAS_FOLDED" FROM "CATALOG"."ALIASES" a
                WHERE a."ENTRY_ID"=e."ID" AND a."KIND"=e."KIND" AND a."STATE"='DONE'
              ) n
              WHERE (e."KIND"='TITLE' AND e."ID"=ANY(CAST(:titles AS bigint[])))
                 OR (e."KIND"='COMPANY' AND (e."ID"=ANY(CAST(:companies AS bigint[]))
                   OR (:includeGroup AND (e."PARENT_ID"=ANY(CAST(:companies AS bigint[]))
                     OR e."ID"=ANY(CAST(:familyCompanies AS bigint[]))))))
            )
            """;

    static void bindNames(NamedParameterJdbcTemplate jdbc, MapSqlParameterSource parameters) {
        var titles = new ArrayList<String>();
        var companies = new ArrayList<String>();
        var children = new ArrayList<String>();
        jdbc.query(
                "WITH "
                        + CTE
                        + """
                SELECT kind,folded,entry_id=ANY(CAST(:companies AS bigint[])) AS direct
                FROM catalog_names
                """,
                parameters,
                (RowCallbackHandler)
                        rs -> {
                            if (rs.getString("kind").equals("TITLE"))
                                titles.add(rs.getString("folded"));
                            else if (rs.getBoolean("direct")) companies.add(rs.getString("folded"));
                            else children.add(rs.getString("folded"));
                        });
        parameters
                .addValue("titleNames", titles.toArray(String[]::new))
                .addValue("companyNames", companies.toArray(String[]::new))
                .addValue("childNames", children.toArray(String[]::new));
    }
}
