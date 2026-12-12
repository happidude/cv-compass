package com.cvcompass.backend.search.repository;

import com.cvcompass.backend.catalog.api.CatalogText;
import com.cvcompass.backend.search.config.SearchV2Properties;
import com.cvcompass.backend.search.dto.CandidateSearchV2Page.BestExperience;
import com.cvcompass.backend.search.dto.CandidateSearchV2Page.Province;
import com.cvcompass.backend.search.dto.CandidateSearchV2Page.Result;
import com.cvcompass.backend.search.dto.CandidateSearchV2Request;
import com.cvcompass.backend.search.dto.SearchV2Cursor;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Repository
public class CandidateSearchV2Repository {
    private final NamedParameterJdbcTemplate jdbc;
    // Each selected title retains its own seniority/function pair. OTHER never supplies a pair.
    private static final String EQUIVALENT =
            """
            SELECT actual."ID" FROM "CATALOG"."ENTRIES" actual
            WHERE EXISTS (SELECT 1 FROM "CATALOG"."ENTRIES" chosen
                WHERE chosen."ID"=ANY(CAST(:titles AS bigint[]))
                  AND
            """
                    + SearchV2Titles.EQUIVALENT
                    + ")";

    public CandidateSearchV2Repository(JdbcTemplate jdbc) {
        this.jdbc = new NamedParameterJdbcTemplate(jdbc);
    }

    public List<String> activeDomains() {
        return jdbc.queryForList(
                "SELECT \"CODE\" FROM \"CATALOG\".\"TAXONOMY_CODES\" WHERE \"KIND\"='DOMAIN' AND \"ACTIVE\" AND \"CODE\"<>'OTHER'",
                Map.of(),
                String.class);
    }

    public List<String> activeProvinces() {
        return jdbc.queryForList(
                "SELECT \"NAME_FOLDED\" FROM \"CATALOG\".\"PROVINCE_NAMES\" WHERE "
                        + ProvinceKeys.VISIBLE,
                Map.of(),
                String.class);
    }

    /** {@code kinds}/{@code groupKinds} order PARTIAL hits (rank 3) and are 0 otherwise. */
    public record Hit(
            Result result, int rank, UUID groupId, boolean singleton, int kinds, int groupKinds) {
        public Hit(Result result, int rank, UUID groupId, boolean singleton) {
            this(result, rank, groupId, singleton, 0, 0);
        }
    }

    private static List<String> chosenKinds(CandidateSearchV2Request request) {
        var c = request.position();
        var kinds = new ArrayList<String>();
        if (!c.titles().ids().isEmpty()) kinds.add("TITLE");
        if (!c.companies().ids().isEmpty()) kinds.add("COMPANY");
        if (!c.products().text().isEmpty()) kinds.add("PRODUCT");
        if (!c.products().domains().isEmpty()) kinds.add("DOMAIN");
        if (!c.freeText().isEmpty()) kinds.add("FREE_TEXT");
        return kinds;
    }

