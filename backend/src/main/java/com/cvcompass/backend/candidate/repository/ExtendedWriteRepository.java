package com.cvcompass.backend.candidate.repository;

import com.cvcompass.backend.candidate.dto.ExtendedDraft;
import com.cvcompass.backend.candidate.dto.ExtendedSection;
import com.cvcompass.backend.candidate.dto.ExtendedStoredRow;
import com.cvcompass.backend.candidate.mapping.ExtendedKeys;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import tools.jackson.databind.JsonNode;

/** Writes the V18 extended tables during publication and proposal acceptance. */
@Repository
public class ExtendedWriteRepository {
    private final JdbcTemplate jdbc;

    public ExtendedWriteRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** All rows of a keyed section (deleted included), for supersede/tombstone decisions. */
    public List<ExtendedStoredRow> rows(ExtendedSection section, long candidateId) {
        String keyColumns =
                switch (section) {
                    case SKILLS, CERTIFICATES -> "\"NAME_FOLDED\"";
                    case REFERENCES ->
                            "\"NAME_FOLDED\",\"TITLE_FOLDED\",\"COMPANY_FOLDED\",\"EMAIL\",\"PHONE\"";
                    case ACHIEVEMENTS -> "\"KIND\",\"NAME_FOLDED\"";
                    case SALARIES -> "\"KIND\"";
                    case LINKS -> "\"URL_NORMALIZED\"";
                    case LANGUAGES -> "\"LANGUAGE_CODE\",\"LANGUAGE_FOLDED\"";
                    case EDUCATION ->
                            "\"SCHOOL_FOLDED\",\"DEGREE_LEVEL\",\"MAJOR_FOLDED\",\"START_DATE\",\"END_DATE\"";
                    default ->
                            throw new IllegalArgumentException("ExtendedSection has no keyed rows");
                };
        return jdbc.query(
                "SELECT \"ID\",\"DOCUMENT_ID\",\"DELETED\",\"ORIGIN\"<>'MAPPING' OR \"STATE\"<>'UNVERIFIED',"
                        + "\"DELETED\" AND (\"ORIGIN\"='USER' OR \"STATE\"<>'UNVERIFIED'),"
                        + keyColumns
                        + " FROM \"CANDIDATE\".\""
                        + section.table
                        + "\" WHERE \"CANDIDATE_ID\"=?",
                (rs, n) ->
                        new ExtendedStoredRow(
                                rs.getLong(1),
                                (Long) rs.getObject(2),
                                rs.getBoolean(3),
                                rs.getBoolean(4),
                                rs.getBoolean(5),
                                switch (section) {
                                    case LANGUAGES ->
                                            ExtendedKeys.language(rs.getString(6), rs.getString(7));
                                    case EDUCATION ->
                                            ExtendedKeys.education(
                                                    rs.getString(6),
                                                    rs.getString(7),
                                                    rs.getString(8),
                                                    date(rs.getObject(9, LocalDate.class)),
                                                    date(rs.getObject(10, LocalDate.class)));
                                    case REFERENCES ->
                                            ExtendedKeys.reference(
                                                    rs.getString(6),
                                                    rs.getString(7),
                                                    rs.getString(8),
                                                    rs.getString(9),
                                                    rs.getString(10));
                                    case ACHIEVEMENTS ->
                                            ExtendedKeys.achievement(
                                                    rs.getString(6), rs.getString(7));
                                    case SALARIES, LINKS -> ExtendedKeys.single(rs.getString(6));
                                    default -> ExtendedKeys.name(rs.getString(6));
                                }),
                candidateId);
    }

    /** DATA of every OPEN EXTENDED proposal of the candidate for the section. */
    public List<String> openProposals(long candidateId, ExtendedSection section) {
        return jdbc.queryForList(
                "SELECT \"DATA\"::text FROM \"CANDIDATE\".\"PROPOSALS\" WHERE \"CANDIDATE_ID\"=? AND \"KIND\"='EXTENDED' AND \"STATUS\"='OPEN' AND \"DATA\"->>'section'=?",
                String.class,
                candidateId,
                section.body);
    }

    public void proposeExtended(long candidateId, long resultId, long documentId, JsonNode data) {
        jdbc.update(
                "INSERT INTO \"CANDIDATE\".\"PROPOSALS\" (\"ID\",\"CANDIDATE_ID\",\"RESULT_ID\",\"DOCUMENT_ID\",\"DATA\",\"KIND\") VALUES (?,?,?,?,?::jsonb,'EXTENDED')",
                UUID.randomUUID(),
                candidateId,
                resultId,
                documentId,
                data.toString());
    }

    public void supersede(ExtendedSection section, Collection<?> ids) {
        if (ids.isEmpty()) return;
        jdbc.update(
                "UPDATE \"CANDIDATE\".\""
                        + section.table
                        + "\" SET \"DELETED\"=true WHERE \""
                        + (section == ExtendedSection.PRODUCTS ? "EXPERIENCE_ID" : "ID")
                        + "\" IN ("
                        + "?,".repeat(ids.size() - 1)
                        + "?) AND NOT \"DELETED\"",
                ids.toArray());
    }

    /** Inserts one mapping-origin row; a product needs its position, others pass null. */
    public void insert(
            ExtendedSection section,
            long candidateId,
            ExtendedDraft item,
            String state,
            long documentId,
            long resultId,
            UUID position) {
        var columns = new ArrayList<>(section.columns);
        var args = new ArrayList<Object>(List.of(candidateId, state, documentId, resultId));
        args.add(item.evidence() == null ? "{}" : item.evidence().toString());
        if (position != null) {
            columns.addFirst("EXPERIENCE_ID");
            args.add(position);
        }
        args.addAll(item.values());
        jdbc.update(
                "INSERT INTO \"CANDIDATE\".\""
                        + section.table
                        + "\" (\"CANDIDATE_ID\",\"STATE\",\"ORIGIN\",\"DOCUMENT_ID\",\"RESULT_ID\",\"EVIDENCE\",\""
                        + String.join("\",\"", columns)
                        + "\") VALUES (?,?,'MAPPING',?,?,?::jsonb"
                        + ",?".repeat(columns.size())
                        + (section == ExtendedSection.PRODUCTS ? ") ON CONFLICT DO NOTHING" : ")"),
                args.toArray());
    }

    private static String date(LocalDate date) {
        return date == null ? null : date.toString();
    }
}
