package com.cvcompass.backend.candidate.repository;

import com.cvcompass.backend.candidate.catalogapi.CatalogLinks.ExperienceLink;
import com.cvcompass.backend.candidate.catalogapi.CatalogLinks.IndexProfile;
import com.cvcompass.backend.candidate.catalogapi.CatalogLinks.Normalization;
import com.cvcompass.backend.candidate.catalogapi.CatalogLinks.ProfileLink;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

@Repository
public class CatalogLinkRepository {
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;

    public CatalogLinkRepository(JdbcTemplate jdbc, ObjectMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    public List<ExperienceLink> experiences(long candidateId) {
        return jdbc.query(
                """
                SELECT "ID","CANDIDATE_ID","COMPANY_ID","TITLE_ID","SCOPE_CODE","NORMALIZATION_ORIGIN",
                  "COMPANY_RAW","COMPANY_NORMALIZED","TITLE_RAW","FUNCTION_CODES"::text,"INDUSTRY_CODES"::text,
                  "SENIORITY_CODE","START_DATE","START_PRECISION","END_DATE","END_PRECISION","ONGOING_AS_STATED",
                  "DOCUMENT_ID","DATA"::text
                FROM "CANDIDATE"."EXPERIENCES" WHERE "CANDIDATE_ID"=? AND NOT "DELETED" ORDER BY "ID"
                """,
                (rs, row) ->
                        new ExperienceLink(
                                rs.getObject(1, UUID.class),
                                rs.getLong(2),
                                rs.getObject(3, Long.class),
                                rs.getObject(4, Long.class),
                                rs.getString(5),
                                rs.getString(6),
                                rs.getString(7),
                                rs.getString(8),
                                rs.getString(9),
                                rs.getString(10),
                                rs.getString(11),
                                rs.getString(12),
                                rs.getObject(13, LocalDate.class),
                                rs.getString(14),
                                rs.getObject(15, LocalDate.class),
                                rs.getString(16),
                                rs.getBoolean(17),
                                rs.getObject(18, Long.class),
                                rs.getString(19)),
                candidateId);
    }

    public Optional<ProfileLink> profile(long candidateId) {
        return jdbc
                .query(
                        """
                SELECT "CANDIDATE_ID","LOCATION_PROVINCE","HOMETOWN_PROVINCE","TOTAL_EXPERIENCE_MONTHS","CURRENT_COMPANY_ID","CURRENT_TITLE_ID"
                FROM "CANDIDATE"."PROFILES" WHERE "CANDIDATE_ID"=?
                """,
                        (rs, row) ->
                                new ProfileLink(
                                        rs.getLong(1),
                                        rs.getString(2),
                                        rs.getString(3),
                                        rs.getObject(4, Integer.class),
                                        rs.getObject(5, Long.class),
                                        rs.getObject(6, Long.class)),
                        candidateId)
                .stream()
                .findFirst();
    }

    @Transactional(propagation = Propagation.MANDATORY, noRollbackFor = RuntimeException.class)
    public Optional<IndexProfile> lockIndexProfile(long candidateId) {
        return jdbc
                .query(
                        """
                SELECT "FULL_NAME","LOCATION","SUMMARY","BASIC"->>'gender',
                  "BASIC"->>'dateOfBirth',"EMAIL","PHONE",
                  "BASIC"->>'hometown',"BASIC"->>'objective' FROM "CANDIDATE"."PROFILES"
                WHERE "CANDIDATE_ID"=? FOR UPDATE
                """,
                        (rs, row) ->
                                new IndexProfile(
                                        rs.getString(1),
                                        rs.getString(2),
                                        rs.getString(3),
                                        rs.getString(4),
                                        rs.getString(5),
                                        rs.getString(6),
                                        rs.getString(7),
                                        rs.getString(8),
                                        rs.getString(9)),
                        candidateId)
                .stream()
                .findFirst();
    }

    public Optional<List<String>> languageCodes(long candidateId) {
        var rows =
                jdbc.queryForList(
                        """
                SELECT DISTINCT "LANGUAGE_CODE" FROM "CANDIDATE"."LANGUAGES"
                WHERE "CANDIDATE_ID"=? AND NOT "DELETED" ORDER BY "LANGUAGE_CODE"
                """,
                        String.class,
                        candidateId);
        return rows.isEmpty()
                ? Optional.empty()
                : Optional.of(rows.stream().filter(java.util.Objects::nonNull).toList());
    }

    // The caller rolls back its transaction or JDBC savepoint when this index write fails.
    @Transactional(propagation = Propagation.MANDATORY, noRollbackFor = RuntimeException.class)
    public void metrics(long candidateId, ProfileLink value) {
        jdbc.update(
                """
                UPDATE "CANDIDATE"."PROFILES" SET "LOCATION_PROVINCE"=?,"HOMETOWN_PROVINCE"=?,"TOTAL_EXPERIENCE_MONTHS"=?,
                  "CURRENT_COMPANY_ID"=?,"CURRENT_TITLE_ID"=? WHERE "CANDIDATE_ID"=?
                """,
                value.locationProvince(),
                value.hometownProvince(),
                value.totalExperienceMonths(),
                value.currentCompanyId(),
                value.currentTitleId(),
                candidateId);
    }

    public long lastCandidateId() {
        return jdbc.queryForObject(
                "SELECT COALESCE(max(\"ID\"),0) FROM \"CANDIDATE\".\"CANDIDATES\"", Long.class);
    }

    public List<Long> indexCandidates(long after, long through, int limit) {
        return jdbc.queryForList(
                """
                SELECT c."ID" FROM "CANDIDATE"."CANDIDATES" c
                WHERE c."ID">? AND c."ID"<=?
                ORDER BY c."ID" LIMIT ?
                """,
                Long.class,
                after,
                through,
                limit);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public boolean normalize(long candidateId, UUID experienceId, Normalization value) {
        return jdbc.update(
                        """
                UPDATE "CANDIDATE"."EXPERIENCES"
                SET "COMPANY_ID"=?,"TITLE_ID"=?,"SCOPE_CODE"=?,"NORMALIZATION_ORIGIN"=?,
                  "COMPANY_NORMALIZED"=?,"FUNCTION_CODES"=?::jsonb,"INDUSTRY_CODES"=?::jsonb,"SENIORITY_CODE"=?
                WHERE "CANDIDATE_ID"=? AND "ID"=? AND NOT "DELETED"
                """,
                        value.companyId(),
                        value.titleId(),
                        value.scopeCode(),
                        value.origin(),
                        value.companyNormalized(),
                        json.writeValueAsString(value.functionCodes()),
                        json.writeValueAsString(value.industryCodes()),
                        value.seniorityCode(),
                        candidateId,
                        experienceId)
                > 0;
    }
}