    /** PARTIAL only matters when a candidate can match some, but not all, chips. */
    static boolean partialActive(CandidateSearchV2Request request, SearchV2Properties properties) {
        return properties.isPartialEnabled()
                && (chosenKinds(request).size() >= 2 || request.position().freeText().size() >= 2);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public List<Result> results(
            CandidateSearchV2Request request, SearchV2Properties properties, List<Hit> page) {
        var matches = new SearchV2Evidence(jdbc).matches(request, properties, page);
        return page.stream()
                .map(
                        hit -> {
                            var result = hit.result();
                            return new Result(
                                    result.id(),
                                    result.fullName(),
                                    result.group(),
                                    result.score(),
                                    result.bestExperience(),
                                    List.copyOf(matches.getOrDefault(result.id(), List.of())),
                                    result.unknown(),
                                    result.province(),
                                    result.aiSuggested(),
                                    result.viaReference(),
                                    result.matchedKinds(),
                                    result.missingKinds());
                        })
                .toList();
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public List<Hit> search(
            CandidateSearchV2Request request, SearchV2Properties properties, int limit) {
        // The operator is an index prefilter; explicit per-criterion thresholds remain
        // authoritative.
        jdbc.queryForObject(
                "SELECT set_config('pg_trgm.word_similarity_threshold',:threshold,true)",
                Map.of(
                        "threshold",
                        properties
                                .getProductSimilarity()
                                .min(properties.getFreeTextSimilarity())
                                .toPlainString()),
                String.class);
        var query = prepare(request, properties, limit);
        return jdbc.query(
                query.sql(),
                query.parameters(),
                (rs, row) -> {
                    UUID experience = rs.getObject("experience_id", UUID.class);
                    int rank = rs.getInt("rank");
                    var unknown = new ArrayList<String>();
                    var position = request.position();
                    var filters = request.filters();
                    if (!position.products().text().isEmpty() && !rs.getBoolean("has_products"))
                        unknown.add("PRODUCT");
                    if (!position.products().domains().isEmpty()
                            && !rs.getBoolean("domain_match")
                            && !rs.getBoolean("has_products")) unknown.add("DOMAIN");
                    if (!filters.provinces().isEmpty()
                            && rs.getString("LOCATION_PROVINCE_KEY") == null
                            && rs.getString("HOMETOWN_PROVINCE_KEY") == null)
                        unknown.add("PROVINCE");
                    if (filters.birthYear() != null && rs.getObject("BIRTH_YEAR") == null)
                        unknown.add("BIRTH_YEAR");
                    if (filters.gender() != null && rs.getString("GENDER") == null)
                        unknown.add("GENDER");
                    if (!filters.languages().isEmpty() && rs.getArray("LANGUAGE_CODES") == null)
                        unknown.add("LANGUAGES");
                    var chosen = chosenKinds(request);
                    var matched = new ArrayList<String>();
                    var missing = new ArrayList<String>();
                    for (var kind : chosen) {
                        boolean hit =
                                rank == 3
                                        ? rs.getInt("m_" + kind.toLowerCase()) == 1
                                        : !unknown.contains(kind);
                        if (hit) matched.add(kind);
                        else if (rank == 3) missing.add(kind);
                    }
                    var result =
                            new Result(
                                    rs.getLong("CANDIDATE_ID"),
                                    rs.getString("FULL_NAME"),
                                    rank > 3
                                            ? "UNKNOWN"
                                            : rank == 3
                                                    ? "PARTIAL"
                                                    : rank == 1 ? "EXACT" : "EQUIVALENT",
                                    rs.getBigDecimal("score"),
                                    experience == null
                                            ? null
                                            : new BestExperience(
                                                    experience,
                                                    rs.getObject("COMPANY_ID", Long.class),
                                                    rs.getString("COMPANY_RAW"),
                                                    rs.getString("company_name"),
                                                    rs.getString("parent_name"),
                                                    rs.getObject("TITLE_ID", Long.class),
                                                    rs.getString("TITLE_RAW"),
                                                    rs.getString("title_name"),
                                                    rs.getObject("START_DATE", LocalDate.class),
                                                    rs.getObject("END_DATE", LocalDate.class)),
                                    List.of(),
                                    List.copyOf(unknown),
                                    province(rs, filters.provinces()),
                                    rs.getBoolean("ai_suggested"),
                                    rs.getBoolean("via_reference"),
                                    List.copyOf(matched),
                                    List.copyOf(missing));
                    return new Hit(
                            result,
                            rank,
                            rs.getObject("group_id", UUID.class),
                            rs.getBoolean("singleton"),
                            rs.getInt("pk1"),
                            rs.getInt("pk2"));
                });
    }

    /** Exposes the actual API statement, including its selective seed, for EXPLAIN. */
    public PreparedSearch prepare(
            CandidateSearchV2Request request, SearchV2Properties properties, int limit) {
        var c = request.position();
        var f = request.filters();
        var p =
                new MapSqlParameterSource()
                        .addValue("titles", c.titles().ids().toArray(Long[]::new))
                        .addValue("companies", c.companies().ids().toArray(Long[]::new))
                        .addValue("includeGroup", c.companies().includeGroup())
                        .addValue("domains", c.products().domains().toArray(String[]::new))
                        .addValue("groupScore", properties.getGroupScore())
                        .addValue("productThreshold", properties.getProductSimilarity())
                        .addValue("freeThreshold", properties.getFreeTextSimilarity())
                        .addValue("hometownBonus", properties.getHometownBonus())
                        .addValue(
                                "familyCompanies",
                                SearchV2Families.ids(jdbc, properties, c.companies()))
                        .addValue("limit", limit + 1);
        SearchV2Aliases.bindNames(jdbc, p);
        boolean partial = partialActive(request, properties);
        boolean prefixes = properties.isPartialEnabled();
        var cursor = SearchV2Cursor.decode(request);
        String after = "";
        if (cursor != null) {
            p.addValue("cursorRank", cursor.rank())
                    .addValue("cursorVia", cursor.viaReference() ? 1 : 0)
                    .addValue("cursorKinds", cursor.kinds())
                    .addValue("cursorGroupKinds", cursor.groupKinds())
                    .addValue("cursorScore", cursor.score())
                    .addValue("cursorId", cursor.candidateId());
            after =
                    " WHERE (rank,CAST(via_reference AS integer),-pk1,-pk2,-score,-best.\"CANDIDATE_ID\") > (:cursorRank,:cursorVia,-CAST(:cursorKinds AS integer),-CAST(:cursorGroupKinds AS integer),-CAST(:cursorScore AS numeric),-CAST(:cursorId AS bigint)) ";
        }
        String titleAlias =
                "(e.\"TITLE_ID\" IS NULL AND ix.\"TITLE_FOLDED\"=ANY(CAST(:titleNames AS text[])))";
        String titleExact = "(e.\"TITLE_ID\"=ANY(CAST(:titles AS bigint[])) OR " + titleAlias + ")";
        String titleEquivalent =
                c.titles().equivalent() ? "e.\"TITLE_ID\" IN (" + EQUIVALENT + ")" : "false";
        String titleMatch =
                c.titles().equivalent()
                        ? "e.\"TITLE_ID\" IN (SELECT unnest(CAST(:titles AS bigint[])) UNION "
                                + EQUIVALENT
                                + ")"
                        : "e.\"TITLE_ID\"=ANY(CAST(:titles AS bigint[]))";
        titleMatch = aliasSeed(titleMatch, "TITLE", "titleNames");
        String companyAlias =
                "(e.\"COMPANY_ID\" IS NULL AND ix.\"COMPANY_FOLDED\"=ANY(CAST(:companyNames AS text[])))";
        String companyExact =
                "(e.\"COMPANY_ID\"=ANY(CAST(:companies AS bigint[])) OR " + companyAlias + ")";
        String companyGroup =
                c.companies().includeGroup()
                        ? "(e.\"COMPANY_ID\" IN (SELECT \"ID\" FROM \"CATALOG\".\"ENTRIES\" WHERE \"PARENT_ID\"=ANY(CAST(:companies AS bigint[])) OR \"ID\"=ANY(CAST(:familyCompanies AS bigint[]))) OR (e.\"COMPANY_ID\" IS NULL AND ix.\"COMPANY_FOLDED\"=ANY(CAST(:childNames AS text[]))))"
                        : "false";
        String companyMatch =
                c.companies().includeGroup()
                        ? "e.\"COMPANY_ID\" IN (SELECT unnest(CAST(:companies AS bigint[])) UNION SELECT \"ID\" FROM \"CATALOG\".\"ENTRIES\" WHERE \"PARENT_ID\"=ANY(CAST(:companies AS bigint[])) OR \"ID\"=ANY(CAST(:familyCompanies AS bigint[])))"
                        : "e.\"COMPANY_ID\"=ANY(CAST(:companies AS bigint[]))";
        companyMatch = aliasSeed(companyMatch, "COMPANY", "companyNames");
        if (c.companies().includeGroup()) {
            companyMatch =
                    "(" + companyMatch + " OR " + aliasSeed("false", "COMPANY", "childNames") + ")";
        }
        String companyKind =
                "CASE WHEN " + companyExact + " THEN 2 WHEN " + companyGroup + " THEN 1 ELSE 0 END";
        String titleKind =
                c.titles().ids().isEmpty()
                        ? "2"
                        : "CASE WHEN "
                                + titleExact
                                + " THEN 2 WHEN "
                                + titleEquivalent
                                + " THEN 1 ELSE 0 END";
        String companyScore =
                c.companies().ids().isEmpty()
                        ? "1"
                        : "CASE WHEN "
                                + companyExact
                                + " THEN 1 WHEN "
                                + companyGroup
                                + " THEN :groupScore ELSE 0 END";
        var aggregates = new ArrayList<String>();
        var rowScores = new ArrayList<String>();
        var scores = new ArrayList<String>();
        var conditions = new ArrayList<String>();
        if (!c.titles().ids().isEmpty()) {
            // A partial row may lack the title, so it must not score as if it matched.
            scores.add(partial ? "CASE WHEN title_kind>0 THEN 1 ELSE 0 END" : "1");
            conditions.add("title_kind>0");
        }
        if (!c.companies().ids().isEmpty()) {
            scores.add("company_score");
            conditions.add("company_score>0");
        }
        var unknown = new ArrayList<String>();
        String productSeed = null;
        String domainSeed = null;
        if (!c.products().text().isEmpty()) {
            p.addValue(
                    "products",
                    c.products().text().stream().map(CatalogText::fold).toArray(String[]::new));
            aggregates.add(
                    "max((SELECT max(word_similarity(q,pd.\"NAME_FOLDED\")) FROM \"CANDIDATE\".\"EXPERIENCE_PRODUCTS\" pd CROSS JOIN unnest(CAST(:products AS text[])) q WHERE pd.\"EXPERIENCE_ID\"=e.\"ID\" AND NOT pd.\"DELETED\")) AS product_similarity");
            rowScores.add(
                    matchingScore(
                            "COALESCE((SELECT max(word_similarity(q,pd.\"NAME_FOLDED\")) FROM \"CANDIDATE\".\"EXPERIENCE_PRODUCTS\" pd CROSS JOIN unnest(CAST(:products AS text[])) q WHERE pd.\"EXPERIENCE_ID\"=e.\"ID\" AND NOT pd.\"DELETED\"),0)",
                            "productThreshold"));
            scores.add(
                    "CASE WHEN product_similarity>=:productThreshold THEN product_similarity ELSE 0 END");
            conditions.add("(product_similarity>=:productThreshold OR NOT has_products)");
            unknown.add("NOT has_products");
            productSeed =
                    "e.\"ID\" IN (SELECT pd.\"EXPERIENCE_ID\" FROM \"CANDIDATE\".\"EXPERIENCE_PRODUCTS\" pd CROSS JOIN unnest(CAST(:products AS text[])) q WHERE NOT pd.\"DELETED\" AND q <% pd.\"NAME_FOLDED\" AND word_similarity(q,pd.\"NAME_FOLDED\")>=:productThreshold)";
        }
        if (!c.products().domains().isEmpty()) {
            String domain =
                    "(co.\"INDUSTRY_CODE\" IN "
                            + SearchV2Industries.SQL
                            + " AND co.\"INDUSTRY_CODE\"=ANY(CAST(:domains AS text[])) OR EXISTS (SELECT 1 FROM \"CANDIDATE\".\"EXPERIENCE_PRODUCTS\" pd WHERE pd.\"EXPERIENCE_ID\"=e.\"ID\" AND NOT pd.\"DELETED\" AND pd.\"DOMAIN_CODE\"=ANY(CAST(:domains AS text[]))))";
            aggregates.add("bool_or(COALESCE(" + domain + ",false)) AS domain_match");
            rowScores.add("CASE WHEN " + domain + " THEN 1 ELSE 0 END");
            scores.add("CASE WHEN domain_match THEN 1 ELSE 0 END");
            conditions.add("(domain_match OR NOT has_products)");
            unknown.add("(NOT domain_match AND NOT has_products)");
            p.addValue(
                    "industryDomains",
                    c.products().domains().stream()
                            .filter(SearchV2Industries.CODES::contains)
                            .toArray(String[]::new));
            domainSeed =
                    "(e.\"ID\" IN (SELECT \"EXPERIENCE_ID\" FROM \"CANDIDATE\".\"EXPERIENCE_PRODUCTS\" WHERE NOT \"DELETED\" AND \"DOMAIN_CODE\"=ANY(CAST(:domains AS text[]))) OR e.\"COMPANY_ID\" IN (SELECT \"ID\" FROM \"CATALOG\".\"ENTRIES\" WHERE \"KIND\"='COMPANY' AND \"INDUSTRY_CODE\"=ANY(CAST(:industryDomains AS text[]))))";
        }
        if (productSeed == null) productSeed = domainSeed;
        String freeSeed = null;
        String noExperienceSeed = null;
        var partialSeeds = new ArrayList<String>();
        var partialNoExperience = new ArrayList<String>();
        var viaReference = new ArrayList<String>();
        var freeDirect = new ArrayList<String>();
        p.addValue("aboutWeight", properties.getAboutWeight())
                .addValue("referenceWeight", properties.getReferenceWeight());
        for (int n = 0; n < c.freeText().size(); n++) {
            String param = "free" + n;
            String folded = CatalogText.fold(c.freeText().get(n));
            // Shorter text cannot use the trigram index for a word-start rule and is too vague.
            boolean prefix = prefixes && folded.codePointCount(0, folded.length()) >= 3;
            p.addValue(param, folded);
            // A word-start prefix counts as a match at the threshold (e.g. "abc" in "ABC-TV").
            p.addValue(param + "Re", "(^|[^[:alnum:]])" + regexLiteral(folded))
                    .addValue(param + "Like", likeLiteral(folded));
            String own =
                    "GREATEST("
                            + similarity(param, "ix.\"TITLE_FOLDED\"", prefix)
                            + ","
                            + similarity(param, "ix.\"COMPANY_FOLDED\"", prefix)
                            + ",(SELECT max("
                            + similarity(param, "pd.\"NAME_FOLDED\"", prefix)
                            + ") FROM \"CANDIDATE\".\"EXPERIENCE_PRODUCTS\" pd WHERE pd.\"EXPERIENCE_ID\"=e.\"ID\" AND NOT pd.\"DELETED\"))";
            // About and reference text belong to the candidate, not to one experience group.
            String about =
                    "word_similarity(:"
                            + param
                            + ",ci.\"ABOUT_FOLDED\")*CAST(:aboutWeight AS double precision)";
            String reference =
                    "(SELECT max(word_similarity(:"
                            + param
                            + ",r.\"TITLE_FOLDED\")) FROM \"CANDIDATE\".\"REFERENCES\" r WHERE r.\"CANDIDATE_ID\"=profile.\"CANDIDATE_ID\" AND NOT r.\"DELETED\")*CAST(:referenceWeight AS double precision)";
            aggregates.add(
                    "max(GREATEST(" + own + "," + about + "," + reference + ")) AS " + param);
            aggregates.add("max(GREATEST(" + own + "," + about + ")) AS " + param + "_direct");
            viaReference.add("COALESCE(" + param + "_direct,0)<:freeThreshold");
            freeDirect.add("COALESCE(" + param + "_direct,0)>=:freeThreshold");
            conditions.add(param + ">=:freeThreshold");
            rowScores.add(matchingScore("COALESCE(" + own + ",0)", "freeThreshold"));
            // A below-threshold similarity (kept by a PARTIAL row) adds no score.
            scores.add(
                    "CASE WHEN COALESCE("
                            + param
                            + ",0)>=:freeThreshold THEN "
                            + param
                            + " ELSE 0 END");
            if (freeSeed == null || partial) {
                String aboutRef =
                        "SELECT ai.\"CANDIDATE_ID\" FROM \"SEARCH\".\"CANDIDATE_INDEX\" ai WHERE :"
                                + param
                                + " <% ai.\"ABOUT_FOLDED\" UNION SELECT rf.\"CANDIDATE_ID\" FROM \"CANDIDATE\".\"REFERENCES\" rf WHERE NOT rf.\"DELETED\" AND :"
                                + param
                                + " <% rf.\"TITLE_FOLDED\"";
                String prefixSeed =
                        prefix
                                ? " OR fi.\"TITLE_FOLDED\" LIKE '%'||:"
                                        + param
                                        + "Like||'%' OR fi.\"COMPANY_FOLDED\" LIKE '%'||:"
                                        + param
                                        + "Like||'%'"
                                : "";
                String prefixProduct =
                        prefix ? " OR pd.\"NAME_FOLDED\" LIKE '%'||:" + param + "Like||'%'" : "";
                String seedExpr =
                        "e.\"ID\" IN (SELECT fi.\"EXPERIENCE_ID\" FROM \"SEARCH\".\"EXPERIENCE_INDEX\" fi WHERE :"
                                + param
                                + " <% fi.\"TITLE_FOLDED\" OR :"
                                + param
                                + " <% fi.\"COMPANY_FOLDED\""
                                + prefixSeed
                                + " UNION SELECT pd.\"EXPERIENCE_ID\" FROM \"CANDIDATE\".\"EXPERIENCE_PRODUCTS\" pd WHERE NOT pd.\"DELETED\" AND (:"
                                + param
                                + " <% pd.\"NAME_FOLDED\""
                                + prefixProduct
                                + ") UNION SELECT x.\"ID\" FROM \"CANDIDATE\".\"EXPERIENCES\" x WHERE NOT x.\"DELETED\" AND x.\"CANDIDATE_ID\" IN ("
                                + aboutRef
                                + "))";
                // Candidates without any experience can match through about/reference text only.
                String noExperience =
                        "SELECT pr.\"CANDIDATE_ID\",CAST(NULL AS uuid),true FROM \"CANDIDATE\".\"PROFILES\" pr WHERE NOT EXISTS (SELECT 1 FROM \"CANDIDATE\".\"EXPERIENCES\" nx WHERE nx.\"CANDIDATE_ID\"=pr.\"CANDIDATE_ID\" AND NOT nx.\"DELETED\") AND pr.\"CANDIDATE_ID\" IN ("
                                + aboutRef
                                + ")";
                if (freeSeed == null) {
                    freeSeed = seedExpr;
                    noExperienceSeed = noExperience;
                }
                partialSeeds.add(seedExpr);
                partialNoExperience.add(noExperience);
            }
        }
        String seed =
                !c.titles().ids().isEmpty()
                        ? titleMatch
                        : !c.companies().ids().isEmpty()
                                ? companyMatch
                                : freeSeed != null ? freeSeed : productSeed;
        if (partial) {
            // Union of every chip kind's seed: a partial hit may match any one of them.
            if (!c.titles().ids().isEmpty()) partialSeeds.add(titleMatch);
            if (!c.companies().ids().isEmpty()) partialSeeds.add(companyMatch);
            if (!c.products().text().isEmpty()) partialSeeds.add(productSeed);
            if (domainSeed != null) partialSeeds.add(domainSeed);
        }
        String from;
        String prefix = "";
        if (seed == null) {
            // Filter-only searches include profiles without any experience or index row.
            from =
                    "FROM \"CANDIDATE\".\"PROFILES\" profile LEFT JOIN \"CANDIDATE\".\"EXPERIENCES\" e ON e.\"CANDIDATE_ID\"=profile.\"CANDIDATE_ID\" AND NOT e.\"DELETED\" LEFT JOIN \"SEARCH\".\"EXPERIENCE_INDEX\" ix ON ix.\"EXPERIENCE_ID\"=e.\"ID\"";
        } else {
            String selectHead =
                    "SELECT DISTINCT e.\"CANDIDATE_ID\",COALESCE(ix.\"GROUP_ID\",e.\"ID\") AS group_id,ix.\"EXPERIENCE_ID\" IS NULL AS singleton FROM \"CANDIDATE\".\"EXPERIENCES\" e LEFT JOIN \"SEARCH\".\"EXPERIENCE_INDEX\" ix ON ix.\"EXPERIENCE_ID\"=e.\"ID\" LEFT JOIN \"CATALOG\".\"ENTRIES\" co ON co.\"ID\"=e.\"COMPANY_ID\" WHERE NOT e.\"DELETED\" AND ";
            String selected;
            if (partial) {
                var parts = new ArrayList<String>();
                for (var part : partialSeeds) parts.add(selectHead + part);
                parts.addAll(partialNoExperience);
                selected = String.join(" UNION ", parts);
            } else {
                selected =
                        selectHead
                                + seed
                                + (seed == freeSeed && noExperienceSeed != null
                                        ? " UNION " + noExperienceSeed
                                        : "");
            }
            prefix = "WITH selected AS MATERIALIZED (" + selected + "), ";
            from =
                    "FROM selected s JOIN \"CANDIDATE\".\"PROFILES\" profile ON profile.\"CANDIDATE_ID\"=s.\"CANDIDATE_ID\" LEFT JOIN \"CANDIDATE\".\"EXPERIENCES\" e ON e.\"CANDIDATE_ID\"=s.\"CANDIDATE_ID\" AND NOT e.\"DELETED\" LEFT JOIN \"SEARCH\".\"EXPERIENCE_INDEX\" ix ON ix.\"EXPERIENCE_ID\"=e.\"ID\"";
        }
        var filters = new ArrayList<String>();
        var filterUnknown = new ArrayList<String>();
        if (!f.provinces().isEmpty()) {
            p.addValue("provinces", f.provinces().toArray(String[]::new));
            filterMissing(
                    filters,
                    filterUnknown,
                    "(ci.\"LOCATION_PROVINCE_KEY\" IS NULL AND ci.\"HOMETOWN_PROVINCE_KEY\" IS NULL)",
                    "ci.\"LOCATION_PROVINCE_KEY\"=ANY(CAST(:provinces AS text[])) OR ci.\"HOMETOWN_PROVINCE_KEY\"=ANY(CAST(:provinces AS text[]))");
        }
        if (f.birthYear() != null) {
            p.addValue("yearFrom", f.birthYear().from()).addValue("yearTo", f.birthYear().to());
            filter(
                    filters,
                    filterUnknown,
                    "BIRTH_YEAR",
                    "(CAST(:yearFrom AS integer) IS NULL OR ci.\"BIRTH_YEAR\">=:yearFrom) AND (CAST(:yearTo AS integer) IS NULL OR ci.\"BIRTH_YEAR\"<=:yearTo)");
        }
        if (f.gender() != null) {
            p.addValue("gender", f.gender());
            filter(filters, filterUnknown, "GENDER", "ci.\"GENDER\"=:gender");
        }
        if (!f.languages().isEmpty()) {
            p.addValue("languages", f.languages().toArray(String[]::new));
            filter(
                    filters,
                    filterUnknown,
                    "LANGUAGE_CODES",
                    "ci.\"LANGUAGE_CODES\" @> CAST(:languages AS text[])");
        }
        if (seed != null) {
            // A missing representative index row must not borrow the remaining indexed group.
            filters.add(
                    "COALESCE(ix.\"GROUP_ID\",e.\"ID\") IS NOT DISTINCT FROM s.group_id AND (ix.\"EXPERIENCE_ID\" IS NULL)=s.singleton");
        }
        if (seed == null) {
            String missing = filterUnknown.isEmpty() ? "false" : String.join(" OR ", filterUnknown);
            String sql =
                    "WITH best AS MATERIALIZED (SELECT profile.\"CANDIDATE_ID\",CASE WHEN "
                            + missing
                            + " THEN 4 ELSE 1 END AS rank,false AS via_reference,0 AS pk1,0 AS pk2,"
                            + hometownBonus(f.provinces().isEmpty())
                            + " AS score FROM \"CANDIDATE\".\"PROFILES\" profile LEFT JOIN \"SEARCH\".\"CANDIDATE_INDEX\" ci USING (\"CANDIDATE_ID\")"
                            + (filters.isEmpty() ? "" : " WHERE " + String.join(" AND ", filters))
                            + "), page AS MATERIALIZED (SELECT * FROM best"
                            + after
                            + " ORDER BY rank,score DESC,\"CANDIDATE_ID\" DESC LIMIT :limit) SELECT best.*,e.\"ID\" AS experience_id,e.\"ID\" AS group_id,true AS singleton,false AS has_products,false AS domain_match,"
                            + responseColumns()
                            + " FROM page best JOIN \"CANDIDATE\".\"PROFILES\" profile USING (\"CANDIDATE_ID\") LEFT JOIN LATERAL (SELECT * FROM \"CANDIDATE\".\"EXPERIENCES\" ex WHERE ex.\"CANDIDATE_ID\"=best.\"CANDIDATE_ID\" AND NOT ex.\"DELETED\" ORDER BY ex.\"END_DATE\" DESC NULLS FIRST,ex.\"START_DATE\" DESC NULLS LAST,ex.\"ID\" LIMIT 1) e ON true "
                            + responseJoins()
                            + " ORDER BY rank,via_reference,score DESC,best.\"CANDIDATE_ID\" DESC";
            return new PreparedSearch(sql, p);
        }
        String hasProducts =
                "bool_or(EXISTS (SELECT 1 FROM \"CANDIDATE\".\"EXPERIENCE_PRODUCTS\" pd WHERE pd.\"EXPERIENCE_ID\"=e.\"ID\" AND NOT pd.\"DELETED\")) AS has_products";
        if (!c.anchored() && c.chips() > 0) {
            if (!c.products().text().isEmpty())
                conditions.add("product_similarity>=:productThreshold");
            if (!c.products().domains().isEmpty()) conditions.add("domain_match");
        }
        String score =
                scores.isEmpty()
                        ? "0::numeric"
                        : "round(("
                                + String.join(" + ", scores)
                                + ")::numeric/"
                                + scores.size()
                                + ",6)";
        if (!f.provinces().isEmpty()) {
            // The bonus is part of the score so keyset cursors stay consistent with the order.
            aggregates.add(
                    "bool_or(COALESCE(ci.\"HOMETOWN_PROVINCE_KEY\"=ANY(CAST(:provinces AS text[])),false)) AS hometown_match");
            score =
                    "("
                            + score
                            + "+CASE WHEN hometown_match THEN round(CAST(:hometownBonus AS numeric),6) ELSE 0 END)";
        }
        unknown.add("filter_unknown");
        String full = conditions.isEmpty() ? "true" : "(" + String.join(" AND ", conditions) + ")";
        var kindFlags = new ArrayList<String[]>();
        if (!c.titles().ids().isEmpty()) kindFlags.add(new String[] {"title", "title_kind>0"});
        if (!c.companies().ids().isEmpty())
            kindFlags.add(new String[] {"company", "company_score>0"});
        if (!c.products().text().isEmpty())
            kindFlags.add(
                    new String[] {"product", "COALESCE(product_similarity,0)>=:productThreshold"});
        if (!c.products().domains().isEmpty())
            kindFlags.add(new String[] {"domain", "COALESCE(domain_match,false)"});
        if (!c.freeText().isEmpty())
            kindFlags.add(new String[] {"free_text", "(" + String.join(" OR ", freeDirect) + ")"});
        String groupKinds =
                kindFlags.stream()
                        .map(k -> "k_" + k[0])
                        .collect(java.util.stream.Collectors.joining("+"));
        String candidateKinds =
                kindFlags.stream()
                        .map(k -> "m_" + k[0])
                        .collect(java.util.stream.Collectors.joining("+"));
        String partialCtes = "";
        if (partial) {
            partialCtes =
                    "flagged AS (SELECT grouped.*,"
                            + kindFlags.stream()
                                    .map(k -> "CAST(" + k[1] + " AS integer) AS k_" + k[0])
                                    .collect(java.util.stream.Collectors.joining(","))
                            + " FROM grouped), counted AS (SELECT flagged.*,"
                            + groupKinds
                            + " AS group_kinds,"
                            + kindFlags.stream()
                                    .map(
                                            k ->
                                                    "max(k_"
                                                            + k[0]
                                                            + ") OVER (PARTITION BY \"CANDIDATE_ID\") AS m_"
                                                            + k[0])
                                    .collect(java.util.stream.Collectors.joining(","))
                            + ",bool_or(COALESCE("
                            + full
                            + ",false)) OVER (PARTITION BY \"CANDIDATE_ID\") AS any_full"
                            + " FROM flagged), ";
        }
        String sql =
                prefix
                        + (prefix.isEmpty() ? "WITH " : "")
                        + """
                grouped AS (
                  SELECT profile."CANDIDATE_ID",COALESCE(ix."GROUP_ID",e."ID") AS group_id,
                """
                        + "(ix.\"EXPERIENCE_ID\" IS NULL) AS singleton,max("
                        + titleKind
                        + ") AS title_kind,max("
                        + companyKind
                        + ") AS company_kind,max("
                        + companyScore
                        + ") AS company_score,"
                        + "(array_agg(e.\"ID\" ORDER BY "
                        + titleKind
                        + " DESC,"
                        + companyScore
                        + " DESC,"
                        + (rowScores.isEmpty() ? "0" : "(" + String.join(" + ", rowScores) + ")")
                        + " DESC,e.\"ID\"))[1] AS experience_id,"
                        + "bool_or("
                        + (filterUnknown.isEmpty() ? "false" : String.join(" OR ", filterUnknown))
                        + ") AS filter_unknown,"
                        + hasProducts
                        + (c.products().domains().isEmpty() ? ",false AS domain_match" : "")
                        + (aggregates.isEmpty() ? "" : "," + String.join(",", aggregates))
                        + " "
                        + from
                        + " LEFT JOIN \"CATALOG\".\"ENTRIES\" co ON co.\"ID\"=e.\"COMPANY_ID\" LEFT JOIN \"SEARCH\".\"CANDIDATE_INDEX\" ci ON ci.\"CANDIDATE_ID\"=profile.\"CANDIDATE_ID\""
                        + (filters.isEmpty() ? "" : " WHERE " + String.join(" AND ", filters))
                        + " GROUP BY profile.\"CANDIDATE_ID\",COALESCE(ix.\"GROUP_ID\",e.\"ID\"),(ix.\"EXPERIENCE_ID\" IS NULL)), "
                        + partialCtes
                        + "ranked AS (SELECT "
                        + (partial ? "counted" : "grouped")
                        + ".*,"
                        + (partial ? "CASE WHEN " + full + " THEN " : "")
                        + "CASE WHEN ("
                        + String.join(" OR ", unknown)
                        + ") THEN CASE WHEN title_kind=2 THEN 4 ELSE 5 END ELSE CASE WHEN title_kind=2 THEN 1 ELSE 2 END END"
                        + (partial ? " ELSE 3 END" : "")
                        + " AS rank,"
                        + score
                        + " AS score,"
                        + (partial ? "CASE WHEN " + full + " THEN " : "")
                        + (viaReference.isEmpty()
                                ? "false"
                                : "(" + String.join(" AND ", viaReference) + ")")
                        + (partial ? " ELSE false END" : "")
                        + " AS via_reference,"
                        + (partial
                                ? "CASE WHEN "
                                        + full
                                        + " THEN 0 ELSE "
                                        + candidateKinds
                                        + " END AS pk1,CASE WHEN "
                                        + full
                                        + " THEN 0 ELSE group_kinds END AS pk2"
                                : "0 AS pk1,0 AS pk2")
                        + " FROM "
                        + (partial ? "counted" : "grouped")
                        + (partial
                                ? " WHERE " + full + " OR (NOT any_full AND group_kinds>0)"
                                : conditions.isEmpty()
                                        ? ""
                                        : " WHERE " + String.join(" AND ", conditions))
                        + """
                ), best AS (
                  SELECT DISTINCT ON ("CANDIDATE_ID") * FROM ranked
                  ORDER BY "CANDIDATE_ID",rank,via_reference,pk2 DESC,score DESC,group_id
                )
                SELECT best.*,
                """
                        + responseColumns()
                        + """
                FROM best JOIN "CANDIDATE"."PROFILES" profile USING ("CANDIDATE_ID")
                LEFT JOIN "CANDIDATE"."EXPERIENCES" e ON e."ID"=best.experience_id
                """
                        + responseJoins()
                        + after
                        + """
                ORDER BY rank,via_reference,pk1 DESC,pk2 DESC,score DESC,best."CANDIDATE_ID" DESC LIMIT :limit
                """;
        return new PreparedSearch(sql, p);
    }

    private static String responseColumns() {
        return "profile.\"FULL_NAME\",e.\"COMPANY_ID\",e.\"COMPANY_RAW\",e.\"TITLE_ID\",e.\"TITLE_RAW\",e.\"START_DATE\",e.\"END_DATE\",co.\"NAME\" AS company_name,parent.\"NAME\" AS parent_name,title.\"NAME\" AS title_name,ci.\"LOCATION_PROVINCE_KEY\",ci.\"HOMETOWN_PROVINCE_KEY\",ci.\"BIRTH_YEAR\",ci.\"GENDER\",ci.\"LANGUAGE_CODES\",location_province.\"NAME\" AS location_province_name,hometown_province.\"NAME\" AS hometown_province_name,COALESCE(e.\"NORMALIZATION_ORIGIN\"='AI' AND e.\"STATE\"='UNVERIFIED' AND (e.\"TITLE_ID\" IS NOT NULL OR e.\"COMPANY_ID\" IS NOT NULL),false) AS ai_suggested ";
    }

    // word_similarity, raised to the threshold when the text starts a word of the column.
    private static String similarity(String param, String column, boolean prefixes) {
        String plain = "word_similarity(:" + param + "," + column + ")";
        return prefixes
                ? "CASE WHEN "
                        + column
                        + " ~ :"
                        + param
                        + "Re THEN GREATEST("
                        + plain
                        + ",CAST(:freeThreshold AS real)) ELSE "
                        + plain
                        + " END"
                : plain;
    }

    static String regexLiteral(String text) {
        var out = new StringBuilder();
        text.codePoints()
                .forEach(
                        cp -> {
                            if (!Character.isLetterOrDigit(cp) && cp != ' ') out.append('\\');
                            out.appendCodePoint(cp);
                        });
        return out.toString();
    }

    private static String likeLiteral(String text) {
        return text.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }

    private static String aliasSeed(String linked, String field, String parameter) {
        // GIN trigram supports scalar equality, but not ANY over a bound alias array.
        return "e.\"ID\" IN (SELECT e.\"ID\" FROM \"CANDIDATE\".\"EXPERIENCES\" e WHERE "
                + linked
                + " UNION SELECT ae.\"ID\" FROM unnest(CAST(:"
                + parameter
                + " AS text[])) AS a(t)"
                + " JOIN \"SEARCH\".\"EXPERIENCE_INDEX\" fi ON fi.\""
                + field
                + "_FOLDED\"=a.t"
                + " JOIN \"CANDIDATE\".\"EXPERIENCES\" ae ON ae.\"ID\"=fi.\"EXPERIENCE_ID\""
                + " WHERE NOT ae.\"DELETED\" AND ae.\""
                + field
                + "_ID\" IS NULL)";
    }

    private static String hometownBonus(boolean noProvinceFilter) {
        return noProvinceFilter
                ? "0.000000::numeric"
                : "(0.000000::numeric+CASE WHEN ci.\"HOMETOWN_PROVINCE_KEY\"=ANY(CAST(:provinces AS text[])) THEN round(CAST(:hometownBonus AS numeric),6) ELSE 0 END)";
    }

    private static String matchingScore(String similarity, String threshold) {
        // A below-threshold similarity contributes no match, including when choosing its source
        // row.
        return "CASE WHEN "
                + similarity
                + ">=:"
                + threshold
                + " THEN "
                + similarity
                + " ELSE 0 END";
    }

    private static String responseJoins() {
        return " LEFT JOIN \"CATALOG\".\"ENTRIES\" co ON co.\"ID\"=e.\"COMPANY_ID\" LEFT JOIN \"CATALOG\".\"ENTRIES\" parent ON parent.\"ID\"=co.\"PARENT_ID\" LEFT JOIN \"CATALOG\".\"ENTRIES\" title ON title.\"ID\"=e.\"TITLE_ID\" LEFT JOIN \"SEARCH\".\"CANDIDATE_INDEX\" ci ON ci.\"CANDIDATE_ID\"=best.\"CANDIDATE_ID\" LEFT JOIN \"CATALOG\".\"PROVINCE_NAMES\" location_province ON location_province.\"NAME_FOLDED\"=ci.\"LOCATION_PROVINCE_KEY\" LEFT JOIN \"CATALOG\".\"PROVINCE_NAMES\" hometown_province ON hometown_province.\"NAME_FOLDED\"=ci.\"HOMETOWN_PROVINCE_KEY\" ";
    }

    private static void filter(
            List<String> conditions, List<String> unknown, String column, String match) {
        filterMissing(conditions, unknown, "ci.\"" + column + "\" IS NULL", match);
    }

    private static void filterMissing(
            List<String> conditions, List<String> unknown, String missing, String match) {
        conditions.add("(" + missing + " OR (" + match + "))");
        unknown.add(missing);
    }

    // A location match wins over a hometown match; without a province filter the address shows
    // first.
    private static Province province(java.sql.ResultSet rs, List<String> selected)
            throws java.sql.SQLException {
        String location = rs.getString("LOCATION_PROVINCE_KEY");
        String hometown = rs.getString("HOMETOWN_PROVINCE_KEY");
        boolean useLocation =
                location != null && (selected.isEmpty() || selected.contains(location));
        if (useLocation)
            return new Province(location, rs.getString("location_province_name"), "LOCATION");
        boolean useHometown =
                hometown != null && (selected.isEmpty() || selected.contains(hometown));
        if (useHometown)
            return new Province(hometown, rs.getString("hometown_province_name"), "HOMETOWN");
        return null;
    }

    public record PreparedSearch(String sql, MapSqlParameterSource parameters) {}
}
