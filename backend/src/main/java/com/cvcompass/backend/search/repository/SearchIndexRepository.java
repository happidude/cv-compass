package com.cvcompass.backend.search.repository;

import com.cvcompass.backend.candidate.catalogapi.CatalogLinks.ExperienceGroupLink;
import com.cvcompass.backend.catalog.api.CatalogText;
import com.cvcompass.backend.search.dto.IndexSnapshot;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class SearchIndexRepository {
    private final JdbcTemplate jdbc;

    public SearchIndexRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public void delete(long candidateId) {
        deleteExperiences(candidateId);
        jdbc.update(
                "DELETE FROM \"SEARCH\".\"CANDIDATE_INDEX\" WHERE \"CANDIDATE_ID\"=?", candidateId);
    }

    public String provinceCode(String aliasFolded) {
        if (aliasFolded == null) return null;
        return jdbc
                .queryForList(
                        "SELECT \"PROVINCE_CODE\" FROM \"CATALOG\".\"PROVINCE_ALIASES\" WHERE \"ALIAS_FOLDED\"=?",
                        String.class,
                        aliasFolded)
                .stream()
                .findFirst()
                .orElse(null);
    }

    /** Fold of a CV province name when it is a catalog key; Thừa Thiên Huế is the former name of Huế. */
    public String provinceKey(String provinceName) {
        if (provinceName == null) return null;
        String folded = ProvinceKeys.key(provinceName);
        return jdbc
                .queryForList(
                        "SELECT \"NAME_FOLDED\" FROM \"CATALOG\".\"PROVINCE_NAMES\" WHERE \"NAME_FOLDED\"=?",
                        String.class,
                        folded)
                .stream()
                .findFirst()
                .orElse(null);
    }

    private void deleteExperiences(long candidateId) {
        jdbc.update(
                "DELETE FROM \"SEARCH\".\"EXPERIENCE_INDEX\" WHERE \"CANDIDATE_ID\"=?",
                candidateId);
    }

    public void replaceExperiences(long candidateId, List<ExperienceGroupLink> rows) {
        deleteExperiences(candidateId);
        if (rows.isEmpty()) return;
        jdbc.batchUpdate(
                """
                INSERT INTO "SEARCH"."EXPERIENCE_INDEX"
                  ("EXPERIENCE_ID","CANDIDATE_ID","GROUP_ID","TITLE_FOLDED","COMPANY_FOLDED","UPDATED_AT")
                VALUES (?,?,?,?,?,clock_timestamp())
                """,
                rows,
                500,
                (statement, row) -> {
                    statement.setObject(1, row.experienceId());
                    statement.setLong(2, candidateId);
                    statement.setObject(3, row.groupId());
                    statement.setString(4, folded(row.titleRaw()));
                    statement.setString(5, folded(row.companyRaw()));
                });
    }

    private static String folded(String raw) {
        String value = CatalogText.fold(raw);
        return value == null || value.isEmpty() ? null : value;
    }

    public void upsert(IndexSnapshot value) {
        jdbc.update(
                """
                INSERT INTO "SEARCH"."CANDIDATE_INDEX" ("CANDIDATE_ID","SEARCH_TEXT","SEARCH_TSV",
                  "COMPANY_IDS","PARENT_COMPANY_IDS","TITLE_IDS","FUNCTION_CODES","SENIORITY_CODES",
                  "INDUSTRY_CODES","SCOPE_CODES","LOCATION_PROVINCE","TOTAL_EXPERIENCE_MONTHS",
                  "HAS_AI_NORMALIZATION","PROVINCE_CODE","BIRTH_YEAR","GENDER","LANGUAGE_CODES",
                  "NAME_FOLDED","EMAIL_NORMALIZED","PHONE_NORMALIZED","LOCATION_PROVINCE_KEY",
                  "HOMETOWN_PROVINCE_KEY","ABOUT_FOLDED","UPDATED_AT")
                VALUES (?,?,to_tsvector('simple',?),?::bigint[],?::bigint[],?::bigint[],?::text[],
                  ?::text[],?::text[],?::text[],?,?,?,?,?,?,?::text[],?,?,?,?,?,?,clock_timestamp())
                ON CONFLICT ("CANDIDATE_ID") DO UPDATE SET
                  "SEARCH_TEXT"=EXCLUDED."SEARCH_TEXT","SEARCH_TSV"=EXCLUDED."SEARCH_TSV",
                  "COMPANY_IDS"=EXCLUDED."COMPANY_IDS","PARENT_COMPANY_IDS"=EXCLUDED."PARENT_COMPANY_IDS",
                  "TITLE_IDS"=EXCLUDED."TITLE_IDS","FUNCTION_CODES"=EXCLUDED."FUNCTION_CODES",
                  "SENIORITY_CODES"=EXCLUDED."SENIORITY_CODES","INDUSTRY_CODES"=EXCLUDED."INDUSTRY_CODES",
                  "SCOPE_CODES"=EXCLUDED."SCOPE_CODES","LOCATION_PROVINCE"=EXCLUDED."LOCATION_PROVINCE",
                  "TOTAL_EXPERIENCE_MONTHS"=EXCLUDED."TOTAL_EXPERIENCE_MONTHS",
                  "HAS_AI_NORMALIZATION"=EXCLUDED."HAS_AI_NORMALIZATION","UPDATED_AT"=EXCLUDED."UPDATED_AT",
                  "PROVINCE_CODE"=EXCLUDED."PROVINCE_CODE","BIRTH_YEAR"=EXCLUDED."BIRTH_YEAR",
                  "GENDER"=EXCLUDED."GENDER","LANGUAGE_CODES"=EXCLUDED."LANGUAGE_CODES",
                  "NAME_FOLDED"=EXCLUDED."NAME_FOLDED","EMAIL_NORMALIZED"=EXCLUDED."EMAIL_NORMALIZED",
                  "PHONE_NORMALIZED"=EXCLUDED."PHONE_NORMALIZED",
                  "LOCATION_PROVINCE_KEY"=EXCLUDED."LOCATION_PROVINCE_KEY",
                  "HOMETOWN_PROVINCE_KEY"=EXCLUDED."HOMETOWN_PROVINCE_KEY",
                  "ABOUT_FOLDED"=EXCLUDED."ABOUT_FOLDED"
                """,
                value.candidateId(),
                value.text(),
                value.text(),
                value.companyIds().toArray(Long[]::new),
                value.parentCompanyIds().toArray(Long[]::new),
                value.titleIds().toArray(Long[]::new),
                value.functionCodes().toArray(String[]::new),
                value.seniorityCodes().toArray(String[]::new),
                value.industryCodes().toArray(String[]::new),
                value.scopeCodes().toArray(String[]::new),
                value.province(),
                value.months(),
                value.aiNormalization(),
                value.provinceCode(),
                value.birthYear(),
                value.gender(),
                value.languageCodes() == null ? null : value.languageCodes().toArray(String[]::new),
                value.nameFolded(),
                value.emailNormalized(),
                value.phoneNormalized(),
                value.locationProvinceKey(),
                value.hometownProvinceKey(),
                value.aboutFolded());
    }
}
