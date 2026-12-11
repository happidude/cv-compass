package com.cvcompass.backend.candidate.repository;

import com.cvcompass.backend.candidate.dto.BasicValues;
import com.cvcompass.backend.candidate.dto.Experience;
import com.cvcompass.backend.candidate.dto.ExperienceReadRow;
import com.cvcompass.backend.candidate.dto.ExperienceValues;
import com.cvcompass.backend.candidate.dto.History;
import com.cvcompass.backend.candidate.dto.ProfileCore;
import com.cvcompass.backend.candidate.dto.Proposal;
import com.cvcompass.backend.candidate.dto.Summary;
import com.cvcompass.backend.candidate.mapping.DerivedBasic;
import com.cvcompass.backend.mapping.api.Provinces;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@Repository
public class CandidateProfileRepository {
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;

    public CandidateProfileRepository(JdbcTemplate jdbc, ObjectMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    public List<Summary> list(Long before, int size) {
        return jdbc.query(
                """
                SELECT "CANDIDATE_ID","VERSION","FULL_NAME","BASIC_STATE","CREATED_AT"
    FROM "CANDIDATE"."PROFILES" WHERE (?::bigint IS NULL OR "CANDIDATE_ID"<?)
    ORDER BY "CANDIDATE_ID" DESC LIMIT ?
    """,
                (rs, n) ->
                        new Summary(
                                rs.getLong(1),
                                rs.getLong(2),
                                rs.getString(3),
                                rs.getString(4),
                                rs.getTimestamp(5).toInstant().toString()),
                before,
                before,
                size + 1);
    }

    public List<ProfileCore> detail(long id) {
        return jdbc.query(
                """
   SELECT "VERSION","BASIC"::text,"BASIC_STATE","BASIC_ORIGIN","EXTENSIONS"::text,
          "HOMETOWN_PROVINCE","LOCATION_PROVINCE"
   FROM "CANDIDATE"."PROFILES" WHERE "CANDIDATE_ID"=?
   """,
                (rs, n) ->
                        new ProfileCore(
                                rs.getLong(1),
                                parse(rs.getString(2)),
                                rs.getString(3),
                                rs.getString(4),
                                parse(rs.getString(5)),
                                rs.getString(6),
                                rs.getString(7)),
                id);
    }

    public List<ExperienceReadRow> experiences(long id) {
        return jdbc.query(
                """
   SELECT "ID","STATE","ORIGIN","DOCUMENT_ID","RESULT_ID","DATA"::text,
          "START_DATE","START_PRECISION","END_DATE","END_PRECISION","ONGOING_AS_STATED",
          "COMPANY_ID","TITLE_ID"
   FROM "CANDIDATE"."EXPERIENCES" WHERE "CANDIDATE_ID"=? AND NOT "DELETED" ORDER BY "ID"
   """,
                (rs, n) ->
                        new ExperienceReadRow(
                                new Experience(
                                        rs.getObject(1, UUID.class),
                                        rs.getString(2),
                                        rs.getString(3),
                                        (Long) rs.getObject(4),
                                        (Long) rs.getObject(5),
                                        parse(rs.getString(6))),
                                rs.getObject(7, LocalDate.class),
                                rs.getString(8),
                                rs.getObject(9, LocalDate.class),
                                rs.getString(10),
                                rs.getBoolean(11),
                                rs.getObject(12, Long.class),
                                rs.getObject(13, Long.class)),
                id);
    }

    public List<Proposal> proposals(long id, int size) {
        return jdbc.query(
                """
   SELECT "ID","DOCUMENT_ID","RESULT_ID","DATA"::text,"KIND" FROM "CANDIDATE"."PROPOSALS"
   WHERE "CANDIDATE_ID"=? AND "STATUS"='OPEN' ORDER BY "RESULT_ID","ID" LIMIT ?
   """,
                (rs, n) ->
                        new Proposal(
                                rs.getObject(1, UUID.class),
                                rs.getLong(2),
                                rs.getLong(3),
                                parse(rs.getString(4)),
                                rs.getString(5)),
                id,
                size);
    }

    public List<History> history(long id, Long before, int size) {
        return jdbc.query(
                """
   SELECT "ID","VERSION","ACTOR","ACTION","BEFORE"::text,"AFTER"::text,"CREATED_AT"
   FROM "CANDIDATE"."HISTORY" WHERE "CANDIDATE_ID"=? AND (?::bigint IS NULL OR "ID"<?)
   ORDER BY "ID" DESC LIMIT ?
   """,
                (rs, n) ->
                        new History(
                                rs.getLong(1),
                                rs.getLong(2),
                                rs.getString(3),
                                rs.getString(4),
                                parse(rs.getString(5)),
                                parse(rs.getString(6)),
                                rs.getTimestamp(7).toInstant().toString()),
                id,
                before,
                before,
                size);
    }

    public boolean exists(long id) {
        return Boolean.TRUE.equals(
                jdbc.queryForObject(
                        "SELECT EXISTS(SELECT 1 FROM \"CANDIDATE\".\"PROFILES\" WHERE \"CANDIDATE_ID\"=?)",
                        Boolean.class,
                        id));
    }

    public List<Long> lock(long id) {
        return jdbc.queryForList(
                "SELECT \"VERSION\" FROM \"CANDIDATE\".\"PROFILES\" WHERE \"CANDIDATE_ID\"=? FOR UPDATE",
                Long.class,
                id);
    }

    public void revision(
            long id, long version, String actor, String action, String before, String after) {
        jdbc.update(
                "UPDATE \"CANDIDATE\".\"PROFILES\" SET \"VERSION\"=\"VERSION\"+1,\"UPDATED_AT\"=clock_timestamp() WHERE \"CANDIDATE_ID\"=?",
                id);
        jdbc.update(
                "INSERT INTO \"CANDIDATE\".\"HISTORY\" (\"CANDIDATE_ID\",\"VERSION\",\"ACTOR\",\"ACTION\",\"BEFORE\",\"AFTER\") VALUES (?,?,?,?,?::jsonb,?::jsonb)",
                id,
                version + 1,
                actor,
                action,
                before,
                after);
    }

    public void basic(long id, JsonNode value, BasicValues fields) {
        jdbc.update(
                "UPDATE \"CANDIDATE\".\"PROFILES\" SET \"BASIC\"=?::jsonb,\"FULL_NAME\"=?,\"EMAIL\"=?,\"PHONE\"=?,\"LOCATION\"=?,\"SUMMARY\"=?,\"BASIC_STATE\"='EDITED',\"BASIC_ORIGIN\"='USER' WHERE \"CANDIDATE_ID\"=?",
                DerivedBasic.strip(value).toString(),
                fields.fullName(),
                fields.email(),
                fields.phone(),
                fields.location(),
                fields.summary(),
                id);
    }

    public void mappedBasic(
            long id,
            JsonNode value,
            BasicValues fields,
            String state,
            String origin,
            JsonNode extensions) {
        basic(id, value, fields);
        // Derived from BASIC.hometown like LOCATION_PROVINCE (the CV's own name, not merged).
        jdbc.update(
                "UPDATE \"CANDIDATE\".\"PROFILES\" SET \"HOMETOWN_PROVINCE\"=? WHERE \"CANDIDATE_ID\"=?",
                Provinces.canonical(value.path("hometown").asString(null)),
                id);
        jdbc.update(
                "UPDATE \"CANDIDATE\".\"PROFILES\" SET \"BASIC_STATE\"=?,\"BASIC_ORIGIN\"=?,\"EXTENSIONS\"=?::jsonb WHERE \"CANDIDATE_ID\"=?",
                state,
                origin,
                extensions.toString(),
                id);
    }

    /** Merges personal-field metadata into EXTENSIONS without touching BASIC. */
    public void personalExtensions(long id, JsonNode extensions) {
        jdbc.update(
                "UPDATE \"CANDIDATE\".\"PROFILES\" SET \"EXTENSIONS\"=\"EXTENSIONS\" || ?::jsonb WHERE \"CANDIDATE_ID\"=?",
                extensions.toString(),
                id);
    }

    public boolean referencesOnRequestEnabled(long id) {
        return Boolean.TRUE.equals(
                jdbc.queryForObject(
                        "SELECT \"REFERENCES_ON_REQUEST\" FROM \"CANDIDATE\".\"PROFILES\" WHERE \"CANDIDATE_ID\"=?",
                        Boolean.class,
                        id));
    }

    /** Sets the "references on request" flag; never lowers it. True when the flag changed. */
    public boolean referencesOnRequest(long id) {
        return jdbc.update(
                        "UPDATE \"CANDIDATE\".\"PROFILES\" SET \"REFERENCES_ON_REQUEST\"=true WHERE \"CANDIDATE_ID\"=? AND NOT \"REFERENCES_ON_REQUEST\"",
                        id)
                > 0;
    }

    /** HR decision on the "references on request" flag; unlike publication it may lower it. */
    public void setReferencesOnRequest(long id, boolean value) {
        jdbc.update(
                "UPDATE \"CANDIDATE\".\"PROFILES\" SET \"REFERENCES_ON_REQUEST\"=? WHERE \"CANDIDATE_ID\"=?",
                value,
                id);
    }

    public void confirmBasic(long id) {
        jdbc.update(
                "UPDATE \"CANDIDATE\".\"PROFILES\" SET \"BASIC_STATE\"='CONFIRMED' WHERE \"CANDIDATE_ID\"=?",
                id);
    }

    public void deleteExperience(UUID experienceId) {
        jdbc.update(
                "UPDATE \"CANDIDATE\".\"EXPERIENCES\" SET \"DELETED\"=true,\"STATE\"='EDITED',\"ORIGIN\"='USER' WHERE \"ID\"=?",
                experienceId);
    }

    public void confirmExperience(UUID experienceId) {
        jdbc.update(
                "UPDATE \"CANDIDATE\".\"EXPERIENCES\" SET \"STATE\"='CONFIRMED' WHERE \"ID\"=?",
                experienceId);
    }

    public List<Proposal> lockProposal(long id, UUID proposalId) {
        return jdbc.query(
                """
   SELECT "DOCUMENT_ID","RESULT_ID","DATA"::text,"KIND" FROM "CANDIDATE"."PROPOSALS"
   WHERE "ID"=? AND "CANDIDATE_ID"=? AND "STATUS"='OPEN' FOR UPDATE
   """,
                (rs, n) ->
                        new Proposal(
                                proposalId,
                                rs.getLong(1),
                                rs.getLong(2),
                                parse(rs.getString(3)),
                                rs.getString(4)),
                proposalId,
                id);
    }

    public void decide(UUID proposalId, String decision, String actor) {
        jdbc.update(
                "UPDATE \"CANDIDATE\".\"PROPOSALS\" SET \"STATUS\"=?,\"DECIDED_BY\"=?,\"DECIDED_AT\"=clock_timestamp() WHERE \"ID\"=?",
                "REJECT".equals(decision) ? "REJECTED" : "ACCEPTED",
                actor,
                proposalId);
    }

    public int experienceCount(long id) {
        return jdbc.queryForObject(
                "SELECT count(*) FROM \"CANDIDATE\".\"EXPERIENCES\" WHERE \"CANDIDATE_ID\"=?",
                Integer.class,
                id);
    }

    public void insertExperience(
            UUID key, long id, JsonNode data, String state, String origin, Long doc, Long result) {
        jdbc.update(
                "INSERT INTO \"CANDIDATE\".\"EXPERIENCES\" (\"ID\",\"CANDIDATE_ID\",\"DATA\",\"STATE\",\"ORIGIN\",\"DOCUMENT_ID\",\"RESULT_ID\") VALUES (?,?,?::jsonb,?,?,?,?)",
                key,
                id,
                data.toString(),
                state,
                origin,
                doc,
                result);
    }

    public void updateExperience(
            UUID key,
            JsonNode data,
            String state,
            String origin,
            Long doc,
            Long result,
            ExperienceValues fields) {
        jdbc.update(
                """
   WITH previous AS MATERIALIZED (
     SELECT *, ("COMPANY_RAW" IS DISTINCT FROM ?::text OR "TITLE_RAW" IS DISTINCT FROM ?::text)
       AND ("COMPANY_ID" IS NOT NULL OR "TITLE_ID" IS NOT NULL OR "SCOPE_CODE" IS NOT NULL
         OR "NORMALIZATION_ORIGIN" IS NOT NULL)
       AND "NORMALIZATION_ORIGIN" IS DISTINCT FROM 'USER' AS names_changed
     FROM "CANDIDATE"."EXPERIENCES" WHERE "ID"=? FOR UPDATE
   )
   UPDATE "CANDIDATE"."EXPERIENCES" e SET "DATA"=?::jsonb,"STATE"=?,"ORIGIN"=?,"DOCUMENT_ID"=?,"RESULT_ID"=?,
   "COMPANY_RAW"=?,
   "COMPANY_NORMALIZED"=?,
   "TITLE_RAW"=?,"START_DATE"=?,"START_PRECISION"=?,"END_DATE"=?,"END_PRECISION"=?,
   "ONGOING_AS_STATED"=?,
   "FUNCTION_CODES"=?::jsonb,
   "INDUSTRY_CODES"=?::jsonb,
   "SENIORITY_CODE"=?,
   "COMPANY_ID"=CASE WHEN p.names_changed THEN NULL ELSE p."COMPANY_ID" END,
   "TITLE_ID"=CASE WHEN p.names_changed THEN NULL ELSE p."TITLE_ID" END,
   "SCOPE_CODE"=CASE WHEN p.names_changed THEN NULL ELSE p."SCOPE_CODE" END,
   "NORMALIZATION_ORIGIN"=CASE WHEN p.names_changed THEN NULL ELSE p."NORMALIZATION_ORIGIN" END,
   "DESCRIPTION_RAW"=? FROM previous p WHERE e."ID"=p."ID"
   """,
                fields.companyRaw(),
                fields.titleRaw(),
                key,
                data.toString(),
                state,
                origin,
                doc,
                result,
                fields.companyRaw(),
                fields.companyNormalized(),
                fields.titleRaw(),
                fields.startDate(),
                fields.startPrecision(),
                fields.endDate(),
                fields.endPrecision(),
                fields.ongoingAsStated(),
                fields.functionCodes(),
                fields.industryCodes(),
                fields.seniorityCode(),
                fields.descriptionRaw());
    }

    private JsonNode parse(String s) {
        return s == null ? null : json.readTree(s);
    }
}
