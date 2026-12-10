package com.cvcompass.backend.candidate.repository;

import com.cvcompass.backend.candidate.dto.ExperienceRow;
import com.cvcompass.backend.candidate.dto.PublicationCursor;
import com.cvcompass.backend.candidate.mapping.ExperienceKey;
import com.cvcompass.backend.mapping.api.CompletedMappings;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@Repository
public class PublicationRepository {
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;

    public PublicationRepository(JdbcTemplate jdbc, ObjectMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    public boolean exists(long resultId) {
        return Boolean.TRUE.equals(
                jdbc.queryForObject(
                        "SELECT EXISTS(SELECT 1 FROM \"CANDIDATE\".\"PUBLICATIONS\" WHERE \"RESULT_ID\"=?)",
                        Boolean.class,
                        resultId));
    }

    public boolean stale(CompletedMappings.Result result) {
        return Boolean.TRUE.equals(
                jdbc.queryForObject(
                        """
   SELECT EXISTS(SELECT 1 FROM "CANDIDATE"."PUBLICATIONS" WHERE "DOCUMENT_ID"=? AND "STATUS" IN ('PUBLISHED','PROPOSED')
   AND ("EXTRACTION_ID","CONFIG_ID","RESULT_ID")>(?,?,?))
   """,
                        Boolean.class,
                        result.documentId(),
                        result.extractionId(),
                        result.configId(),
                        result.id()));
    }

    public void ensureProfile(long id) {
        jdbc.update(
                "INSERT INTO \"CANDIDATE\".\"PROFILES\" (\"CANDIDATE_ID\") VALUES (?) ON CONFLICT DO NOTHING",
                id);
    }

    public boolean publishedDocument(long candidateId, long documentId) {
        return Boolean.TRUE.equals(
                jdbc.queryForObject(
                        """
                SELECT EXISTS(SELECT 1 FROM "CANDIDATE"."PUBLICATIONS"
                  WHERE "CANDIDATE_ID"=? AND "DOCUMENT_ID"=? AND "STATUS"='PUBLISHED')
                """,
                        Boolean.class,
                        candidateId,
                        documentId));
    }

    public boolean canReplaceMappedExperiences(long candidateId, long documentId) {
        // Include tombstones: HR deletion and catalog choices protect the whole document's set.
        return Boolean.TRUE.equals(
                jdbc.queryForObject(
                        """
                SELECT NOT EXISTS(SELECT 1 FROM "CANDIDATE"."EXPERIENCES"
                WHERE "CANDIDATE_ID"=? AND "DOCUMENT_ID"=?
                  AND ("STATE"<>'UNVERIFIED' OR "ORIGIN"<>'MAPPING' OR "NORMALIZATION_ORIGIN"='USER'))
                """,
                        Boolean.class,
                        candidateId,
                        documentId));
    }

    public void supersedeMappedExperience(UUID experienceId) {
        // System supersession keeps mapping provenance, unlike HR's DELETE action.
        jdbc.update(
                "UPDATE \"CANDIDATE\".\"EXPERIENCES\" SET \"DELETED\"=true WHERE \"ID\"=?",
                experienceId);
    }

    /** Latest earlier published/proposed result of the document, in the same order as stale(). */
    public java.util.OptionalLong previousResultId(long documentId, long resultId) {
        return jdbc
                .queryForList(
                        """
                SELECT "RESULT_ID" FROM "CANDIDATE"."PUBLICATIONS"
                WHERE "DOCUMENT_ID"=? AND "STATUS" IN ('PUBLISHED','PROPOSED') AND "RESULT_ID"<>?
                ORDER BY "EXTRACTION_ID" DESC,"CONFIG_ID" DESC,"RESULT_ID" DESC LIMIT 1
                """,
                        Long.class,
                        documentId,
                        resultId)
                .stream()
                .mapToLong(Long::longValue)
                .findFirst();
    }

    public List<ExperienceRow> experienceRows(long candidateId) {
        return jdbc.query(
                """
                SELECT "ID","DOCUMENT_ID","DATA"::text,"START_DATE","START_PRECISION",
                  "END_DATE","END_PRECISION","ONGOING_AS_STATED","DELETED",
                  ("STATE"<>'UNVERIFIED' OR "ORIGIN"<>'MAPPING' OR COALESCE("NORMALIZATION_ORIGIN"='USER',false)),
                  ("DELETED" AND ("ORIGIN"='USER' OR "STATE"<>'UNVERIFIED'))
                FROM "CANDIDATE"."EXPERIENCES" WHERE "CANDIDATE_ID"=?
                """,
                (rs, n) ->
                        new ExperienceRow(
                                rs.getObject(1, UUID.class),
                                (Long) rs.getObject(2),
                                json.readTree(rs.getString(3)),
                                rs.getObject(4, LocalDate.class),
                                rs.getString(5),
                                rs.getObject(6, LocalDate.class),
                                rs.getString(7),
                                rs.getBoolean(8),
                                rs.getBoolean(9),
                                rs.getBoolean(10),
                                rs.getBoolean(11)),
                candidateId);
    }

    public List<ExperienceKey> openExperienceKeys(long candidateId) {
        return jdbc
                .queryForList(
                        "SELECT \"DATA\"::text FROM \"CANDIDATE\".\"PROPOSALS\" WHERE \"CANDIDATE_ID\"=? AND \"KIND\"='EXPERIENCE' AND \"STATUS\"='OPEN'",
                        String.class,
                        candidateId)
                .stream()
                .map(data -> ExperienceKey.of(json.readTree(data)))
                .toList();
    }

    public void propose(UUID key, long id, CompletedMappings.Result result, JsonNode experience) {
        jdbc.update(
                "INSERT INTO \"CANDIDATE\".\"PROPOSALS\" (\"ID\",\"CANDIDATE_ID\",\"RESULT_ID\",\"DOCUMENT_ID\",\"DATA\") VALUES (?,?,?,?,?::jsonb)",
                key,
                id,
                result.id(),
                result.documentId(),
                experience.toString());
    }

    public boolean proposePersonal(long id, CompletedMappings.Result result, JsonNode data) {
        var existing =
                jdbc.queryForList(
                        "SELECT \"ID\",\"DATA\"::text AS data FROM \"CANDIDATE\".\"PROPOSALS\" WHERE \"CANDIDATE_ID\"=? AND \"KIND\"='PERSONAL_INFO' AND \"STATUS\"='OPEN'",
                        id);
        boolean flag = data.path("referencesOnRequest").asBoolean();
        for (var row : existing) {
            var stored = json.readTree((String) row.get("data"));
            var previous = stored.path("patch");
            var patch = data.path("patch");
            if (!new java.util.HashSet<>(previous.propertyNames())
                    .equals(new java.util.HashSet<>(patch.propertyNames()))) continue;
            boolean equal = true;
            for (String field : patch.propertyNames())
                equal &=
                        patch.path(field).isString()
                                && com.cvcompass.backend.candidate.mapping.PersonalInfoMapper.same(
                                        field, previous.path(field), patch.path(field).asString());
            if (!equal) continue;
            if (!flag || stored.path("referencesOnRequest").asBoolean()) return false;
            // Same patch is already open without the flag: add the flag instead of a new proposal.
            var merged = (tools.jackson.databind.node.ObjectNode) stored.deepCopy();
            merged.put("referencesOnRequest", true);
            var fields = data.path("metadata").path("fields").path("referencesOnRequest");
            if (fields.isObject() && merged.path("metadata").path("fields").isObject())
                ((tools.jackson.databind.node.ObjectNode) merged.path("metadata").path("fields"))
                        .set("referencesOnRequest", fields);
            jdbc.update(
                    "UPDATE \"CANDIDATE\".\"PROPOSALS\" SET \"DATA\"=?::jsonb WHERE \"ID\"=?",
                    merged.toString(),
                    row.get("ID"));
            return true;
        }
        jdbc.update(
                "INSERT INTO \"CANDIDATE\".\"PROPOSALS\" (\"ID\",\"CANDIDATE_ID\",\"RESULT_ID\",\"DOCUMENT_ID\",\"DATA\",\"KIND\") VALUES (?,?,?,?,?::jsonb,'PERSONAL_INFO')",
                UUID.randomUUID(),
                id,
                result.id(),
                result.documentId(),
                data.toString());
        return true;
    }

    public void extensions(long id, String value) {
        jdbc.update(
                "UPDATE \"CANDIDATE\".\"PROFILES\" SET \"EXTENSIONS\"=\"EXTENSIONS\" || ?::jsonb WHERE \"CANDIDATE_ID\"=?",
                value,
                id);
    }

    public void ledger(CompletedMappings.Result result, Long candidate, String status) {
        ledger(result, candidate, status, null);
    }

    public void ledger(
            CompletedMappings.Result result, Long candidate, String status, String reason) {
        var reasons =
                java.util.Set.of(
                        "UNSUPPORTED_MAPPING_VERSION",
                        "UNSUPPORTED_MAPPING_QUALITY",
                        "MAPPING_SOURCE_MISMATCH",
                        "INVALID_MAPPING_ENVELOPE",
                        "NO_USABLE_FIELDS");
        if ("SKIPPED".equals(status) ? reason == null || !reasons.contains(reason) : reason != null)
            throw new IllegalArgumentException("Invalid publication reason");
        jdbc.update(
                "INSERT INTO \"CANDIDATE\".\"PUBLICATIONS\" (\"RESULT_ID\",\"CANDIDATE_ID\",\"DOCUMENT_ID\",\"EXTRACTION_ID\",\"CONFIG_ID\",\"STATUS\",\"REASON_CODE\") VALUES (?,?,?,?,?,?,?)",
                result.id(),
                candidate,
                result.documentId(),
                result.extractionId(),
                result.configId(),
                status,
                reason);
    }

    public PublicationCursor lockCursor() {
        return jdbc.queryForObject(
                "SELECT \"AFTER_ID\",\"UPPER_ID\" FROM \"CANDIDATE\".\"PUBLICATION_SETTINGS\" WHERE \"ID\"=1 FOR UPDATE",
                (rs, n) -> new PublicationCursor(rs.getLong(1), (Long) rs.getObject(2)));
    }

    public void cursor(long after, Long upper) {
        jdbc.update(
                "UPDATE \"CANDIDATE\".\"PUBLICATION_SETTINGS\" SET \"AFTER_ID\"=?,\"UPPER_ID\"=? WHERE \"ID\"=1",
                after,
                upper);
    }
}
