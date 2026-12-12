package com.cvcompass.backend.search.repository;

import com.cvcompass.backend.catalog.api.CatalogText;
import com.cvcompass.backend.search.config.SearchV2Properties;
import com.cvcompass.backend.search.dto.CandidateSearchV2Page.Evidence;
import com.cvcompass.backend.search.dto.CandidateSearchV2Page.Match;
import com.cvcompass.backend.search.dto.CandidateSearchV2Request;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.RowCallbackHandler;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;

/** Resolves references only for the bounded result page, using the same group and match rules. */
final class SearchV2Evidence {
    private final NamedParameterJdbcTemplate jdbc;

    SearchV2Evidence(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    Map<Long, List<Match>> matches(
            CandidateSearchV2Request request,
            SearchV2Properties properties,
            List<CandidateSearchV2Repository.Hit> page) {
        if (page.isEmpty() || request.position().chips() == 0) return Map.of();
        var c = request.position();
        var p =
                new MapSqlParameterSource()
                        .addValue("titles", c.titles().ids().toArray(Long[]::new))
                        .addValue("companies", c.companies().ids().toArray(Long[]::new))
                        .addValue("includeGroup", c.companies().includeGroup())
                        .addValue("domains", c.products().domains().toArray(String[]::new))
                        .addValue("groupScore", properties.getGroupScore())
                        .addValue("productThreshold", properties.getProductSimilarity())
                        .addValue("freeThreshold", properties.getFreeTextSimilarity())
                        .addValue("aboutWeight", properties.getAboutWeight())
                        .addValue("referenceWeight", properties.getReferenceWeight())
                        .addValue(
                                "familyCompanies",
                                SearchV2Families.ids(jdbc, properties, c.companies()));
        boolean prefixes = properties.isPartialEnabled();
        var groups = new ArrayList<String>();
        for (int n = 0; n < page.size(); n++) {
            var hit = page.get(n);
            p.addValue("candidate" + n, hit.result().id())
                    .addValue("group" + n, hit.groupId())
                    .addValue("singleton" + n, hit.singleton())
                    // A PARTIAL hit may take its evidence from any position of the candidate.
                    .addValue("partial" + n, hit.rank() == 3);
            groups.add(
                    "(CAST(:candidate"
                            + n
                            + " AS bigint),CAST(:group"
                            + n
                            + " AS uuid),CAST(:singleton"
                            + n
                            + " AS boolean),CAST(:partial"
                            + n
                            + " AS boolean))");
        }
        var branches = new ArrayList<String>();
        if (!c.titles().ids().isEmpty()) {
            branches.add(
                    """
                    SELECT e."CANDIDATE_ID",'TITLE' AS criterion,'TITLE' AS key,
                      CASE WHEN e."TITLE_ID"<>chosen."ID" THEN 'EQUIVALENT'
                        WHEN EXISTS (SELECT 1 FROM "CATALOG"."ALIASES" a
                          WHERE a."ENTRY_ID"=e."TITLE_ID" AND a."KIND"='TITLE' AND a."STATE"='DONE'
                            AND a."ALIAS_FOLDED"=e."TITLE_FOLDED" AND a."ALIAS_FOLDED"<>actual."NAME_FOLDED") THEN 'ALIAS'
                        ELSE 'EXACT' END AS kind,
                      1::numeric AS score,chosen."ID"::text AS value,e."ID" AS experience_id,
                      NULL::bigint AS product_id,'TITLE' AS field,e."DOCUMENT_ID" AS document_id,
                      CASE WHEN e."TITLE_ID"=chosen."ID" THEN 0 ELSE 1 END AS priority,0 AS ordinal
                    FROM rows e JOIN "CATALOG"."ENTRIES" actual ON actual."ID"=e."TITLE_ID"
                    CROSS JOIN "CATALOG"."ENTRIES" chosen
                    WHERE chosen."ID"=ANY(CAST(:titles AS bigint[])) AND
                    """
                            + (c.titles().equivalent()
                                    ? "(e.\"TITLE_ID\"=chosen.\"ID\" OR ("
                                            + SearchV2Titles.EQUIVALENT
                                            + "))"
                                    : "e.\"TITLE_ID\"=chosen.\"ID\""));
            branches.add(
                    """
                    SELECT e."CANDIDATE_ID",'TITLE','TITLE','ALIAS',1::numeric,chosen.entry_id::text,
                      e."ID",NULL::bigint,'TITLE',e."DOCUMENT_ID",0,0
                    FROM rows e JOIN catalog_names chosen
                      ON chosen.kind='TITLE' AND chosen.folded=e."TITLE_FOLDED"
                    WHERE e."TITLE_ID" IS NULL
                    """);
        }
        if (!c.companies().ids().isEmpty()) {
            branches.add(
                    """
                    SELECT e."CANDIDATE_ID",'COMPANY','COMPANY',CASE WHEN co."ID"=chosen THEN 'DIRECT' ELSE 'GROUP' END,
                      CASE WHEN co."ID"=chosen THEN 1 ELSE :groupScore END,chosen::text,
                      e."ID",NULL::bigint,'COMPANY',e."DOCUMENT_ID",0,1
                    FROM rows e JOIN "CATALOG"."ENTRIES" co ON co."ID"=e."COMPANY_ID"
                    CROSS JOIN unnest(CAST(:companies AS bigint[])) chosen
                    WHERE
                    """
                            + (c.companies().includeGroup()
                                    ? "(co.\"ID\"=chosen OR co.\"PARENT_ID\"=chosen)"
                                    : "co.\"ID\"=chosen"));
            branches.add(
                    """
                    SELECT e."CANDIDATE_ID",'COMPANY','COMPANY',
                      CASE WHEN chosen.entry_id=ANY(CAST(:companies AS bigint[])) THEN 'ALIAS' ELSE 'GROUP' END,
                      CASE WHEN chosen.entry_id=ANY(CAST(:companies AS bigint[])) THEN 1 ELSE :groupScore END,
                      CASE WHEN chosen.entry_id=ANY(CAST(:companies AS bigint[])) THEN chosen.entry_id ELSE COALESCE(chosen.parent_id,(CAST(:companies AS bigint[]))[1]) END::text,
                      e."ID",NULL::bigint,'COMPANY',e."DOCUMENT_ID",0,1
                    FROM rows e JOIN catalog_names chosen
                      ON chosen.kind='COMPANY' AND chosen.folded=e."COMPANY_FOLDED"
                    WHERE e."COMPANY_ID" IS NULL
                      AND (chosen.entry_id=ANY(CAST(:companies AS bigint[]))
                        OR chosen.parent_id=ANY(CAST(:companies AS bigint[])))
                    """);
            if (c.companies().includeGroup()) {
                branches.add(
                        """
                        SELECT e."CANDIDATE_ID",'COMPANY','COMPANY','COMPANY_NAME_FAMILY',:groupScore,chosen."ID"::text,
                          e."ID",NULL::bigint,'COMPANY',e."DOCUMENT_ID",0,1
                        FROM rows e JOIN "CATALOG"."ENTRIES" co ON co."ID"=e."COMPANY_ID"
                        JOIN "CATALOG"."ENTRIES" chosen ON chosen."ID"=ANY(CAST(:companies AS bigint[]))
                        WHERE co."ID"=ANY(CAST(:familyCompanies AS bigint[]))
                          AND co."PARENT_ID" IS DISTINCT FROM chosen."ID"
                          AND starts_with(co."NAME_FOLDED",chosen."NAME_FOLDED"||' ')
                        """);
                // Unlinked rows match by raw name; the chip is the one the member name starts with.
                branches.add(
                        """
                        SELECT e."CANDIDATE_ID",'COMPANY','COMPANY','COMPANY_NAME_FAMILY',:groupScore,chip."ID"::text,
                          e."ID",NULL::bigint,'COMPANY',e."DOCUMENT_ID",0,1
                        FROM rows e JOIN catalog_names chosen
                          ON chosen.kind='COMPANY' AND chosen.folded=e."COMPANY_FOLDED"
                        JOIN "CATALOG"."ENTRIES" member ON member."ID"=chosen.entry_id
                        JOIN "CATALOG"."ENTRIES" chip ON chip."ID"=ANY(CAST(:companies AS bigint[]))
                        WHERE e."COMPANY_ID" IS NULL
                          AND chosen.entry_id=ANY(CAST(:familyCompanies AS bigint[]))
                          AND member."PARENT_ID" IS DISTINCT FROM chip."ID"
                          AND starts_with(member."NAME_FOLDED",chip."NAME_FOLDED"||' ')
                        """);
            }
        }
        if (!c.products().text().isEmpty()) {
            p.addValue("productText", c.products().text().toArray(String[]::new))
                    .addValue(
                            "productFolded",
                            c.products().text().stream()
                                    .map(CatalogText::fold)
                                    .toArray(String[]::new));
            branches.add(
                    """
                    SELECT e."CANDIDATE_ID",'PRODUCT','PRODUCT',CASE WHEN q.folded=pd."NAME_FOLDED" THEN 'EXACT' ELSE 'FUZZY' END,
                      word_similarity(q.folded,pd."NAME_FOLDED")::numeric,q.raw,e."ID",pd."ID",
                      'PRODUCT_NAME',pd."DOCUMENT_ID",0,2
                    FROM rows e JOIN "CANDIDATE"."EXPERIENCE_PRODUCTS" pd ON pd."EXPERIENCE_ID"=e."ID" AND NOT pd."DELETED"
                    CROSS JOIN unnest(CAST(:productText AS text[]),CAST(:productFolded AS text[])) q(raw,folded)
                    WHERE word_similarity(q.folded,pd."NAME_FOLDED")>=:productThreshold
                    """);
        }
        if (!c.products().domains().isEmpty()) {
            branches.add(
                    """
                    SELECT e."CANDIDATE_ID",'DOMAIN','DOMAIN','EXACT',1::numeric,pd."DOMAIN_CODE",e."ID",pd."ID",'PRODUCT_DOMAIN',pd."DOCUMENT_ID",0,3
                    FROM rows e JOIN "CANDIDATE"."EXPERIENCE_PRODUCTS" pd ON pd."EXPERIENCE_ID"=e."ID" AND NOT pd."DELETED"
                    WHERE pd."DOMAIN_CODE"=ANY(CAST(:domains AS text[]))
                    UNION ALL
                    SELECT e."CANDIDATE_ID",'DOMAIN','DOMAIN','INDUSTRY',1::numeric,co."INDUSTRY_CODE",e."ID",NULL::bigint,'COMPANY_INDUSTRY',e."DOCUMENT_ID",1,3
                    FROM rows e JOIN "CATALOG"."ENTRIES" co ON co."ID"=e."COMPANY_ID"
                    WHERE co."INDUSTRY_CODE"=ANY(CAST(:domains AS text[])) AND co."INDUSTRY_CODE" IN
                    """
                            + SearchV2Industries.SQL);
        }
        for (int n = 0; n < c.freeText().size(); n++) {
            String param = "free" + n;
            String folded = CatalogText.fold(c.freeText().get(n));
            p.addValue(param, folded)
                    .addValue(
                            param + "Re",
                            "(^|[^[:alnum:]])" + CandidateSearchV2Repository.regexLiteral(folded))
                    .addValue(param + "Raw", c.freeText().get(n));
            boolean prefix = prefixes && folded.codePointCount(0, folded.length()) >= 3;
            String similarity = "word_similarity(:" + param + ",source.folded)";
            String prefixRe = ":" + param + "Re";
            String score =
                    prefix
                            ? "CASE WHEN source.folded ~ "
                                    + prefixRe
                                    + " THEN GREATEST("
                                    + similarity
                                    + ",CAST(:freeThreshold AS real)) ELSE "
                                    + similarity
                                    + " END"
                            : similarity;
            branches.add(
                    "SELECT e.\"CANDIDATE_ID\",'FREE_TEXT','FREE_TEXT"
                            + n
                            + "',CASE WHEN source.folded=:"
                            + param
                            + " THEN 'EXACT' ELSE 'FUZZY' END,("
                            + score
                            + ")::numeric,:"
                            + param
                            + "Raw,e.\"ID\",source.product_id,source.field,source.document_id,0,"
                            + (4 + n)
                            + " FROM rows e CROSS JOIN LATERAL (SELECT e.\"TITLE_FOLDED\" AS folded,NULL::bigint AS product_id,'TITLE' AS field,e.\"DOCUMENT_ID\" AS document_id UNION ALL SELECT e.\"COMPANY_FOLDED\",NULL::bigint,'COMPANY',e.\"DOCUMENT_ID\" UNION ALL SELECT pd.\"NAME_FOLDED\",pd.\"ID\",'PRODUCT_NAME',pd.\"DOCUMENT_ID\" FROM \"CANDIDATE\".\"EXPERIENCE_PRODUCTS\" pd WHERE pd.\"EXPERIENCE_ID\"=e.\"ID\" AND NOT pd.\"DELETED\") source WHERE word_similarity(:"
                            + param
                            + ",source.folded)>=:freeThreshold"
                            + (prefix ? " OR source.folded ~ " + prefixRe : ""));
        }
        for (int n = 0; n < c.freeText().size(); n++) {
            String param = "free" + n;
            String key = "'FREE_TEXT" + n + "'";
            // About and reference text are candidate-level; the weighted score decides the winner.
            branches.add(
                    "SELECT page.candidate_id,'FREE_TEXT',"
                            + key
                            + ",'SUMMARY',(word_similarity(:"
                            + param
                            + ",ci.\"ABOUT_FOLDED\")*CAST(:aboutWeight AS double precision))::numeric,:"
                            + param
                            + "Raw,NULL::uuid,NULL::bigint,'ABOUT',NULL::bigint,0,"
                            + (4 + n)
                            + " FROM page JOIN \"SEARCH\".\"CANDIDATE_INDEX\" ci ON ci.\"CANDIDATE_ID\"=page.candidate_id WHERE word_similarity(:"
                            + param
                            + ",ci.\"ABOUT_FOLDED\")*CAST(:aboutWeight AS double precision)>=:freeThreshold");
            branches.add(
                    "SELECT page.candidate_id,'FREE_TEXT',"
                            + key
                            + ",'REFERENCE',(word_similarity(:"
                            + param
                            + ",r.\"TITLE_FOLDED\")*CAST(:referenceWeight AS double precision))::numeric,r.\"TITLE_RAW\",NULL::uuid,NULL::bigint,'REFERENCE_TITLE',r.\"DOCUMENT_ID\",1,"
                            + (4 + n)
                            + " FROM page JOIN \"CANDIDATE\".\"REFERENCES\" r ON r.\"CANDIDATE_ID\"=page.candidate_id AND NOT r.\"DELETED\" WHERE word_similarity(:"
                            + param
                            + ",r.\"TITLE_FOLDED\")*CAST(:referenceWeight AS double precision)>=:freeThreshold");
        }
        if (branches.isEmpty()) return Map.of();
        String sql =
                "WITH "
                        + SearchV2Aliases.CTE
                        + ", page(candidate_id,group_id,singleton,partial) AS (VALUES "
                        + String.join(",", groups)
                        + "), "
                        + """
                rows AS (
                  SELECT e."CANDIDATE_ID",e."ID",e."TITLE_ID",e."COMPANY_ID",e."DOCUMENT_ID",ix."TITLE_FOLDED",ix."COMPANY_FOLDED"
                  FROM page JOIN "CANDIDATE"."EXPERIENCES" e ON e."CANDIDATE_ID"=page.candidate_id
                  LEFT JOIN "SEARCH"."EXPERIENCE_INDEX" ix ON ix."EXPERIENCE_ID"=e."ID"
                  WHERE NOT e."DELETED" AND (page.partial OR (COALESCE(ix."GROUP_ID",e."ID")=page.group_id
                    AND (ix."EXPERIENCE_ID" IS NULL)=page.singleton))
                ), evidence(candidate_id,criterion,key,kind,score,value,experience_id,product_id,field,document_id,priority,ordinal) AS (
                """
                        + String.join(" UNION ALL ", branches)
                        + """
                ), chosen AS (SELECT *,row_number() OVER (PARTITION BY candidate_id,key ORDER BY priority,score DESC,experience_id,product_id NULLS FIRST,value,field) AS choice FROM evidence)
                SELECT * FROM chosen WHERE choice=1 ORDER BY candidate_id,ordinal
                """;
        Map<Long, List<Match>> result = new HashMap<>();
        jdbc.query(
                sql,
                p,
                (RowCallbackHandler)
                        rs ->
                                result.computeIfAbsent(
                                                rs.getLong("candidate_id"),
                                                ignored -> new ArrayList<>())
                                        .add(
                                                new Match(
                                                        rs.getString("criterion"),
                                                        rs.getString("kind"),
                                                        rs.getBigDecimal("score"),
                                                        List.of("TITLE", "COMPANY")
                                                                        .contains(
                                                                                rs.getString(
                                                                                        "criterion"))
                                                                ? Long.valueOf(
                                                                        rs.getString("value"))
                                                                : rs.getString("value"),
                                                        new Evidence(
                                                                rs.getObject(
                                                                        "experience_id",
                                                                        UUID.class),
                                                                rs.getObject(
                                                                        "product_id", Long.class),
                                                                rs.getString("field"),
                                                                rs.getObject(
                                                                        "document_id",
                                                                        Long.class)))));
        return withSnippets(result, properties.getFreeTextSimilarity().doubleValue());
    }

    /** Replaces the keyword placeholder of about matches with a snippet of the stored text. */
    private Map<Long, List<Match>> withSnippets(Map<Long, List<Match>> matches, double threshold) {
        var ids =
                matches.entrySet().stream()
                        .filter(
                                e ->
                                        e.getValue().stream()
                                                .anyMatch(
                                                        m -> "ABOUT".equals(m.evidence().field())))
                        .map(Map.Entry::getKey)
                        .toArray(Long[]::new);
        if (ids.length == 0) return matches;
        var texts = new HashMap<Long, String[]>();
        jdbc.query(
                "SELECT \"CANDIDATE_ID\",\"SUMMARY\",\"BASIC\"->>'objective' AS objective FROM \"CANDIDATE\".\"PROFILES\" WHERE \"CANDIDATE_ID\"=ANY(CAST(:ids AS bigint[]))",
                new MapSqlParameterSource("ids", ids),
                (RowCallbackHandler)
                        rs ->
                                texts.put(
                                        rs.getLong("CANDIDATE_ID"),
                                        new String[] {
                                            rs.getString("SUMMARY"), rs.getString("objective")
                                        }));
        for (var id : ids) {
            var source = texts.getOrDefault(id, new String[] {null, null});
            var list = new ArrayList<Match>();
            for (var m : matches.get(id)) {
                if (!"ABOUT".equals(m.evidence().field())) {
                    list.add(m);
                    continue;
                }
                var about =
                        AboutSnippets.pick(
                                source[0], source[1], String.valueOf(m.value()), threshold);
                if (about == null) continue;
                list.add(
                        new Match(
                                m.criterion(),
                                about.kind(),
                                m.score(),
                                about.snippet(),
                                new Evidence(null, null, about.kind(), null)));
            }
            matches.put(id, list);
        }
        return matches;
    }
}
