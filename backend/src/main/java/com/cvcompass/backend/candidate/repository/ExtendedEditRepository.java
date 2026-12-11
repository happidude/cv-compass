package com.cvcompass.backend.candidate.repository;

import com.cvcompass.backend.candidate.dto.ExtendedSection;
import com.cvcompass.backend.candidate.dto.ExtendedValues;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import tools.jackson.databind.ObjectMapper;

/** HR edits of the V18 extended tables; every statement is scoped to the owning candidate. */
@Repository
public class ExtendedEditRepository {
    private static final String TOUCH = "\"UPDATED_AT\"=CURRENT_TIMESTAMP";
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;

    public ExtendedEditRepository(JdbcTemplate jdbc, ObjectMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    /** Soft delete as an HR tombstone; returns 0 when the row is absent, deleted or foreign. */
    public int delete(ExtendedSection section, long candidateId, long id) {
        return jdbc.update(
                "UPDATE \"CANDIDATE\".\""
                        + section.table
                        + "\" SET \"DELETED\"=true,\"STATE\"='EDITED',\"ORIGIN\"='USER',"
                        + (section == ExtendedSection.LINKS ? "\"SOURCE\"=NULL," : "")
                        + TOUCH
                        + " WHERE \"ID\"=? AND \"CANDIDATE_ID\"=? AND NOT \"DELETED\""
                        + liveParent(section),
                id,
                candidateId);
    }

    public int confirm(ExtendedSection section, long candidateId, long id) {
        return jdbc.update(
                "UPDATE \"CANDIDATE\".\""
                        + section.table
                        + "\" SET \"STATE\"='CONFIRMED',"
                        + TOUCH
                        + " WHERE \"ID\"=? AND \"CANDIDATE_ID\"=? AND NOT \"DELETED\""
                        + liveParent(section),
                id,
                candidateId);
    }

    public Optional<ExtendedValues> find(ExtendedSection section, long candidateId, long id) {
        var products = section == ExtendedSection.PRODUCTS;
        int n = section.columns.size();
        return jdbc
                .query(
                        "SELECT \"EVIDENCE\"::text,"
                                + (products ? "\"EXPERIENCE_ID\"," : "")
                                + "\""
                                + String.join("\",\"", section.columns)
                                + "\" FROM \"CANDIDATE\".\""
                                + section.table
                                + "\" WHERE \"ID\"=? AND \"CANDIDATE_ID\"=? AND NOT \"DELETED\""
                                + liveParent(section),
                        (rs, row) -> {
                            int offset = products ? 3 : 2;
                            var values = new ArrayList<Object>();
                            for (int i = 0; i < n; i++) values.add(rs.getObject(offset + i));
                            return new ExtendedValues(
                                    values,
                                    products ? rs.getObject(2, UUID.class) : null,
                                    json.readTree(rs.getString(1)));
                        },
                        id,
                        candidateId)
                .stream()
                .findFirst();
    }

    /** A product is only editable while its position is not deleted. */
    private static String liveParent(ExtendedSection section) {
        return section == ExtendedSection.PRODUCTS
                ? " AND EXISTS (SELECT 1 FROM \"CANDIDATE\".\"EXPERIENCES\" e WHERE e.\"ID\"=\"EXPERIENCE_PRODUCTS\".\"EXPERIENCE_ID\" AND NOT e.\"DELETED\")"
                : "";
    }

    public void update(ExtendedSection section, long id, ExtendedValues row) {
        var sets = new ArrayList<String>();
        var args = new ArrayList<Object>();
        if (section == ExtendedSection.PRODUCTS) {
            sets.add("\"EXPERIENCE_ID\"=?");
            args.add(row.experienceId());
        }
        for (int i = 0; i < section.columns.size(); i++) {
            sets.add("\"" + section.columns.get(i) + "\"=?");
            args.add(row.values().get(i));
        }
        args.add(row.evidence().toString());
        args.add(id);
        jdbc.update(
                "UPDATE \"CANDIDATE\".\""
                        + section.table
                        + "\" SET "
                        + String.join(",", sets)
                        + ",\"EVIDENCE\"=?::jsonb,\"STATE\"='EDITED',\"ORIGIN\"='USER',"
                        + TOUCH
                        + " WHERE \"ID\"=?",
                args.toArray());
    }

    /** Manual row: no document, result or evidence. */
    public void insert(ExtendedSection section, long candidateId, ExtendedValues row) {
        var columns = new ArrayList<>(section.columns);
        var args = new ArrayList<Object>(List.of(candidateId));
        if (section == ExtendedSection.PRODUCTS) {
            columns.addFirst("EXPERIENCE_ID");
            args.add(row.experienceId());
        }
        args.addAll(row.values());
        jdbc.update(
                "INSERT INTO \"CANDIDATE\".\""
                        + section.table
                        + "\" (\"CANDIDATE_ID\",\"STATE\",\"ORIGIN\",\"EVIDENCE\",\""
                        + String.join("\",\"", columns)
                        + "\") VALUES (?,'EDITED','USER','{}'::jsonb"
                        + ",?".repeat(columns.size())
                        + ")",
                args.toArray());
    }
}
