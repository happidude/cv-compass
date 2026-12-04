package com.cvcompass.backend.search.repository;

import com.cvcompass.backend.catalog.api.CatalogText;
import com.cvcompass.backend.search.dto.Suggestion;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

@Repository
public class SuggestionRepository {
    public static final int REFRESH_SKIPPED = -1;
    // A module-specific, transaction-scoped lock serializes scheduled and admin refreshes.
    private static final long REFRESH_LOCK = 0x4356535547474553L;
    private static final String PREFIX = "s.\"TEXT_FOLDED\" LIKE :prefix || '%' ESCAPE '\\'";
    private final NamedParameterJdbcTemplate jdbc;

    public SuggestionRepository(JdbcTemplate jdbc) {
        this.jdbc = new NamedParameterJdbcTemplate(jdbc);
    }

    /** Returns inserted rows, or {@link #REFRESH_SKIPPED} when another refresh owns the lock. */
    @Transactional
    public int refresh() {
        if (!Boolean.TRUE.equals(
                jdbc.queryForObject(
                        "SELECT pg_try_advisory_xact_lock(:lock)",
                        Map.of("lock", REFRESH_LOCK),
                        Boolean.class))) {
            return REFRESH_SKIPPED;
        }
        jdbc.update("DELETE FROM \"SEARCH\".\"SUGGESTIONS\"", Map.of());
        int rows =
                jdbc.update(
                        """
                WITH usage AS (
                  SELECT 'TITLE' AS kind,e."TITLE_ID" AS entry_id,e."CANDIDATE_ID" AS candidate_id
                  FROM "CANDIDATE"."EXPERIENCES" e WHERE NOT e."DELETED" AND e."TITLE_ID" IS NOT NULL
                  UNION ALL
                  SELECT 'COMPANY',e."COMPANY_ID",e."CANDIDATE_ID"
                  FROM "CANDIDATE"."EXPERIENCES" e WHERE NOT e."DELETED" AND e."COMPANY_ID" IS NOT NULL
                  UNION ALL
                  SELECT 'COMPANY',c."PARENT_ID",e."CANDIDATE_ID"
                  FROM "CANDIDATE"."EXPERIENCES" e
                  JOIN "CATALOG"."ENTRIES" c ON c."ID"=e."COMPANY_ID"
                  WHERE NOT e."DELETED" AND c."PARENT_ID" IS NOT NULL
                ), counts AS (
                  SELECT kind,entry_id,count(DISTINCT candidate_id)::integer AS n
                  FROM usage GROUP BY kind,entry_id
                ), names AS (
                  SELECT "KIND","ID" AS entry_id,"NAME_FOLDED" AS folded FROM "CATALOG"."ENTRIES"
                  UNION
                  SELECT "KIND","ENTRY_ID","ALIAS_FOLDED" FROM "CATALOG"."ALIASES"
                  WHERE "STATE"='DONE' AND "ENTRY_ID" IS NOT NULL
                )
                INSERT INTO "SEARCH"."SUGGESTIONS"
                  ("KIND","ENTRY_ID","LABEL","TEXT_FOLDED","PARENT_NAME","CANDIDATE_COUNT","UPDATED_AT")
                SELECT e."KIND",e."ID",e."NAME",n.folded,p."NAME",coalesce(c.n,0),now()
                FROM names n JOIN "CATALOG"."ENTRIES" e ON e."ID"=n.entry_id AND e."KIND"=n."KIND"
                LEFT JOIN "CATALOG"."ENTRIES" p ON p."ID"=e."PARENT_ID" AND e."KIND"='COMPANY'
                LEFT JOIN counts c ON c.kind=e."KIND" AND c.entry_id=e."ID"
                """,
                        Map.of());
        rows +=
                jdbc.update(
                        """
                INSERT INTO "SEARCH"."SUGGESTIONS"
                  ("KIND","LABEL","TEXT_FOLDED","CANDIDATE_COUNT","UPDATED_AT")
                SELECT 'PRODUCT',min(p."NAME_RAW"),p."NAME_FOLDED",count(DISTINCT e."CANDIDATE_ID")::integer,now()
                FROM "CANDIDATE"."EXPERIENCE_PRODUCTS" p
                JOIN "CANDIDATE"."EXPERIENCES" e ON e."ID"=p."EXPERIENCE_ID" AND e."CANDIDATE_ID"=p."CANDIDATE_ID"
                WHERE NOT p."DELETED" AND NOT e."DELETED" GROUP BY p."NAME_FOLDED"
                """,
                        Map.of());
        var domains =
                jdbc.query(
                        """
                WITH domain_candidates AS (
                  SELECT p."DOMAIN_CODE" AS code,e."CANDIDATE_ID" AS candidate_id
                  FROM "CANDIDATE"."EXPERIENCE_PRODUCTS" p
                  JOIN "CANDIDATE"."EXPERIENCES" e ON e."ID"=p."EXPERIENCE_ID" AND e."CANDIDATE_ID"=p."CANDIDATE_ID"
                  WHERE NOT p."DELETED" AND NOT e."DELETED"
                  UNION
                  SELECT c."INDUSTRY_CODE",e."CANDIDATE_ID" FROM "CANDIDATE"."EXPERIENCES" e
                  JOIN "CATALOG"."ENTRIES" c ON c."ID"=e."COMPANY_ID"
                  WHERE NOT e."DELETED" AND c."INDUSTRY_CODE" IN
                    %s
                )
                SELECT t."CODE",t."LABEL_VI",count(DISTINCT d.candidate_id)::integer AS n
                FROM "CATALOG"."TAXONOMY_CODES" t
                LEFT JOIN domain_candidates d ON d.code=t."CODE"
                WHERE t."KIND"='DOMAIN' AND t."ACTIVE" AND t."CODE"<>'OTHER'
                GROUP BY t."CODE",t."LABEL_VI"
                """
                                .formatted(SearchV2Industries.SQL),
                        Map.of(),
                        (rs, row) ->
                                new Suggestion(
                                        "DOMAIN",
                                        null,
                                        rs.getString("CODE"),
                                        rs.getString("LABEL_VI"),
                                        null,
                                        rs.getInt("n")));
        for (var domain : domains) {
            rows +=
                    jdbc.update(
                            """
                    INSERT INTO "SEARCH"."SUGGESTIONS"
                      ("KIND","CODE","LABEL","TEXT_FOLDED","CANDIDATE_COUNT","UPDATED_AT")
                    VALUES ('DOMAIN',:code,:label,:folded,:count,now())
                    """,
                            Map.of(
                                    "code",
                                    domain.code(),
                                    "label",
                                    domain.label(),
                                    "folded",
                                    CatalogText.fold(domain.label()),
                                    "count",
                                    domain.candidateCount()));
        }
        return rows;
    }

