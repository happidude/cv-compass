package com.cvcompass.backend.search.repository;

import com.cvcompass.backend.catalog.api.CatalogText;
import com.cvcompass.backend.mapping.api.Provinces;
import com.cvcompass.backend.search.dto.SearchOptionsResponse;
import com.cvcompass.backend.search.dto.SearchOptionsResponse.Label;
import com.cvcompass.backend.search.dto.SearchOptionsResponse.Province;
import com.cvcompass.backend.search.dto.SearchOptionsResponse.ProvinceAlias;
import com.cvcompass.backend.search.dto.SearchParseResponse.Option;
import com.cvcompass.backend.search.dto.SearchPersonRequest.Mode;
import com.cvcompass.backend.search.dto.SearchPersonResponse.Person;
import java.text.Collator;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class SearchInputRepository {
    private final NamedParameterJdbcTemplate jdbc;

    public SearchInputRepository(JdbcTemplate jdbc) {
        this.jdbc = new NamedParameterJdbcTemplate(jdbc);
    }

    public record ExactPhrase(String text, Option option) {}

    public List<Person> person(Mode mode, String text, int limit) {
        String column =
                switch (mode) {
                    case EMAIL -> "EMAIL_NORMALIZED";
                    case PHONE -> "PHONE_NORMALIZED";
                    case NAME -> "NAME_FOLDED";
                };
        return jdbc.query(
                """
                SELECT i."CANDIDATE_ID",p."FULL_NAME",t."NAME" AS best_title,c."NAME" AS best_company
                FROM "SEARCH"."CANDIDATE_INDEX" i
                JOIN "CANDIDATE"."PROFILES" p ON p."CANDIDATE_ID"=i."CANDIDATE_ID"
                LEFT JOIN "CATALOG"."ENTRIES" t ON t."ID"=p."CURRENT_TITLE_ID" AND t."KIND"='TITLE'
                LEFT JOIN "CATALOG"."ENTRIES" c ON c."ID"=p."CURRENT_COMPANY_ID" AND c."KIND"='COMPANY'
                WHERE i."%s"=:text ORDER BY i."CANDIDATE_ID" DESC LIMIT :limit
                """
                        .formatted(column),
                Map.of("text", text, "limit", limit),
                (rs, row) ->
                        new Person(
                                rs.getLong("CANDIDATE_ID"),
                                rs.getString("FULL_NAME"),
                                rs.getString("best_title"),
                                rs.getString("best_company")));
    }

    public List<ExactPhrase> exact(Collection<String> phrases) {
        if (phrases.isEmpty()) return List.of();
        return jdbc.query(
                """
                SELECT s."TEXT_FOLDED",s."KIND",s."ENTRY_ID",s."CODE",s."LABEL"
                FROM "SEARCH"."SUGGESTIONS" s
                JOIN unnest(CAST(:phrases AS text[])) p(text) ON s."TEXT_FOLDED"=p.text
                ORDER BY s."TEXT_FOLDED",s."KIND",s."ENTRY_ID",s."CODE",s."LABEL"
                """,
                Map.of("phrases", phrases.toArray(String[]::new)),
                (rs, row) ->
                        new ExactPhrase(
                                rs.getString("TEXT_FOLDED"),
                                new Option(
                                        rs.getString("KIND"),
                                        rs.getObject("ENTRY_ID", Long.class),
                                        rs.getString("CODE"),
                                        rs.getString("LABEL"))));
    }

    public SearchOptionsResponse options() {
        var provinces =
                new ArrayList<>(
                        jdbc.query(
                                "SELECT n.\"NAME_FOLDED\",n.\"NAME\",n.\"STATUS\","
                                        + " CASE WHEN n.\"STATUS\"='FORMER' THEN (SELECT c.\"NAME\""
                                        + " FROM \"CATALOG\".\"PROVINCE_NAMES\" c WHERE c.\"STATUS\"='CURRENT'"
                                        + " AND c.\"CURRENT_CODE\"=n.\"CURRENT_CODE\""
                                        + " ORDER BY c.\"NAME_FOLDED\" LIMIT 1) END AS \"CURRENT_NAME\""
                                        + " FROM \"CATALOG\".\"PROVINCE_NAMES\" n WHERE "
                                        + ProvinceKeys.VISIBLE,
                                Map.of(),
                                (rs, row) ->
                                        new Province(
                                                rs.getString("NAME_FOLDED"),
                                                rs.getString("NAME"),
                                                rs.getString("STATUS"),
                                                rs.getString("CURRENT_NAME"))));
        var vietnamese = Collator.getInstance(Locale.forLanguageTag("vi"));
        provinces.sort(
                Comparator.comparing((Province p) -> !"CURRENT".equals(p.status()))
                        .thenComparing(Province::name, vietnamese)
                        .thenComparing(Province::code));
        var visible = new java.util.HashSet<String>();
        provinces.forEach(p -> visible.add(p.code()));
        var aliases = new ArrayList<ProvinceAlias>();
        for (var alias :
                jdbc.queryForList(
                        "SELECT \"ALIAS_NAME\" FROM \"CATALOG\".\"PROVINCE_ALIASES\" ORDER BY \"ALIAS_FOLDED\"",
                        Map.of(),
                        String.class)) {
            // Same rule as the index, so the alias selects exactly what a CV with that text is
            // stored under.
            String key = ProvinceKeys.key(Provinces.canonical(alias));
            if (key != null && visible.contains(key) && !key.equals(CatalogText.fold(alias)))
                aliases.add(new ProvinceAlias(alias, key));
        }
        var languages =
                jdbc.query(
                        """
                SELECT DISTINCT code FROM "SEARCH"."CANDIDATE_INDEX"
                CROSS JOIN LATERAL unnest("LANGUAGE_CODES") code
                WHERE code IS NOT NULL ORDER BY code
                """,
                        Map.of(),
                        (rs, row) -> new Label(rs.getString("code"), rs.getString("code")));
        var domains =
                jdbc.query(
                        """
                SELECT "CODE","LABEL_VI" FROM "CATALOG"."TAXONOMY_CODES"
                WHERE "KIND"='DOMAIN' AND "ACTIVE" AND "CODE"<>'OTHER' ORDER BY "CODE"
                """,
                        Map.of(),
                        (rs, row) -> new Label(rs.getString("CODE"), rs.getString("LABEL_VI")));
        return new SearchOptionsResponse(
                List.copyOf(provinces), languages, domains, List.copyOf(aliases));
    }
}
