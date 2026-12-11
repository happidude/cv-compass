package com.cvcompass.backend.candidate.repository;

import com.cvcompass.backend.candidate.dto.ExtendedRow;
import com.cvcompass.backend.mapping.api.DomainLabels;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import tools.jackson.databind.ObjectMapper;

/** Read-only access to the five V18 extended tables; only NOT DELETED rows are returned. */
@Repository
public class ExtendedRepository {
    private static final String COMMON =
            "\"ID\",\"STATE\",\"ORIGIN\",\"DOCUMENT_ID\",\"RESULT_ID\",\"EVIDENCE\"::text";
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;

    public ExtendedRepository(JdbcTemplate jdbc, ObjectMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    public List<ExtendedRow> products(long candidateId) {
        // A product is hidden together with its (soft-deleted) position.
        return read(
                """
                SELECT p."ID",p."STATE",p."ORIGIN",p."DOCUMENT_ID",p."RESULT_ID",p."EVIDENCE"::text,
                       p."EXPERIENCE_ID",p."NAME_RAW",p."CLIENT_RAW",p."DOMAIN_CODE",
                       p."DOMAIN_OTHER_LABEL",p."NAME_FOLDED"
                FROM "CANDIDATE"."EXPERIENCE_PRODUCTS" p
                JOIN "CANDIDATE"."EXPERIENCES" e ON e."ID"=p."EXPERIENCE_ID"
                WHERE p."CANDIDATE_ID"=? AND NOT p."DELETED" AND NOT e."DELETED" ORDER BY p."ID"
                """,
                candidateId,
                rs ->
                        values(
                                "nameRaw", rs.getString(8),
                                "clientRaw", rs.getString(9),
                                "domainCode", rs.getString(10),
                                "domainLabel", DomainLabels.labelOf(rs.getString(10)).orElse(null),
                                "domainOtherLabel", rs.getString(11)),
                rs -> rs.getString(12),
                rs -> rs.getObject(7, UUID.class));
    }

    public List<ExtendedRow> skills(long candidateId) {
        return read(
                select("\"NAME_RAW\",\"NAME_FOLDED\"", "SKILLS"),
                candidateId,
                rs -> values("nameRaw", rs.getString(7)),
                rs -> rs.getString(8),
                null);
    }

    public List<ExtendedRow> certificates(long candidateId) {
        return read(
                select("\"NAME_RAW\",\"NAME_FOLDED\",\"ISSUER_RAW\",\"YEAR\"", "CERTIFICATES"),
                candidateId,
                rs ->
                        values(
                                "nameRaw", rs.getString(7),
                                "issuerRaw", rs.getString(9),
                                "year", rs.getObject(10, Integer.class)),
                rs -> rs.getString(8),
                null);
    }

    public List<ExtendedRow> languages(long candidateId) {
        return read(
                select(
                        "\"LANGUAGE_RAW\",\"LANGUAGE_KEY\",\"LANGUAGE_CODE\",\"LEVEL_RAW\"",
                        "LANGUAGES"),
                candidateId,
                rs ->
                        values(
                                "languageRaw", rs.getString(7),
                                "languageCode", rs.getString(9),
                                "levelRaw", rs.getString(10)),
                rs -> rs.getString(8),
                null);
    }

    public List<ExtendedRow> educations(long candidateId) {
        return read(
                select(
                        "\"SCHOOL_RAW\",\"SCHOOL_FOLDED\",\"DEGREE_RAW\",\"DEGREE_LEVEL\",\"MAJOR_RAW\","
                                + "\"MAJOR_FOLDED\",\"START_DATE\",\"START_PRECISION\",\"END_DATE\","
                                + "\"END_PRECISION\"",
                        "EDUCATIONS"),
                candidateId,
                rs ->
                        values(
                                "schoolRaw", rs.getString(7),
                                "degreeRaw", rs.getString(9),
                                "degreeLevel", rs.getString(10),
                                "majorRaw", rs.getString(11),
                                "startDate", date(rs, 13),
                                "startPrecision", rs.getString(14),
                                "endDate", date(rs, 15),
                                "endPrecision", rs.getString(16)),
                rs ->
                        String.join(
                                "|",
                                nz(rs.getString(8)),
                                nz(rs.getString(10)),
                                nz(rs.getString(12)),
                                nz(date(rs, 13)),
                                nz(date(rs, 15))),
                null);
    }

    private static String select(String columns, String table) {
        return "SELECT "
                + COMMON
                + ","
                + columns
                + " FROM \"CANDIDATE\".\""
                + table
                + "\" WHERE \"CANDIDATE_ID\"=? AND NOT \"DELETED\" ORDER BY \"ID\"";
    }

    private List<ExtendedRow> read(
            String sql,
            long id,
            Extract<Map<String, Object>> values,
            Extract<String> key,
            Extract<UUID> experience) {
        return jdbc.query(
                sql,
                (rs, n) ->
                        new ExtendedRow(
                                rs.getLong(1),
                                rs.getString(2),
                                rs.getString(3),
                                rs.getObject(4, Long.class),
                                rs.getObject(5, Long.class),
                                json.readTree(rs.getString(6)),
                                values.apply(rs),
                                key.apply(rs),
                                experience == null ? null : experience.apply(rs)),
                id);
    }

    private static String date(ResultSet rs, int column) throws SQLException {
        var date = rs.getObject(column, LocalDate.class);
        return date == null ? null : date.toString();
    }

    private static String nz(String value) {
        return value == null ? "" : value;
    }

    private static Map<String, Object> values(Object... pairs) {
        var map = new LinkedHashMap<String, Object>();
        for (int i = 0; i < pairs.length; i += 2) map.put((String) pairs[i], pairs[i + 1]);
        return map;
    }

    @FunctionalInterface
    private interface Extract<T> {
        T apply(ResultSet rs) throws SQLException;
    }
}