    public List<Suggestion> prefix(String text, List<String> kinds, int limit) {
        return query(text, kinds, limit, PREFIX);
    }

    public List<Suggestion> fuzzy(
            String text, List<String> kinds, int limit, BigDecimal threshold) {
        jdbc.queryForObject(
                "SELECT set_config('pg_trgm.similarity_threshold',:threshold,true)",
                Map.of("threshold", threshold.toPlainString()),
                String.class);
        // Exclude whole prefix entities, including their other aliases, before applying the limit.
        return query(
                text,
                kinds,
                limit,
                """
                s."TEXT_FOLDED" % :text AND NOT EXISTS (
                  SELECT 1 FROM "SEARCH"."SUGGESTIONS" p
                  WHERE p."KIND"=s."KIND" AND p."ENTRY_ID" IS NOT DISTINCT FROM s."ENTRY_ID"
                    AND p."CODE" IS NOT DISTINCT FROM s."CODE"
                    AND (s."ENTRY_ID" IS NOT NULL OR s."CODE" IS NOT NULL OR p."LABEL"=s."LABEL")
                    AND p."TEXT_FOLDED" LIKE :prefix || '%' ESCAPE '\\')
                """);
    }

    public List<Suggestion> similar(
            String text, List<String> kinds, int limit, BigDecimal threshold) {
        configureSimilarity(threshold);
        return similarWithConfiguredThreshold(text, kinds, limit);
    }

    public void configureSimilarity(BigDecimal threshold) {
        jdbc.queryForObject(
                "SELECT set_config('pg_trgm.similarity_threshold',:threshold,true)",
                Map.of("threshold", threshold.toPlainString()),
                String.class);
    }

    // The caller configures the threshold once in the same transaction before querying ranges.
    public List<Suggestion> similarWithConfiguredThreshold(
            String text, List<String> kinds, int limit) {
        return query(text, kinds, limit, "s.\"TEXT_FOLDED\" % :text");
    }

    private List<Suggestion> query(String text, List<String> kinds, int limit, String predicate) {
        return jdbc.query(
                """
                WITH matched AS (
                  SELECT s.*,similarity(s."TEXT_FOLDED",:text) AS score,
                    row_number() OVER (PARTITION BY s."KIND",s."ENTRY_ID",s."CODE",
                      CASE WHEN s."ENTRY_ID" IS NULL AND s."CODE" IS NULL THEN s."LABEL" END
                      ORDER BY similarity(s."TEXT_FOLDED",:text) DESC,s."ID") AS rn
                  FROM "SEARCH"."SUGGESTIONS" s WHERE s."KIND" IN (:kinds) AND (
                """
                        + predicate
                        + """
                  )
                )
                SELECT * FROM matched WHERE rn=1
                ORDER BY score DESC,"CANDIDATE_COUNT" DESC,"LABEL","ID"
                LIMIT :limit
                """,
                Map.of("text", text, "prefix", escape(text), "kinds", kinds, "limit", limit),
                (rs, row) ->
                        new Suggestion(
                                rs.getString("KIND"),
                                rs.getObject("ENTRY_ID", Long.class),
                                rs.getString("CODE"),
                                rs.getString("LABEL"),
                                rs.getString("PARENT_NAME"),
                                rs.getInt("CANDIDATE_COUNT")));
    }

    private static String escape(String text) {
        return text.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }
}
