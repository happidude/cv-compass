package com.cvcompass.backend;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;

class TemplateFieldsSchemaMigrationIntegrationTests {
    private static IsolatedPostgresSchema database;
    private static SingleConnectionDataSource source;
    private static JdbcTemplate jdbc;
    private static long candidate;
    private static long document;
    private static long otherDocument;
    private static long result;

    @BeforeAll
    static void migrate() throws Exception {
        database = new IsolatedPostgresSchema();
        Map<String, Object> properties = new HashMap<>();
        database.configure((name, supplier) -> properties.put(name, supplier.get()));
        var plain =
                new DriverManagerDataSource(
                        database.jdbcUrl(),
                        properties.get("spring.datasource.username").toString(),
                        properties.get("spring.datasource.password").toString());
        Flyway.configure().dataSource(plain).target("20").load().migrate();
        var flyway = Flyway.configure().dataSource(plain).target("21").load();
        assertThat(flyway.migrate().migrationsExecuted).isEqualTo(1);
        flyway.validate();
        source = new SingleConnectionDataSource(plain.getConnection(), true);
        jdbc = new JdbcTemplate(source);
        candidate =
                jdbc.queryForObject(
                        "INSERT INTO \"CANDIDATE\".\"CANDIDATES\" (\"FULL_NAME\") VALUES ('Synthetic template profile') RETURNING \"ID\"",
                        Long.class);
        jdbc.update(
                "INSERT INTO \"CANDIDATE\".\"PROFILES\" (\"CANDIDATE_ID\") VALUES (?)", candidate);
        document = document("a");
        otherDocument = document("b");
        long processing =
                jdbc.queryForObject(
                        "INSERT INTO \"INGESTION\".\"PROCESSING_JOBS\" (\"CV_DOCUMENT_ID\",\"STATUS\") VALUES (?,'COMPLETED') RETURNING \"ID\"",
                        Long.class,
                        document);
        long extraction =
                jdbc.queryForObject(
                        "INSERT INTO \"INGESTION\".\"EXTRACTIONS\" (\"CV_DOCUMENT_ID\",\"PROCESSING_JOB_ID\",\"RAW_TEXT\",\"STRUCTURED_DATA\",\"EXTRACTION_METHOD\") VALUES (?,?,'Synthetic template text','{}','TEXT_EXTRACTION') RETURNING \"ID\"",
                        Long.class,
                        document,
                        processing);
        long config =
                jdbc.queryForObject(
                        "INSERT INTO \"MAPPING\".\"CONFIGS\" (\"REVISION\",\"DEFINITION\") VALUES ('synthetic-template','{}') RETURNING \"ID\"",
                        Long.class);
        long job =
                jdbc.queryForObject(
                        "INSERT INTO \"MAPPING\".\"JOBS\" (\"EXTRACTION_ID\",\"CONFIG_ID\",\"ENGINE_VERSION\") VALUES (?,?,'synthetic/3.0') RETURNING \"ID\"",
                        Long.class,
                        extraction,
                        config);
        result =
                jdbc.queryForObject(
                        "INSERT INTO \"MAPPING\".\"RESULTS\" (\"JOB_ID\",\"SCHEMA_VERSION\",\"QUALITY\",\"DIGEST\",\"RESULT\") VALUES (?,5,'NEEDS_REVIEW',?,'{}') RETURNING \"ID\"",
                        Long.class,
                        job,
                        "d".repeat(64));
    }

    @AfterAll
    static void cleanup() throws Exception {
        if (source != null) source.destroy();
        if (database != null) database.close();
    }

    @Test
    void profilesAndResultsGainNewColumnsAndSchemaFive() {
        assertThat(
                        jdbc.queryForObject(
                                "SELECT \"REFERENCES_ON_REQUEST\" FROM \"CANDIDATE\".\"PROFILES\" WHERE \"CANDIDATE_ID\"=?",
                                Boolean.class,
                                candidate))
                .isFalse();
        jdbc.update(
                "UPDATE \"CANDIDATE\".\"PROFILES\" SET \"HOMETOWN_PROVINCE\"='Synthetic province' WHERE \"CANDIDATE_ID\"=?",
                candidate);
        assertThatThrownBy(
                        () ->
                                jdbc.update(
                                        "UPDATE \"CANDIDATE\".\"PROFILES\" SET \"HOMETOWN_PROVINCE\"=? WHERE \"CANDIDATE_ID\"=?",
                                        "x".repeat(65),
                                        candidate))
                .isInstanceOf(DataIntegrityViolationException.class);
        String check =
                jdbc.queryForObject(
                        "SELECT pg_get_constraintdef(oid) FROM pg_constraint WHERE conname='CK_MAPPING_RESULT_SCHEMA'",
                        String.class);
        assertThat(check).contains("5").doesNotContain("6");
    }

    @Test
    void everyNewTableAndColumnHasCommentAndOnlyActiveKeysAreUnique() {
        for (String table : List.of("REFERENCES", "ACHIEVEMENTS", "SALARIES", "LINKS")) {
            assertThat(
                            jdbc.queryForObject(
                                    "SELECT obj_description(?::regclass,'pg_class')",
                                    String.class,
                                    "\"CANDIDATE\".\"" + table + "\""))
                    .isNotBlank();
            assertThat(
                            jdbc.queryForList(
                                    "SELECT attname FROM pg_attribute WHERE attrelid=?::regclass AND attnum>0 AND NOT attisdropped AND NULLIF(btrim(col_description(attrelid,attnum)),'') IS NULL",
                                    String.class,
                                    "\"CANDIDATE\".\"" + table + "\""))
                    .as(table)
                    .isEmpty();
            assertThat(
                            jdbc.queryForObject(
                                    "SELECT count(*) FROM pg_indexes WHERE schemaname='CANDIDATE' AND tablename=? AND indexname='IX_"
                                            + table
                                            + "_CANDIDATE_DOCUMENT'",
                                    Integer.class,
                                    table))
                    .isEqualTo(1);
        }
        assertThat(
                        jdbc.queryForObject(
                                "SELECT indexdef FROM pg_indexes WHERE schemaname='CANDIDATE' AND indexname='IX_REFERENCES_TITLE_TRGM'",
                                String.class))
                .contains("gin_trgm_ops")
                .contains("NOT \"DELETED\"");
    }

    @Test
    void commonChecksRejectInvalidStateOriginEvidenceAndMissingMappingSource() {
        for (String table : List.of("REFERENCES", "ACHIEVEMENTS", "SALARIES", "LINKS")) {
            var row = valid(table);
            rejected(table, row, "STATE", "'BAD'", "CK_" + table + "_STATE");
            rejected(table, row, "ORIGIN", "'BAD'", "CK_" + table + "_ORIGIN");
            rejected(table, row, "EVIDENCE", "'[]'::jsonb", "CK_" + table + "_EVIDENCE");
            rejected(table, row, "ORIGIN", "'MAPPING'", "CK_" + table + "_MAPPING_SOURCE");
            rejected(table, row, "CANDIDATE_ID", "-1", "FK_" + table + "_CANDIDATE");
        }
    }

    @Test
    void referencesRequireSomeValueAndPairedRelationWithKnownCode() {
        var base = valid("REFERENCES");
        assertThat(insert("REFERENCES", base)).isPositive();
        var empty = new HashMap<String, String>();
        empty.put("CANDIDATE_ID", Long.toString(candidate));
        empty.put("STATE", "'UNVERIFIED'");
        empty.put("ORIGIN", "'USER'");
        assertThatThrownBy(() -> insert("REFERENCES", empty))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("CK_REFERENCES_ANY_VALUE");
        insertRaw("REFERENCES", with(empty, "EMAIL", "'ref@example.invalid'"));
        insertRaw("REFERENCES", with(empty, "PHONE", "'0900 000 000'"));
        rejected("REFERENCES", base, "RELATION_RAW", "'Synthetic'", "CK_REFERENCES_RELATION_PAIR");
        rejected("REFERENCES", base, "RELATION_CODE", "'MANAGER'", "CK_REFERENCES_RELATION_PAIR");
        var relation = with(base, "RELATION_RAW", "'Synthetic manager'");
        rejected("REFERENCES", relation, "RELATION_CODE", "'BOSS'", "CK_REFERENCES_RELATION_CODE");
        for (String code :
                List.of(
                        "DIRECT_MANAGER",
                        "MANAGER",
                        "SUBORDINATE",
                        "COLLEAGUE",
                        "CLIENT",
                        "PARTNER",
                        "TEACHER",
                        "FRIEND",
                        "OTHER")) {
            insert("REFERENCES", with(relation, "RELATION_CODE", "'" + code + "'"));
        }
        rejected("REFERENCES", base, "NAME_RAW", "'   '", "CK_REFERENCES_NAME_RAW");
        rejected("REFERENCES", base, "TITLE_FOLDED", "NULL", "CK_REFERENCES_TITLE_PAIR");
        rejected("REFERENCES", base, "EMAIL", "' '", "CK_REFERENCES_EMAIL");
        // No unique key: same person twice is allowed, merged on read.
        insert("REFERENCES", base);
    }

    @Test
    void achievementsValidateKindYearAndUniqueActiveKeyIncludingNullDocument() {
        var row = valid("ACHIEVEMENTS");
        rejected("ACHIEVEMENTS", row, "KIND", "'AWARD'", "CK_ACHIEVEMENTS_KIND");
        rejected("ACHIEVEMENTS", row, "YEAR", "1949", "CK_ACHIEVEMENTS_YEAR");
        rejected("ACHIEVEMENTS", row, "YEAR", "2101", "CK_ACHIEVEMENTS_YEAR");
        rejected("ACHIEVEMENTS", row, "NAME_RAW", "' '", "CK_ACHIEVEMENTS_NAME_RAW");
        rejected(
                "ACHIEVEMENTS", row, "ORGANIZATION_RAW", "' '", "CK_ACHIEVEMENTS_ORGANIZATION_RAW");
        insert("ACHIEVEMENTS", with(row, "NAME_FOLDED", "'no-year'"));
        insert("ACHIEVEMENTS", with(with(row, "YEAR", "1950"), "KIND", "'TRAINING'"));
        insert("ACHIEVEMENTS", with(with(row, "YEAR", "2100"), "NAME_FOLDED", "'other'"));
        for (String documentId : List.of("NULL", Long.toString(document))) {
            var keyed =
                    with(
                            with(row, "DOCUMENT_ID", documentId),
                            "NAME_FOLDED",
                            "'key-" + documentId + "'");
            long id = insert("ACHIEVEMENTS", keyed);
            duplicate("ACHIEVEMENTS", keyed);
            insert("ACHIEVEMENTS", with(keyed, "KIND", "'TRAINING'"));
            insert("ACHIEVEMENTS", with(keyed, "DELETED", "true"));
            jdbc.update(
                    "UPDATE \"CANDIDATE\".\"ACHIEVEMENTS\" SET \"DELETED\"=true WHERE \"ID\"=?",
                    id);
            insert("ACHIEVEMENTS", keyed);
        }
    }

    @Test
    void salariesValidateRangeCurrencyPeriodTaxBasisAndUniqueKindPerDocument() {
        var row = valid("SALARIES");
        assertThat(
                        jdbc.queryForObject(
                                "SELECT \"NEGOTIABLE\" FROM \"CANDIDATE\".\"SALARIES\" WHERE \"ID\"=?",
                                Boolean.class,
                                insert(
                                        "SALARIES",
                                        with(row, "DOCUMENT_ID", Long.toString(otherDocument)))))
                .isFalse();
        rejected("SALARIES", row, "KIND", "'PAST'", "CK_SALARIES_KIND");
        rejected("SALARIES", row, "RAW", "' '", "CK_SALARIES_RAW");
        rejected("SALARIES", row, "MIN_AMOUNT", "-1", "CK_SALARIES_MIN_AMOUNT");
        rejected("SALARIES", row, "MAX_AMOUNT", "-1", "CK_SALARIES_MAX_AMOUNT");
        var range = with(with(row, "MIN_AMOUNT", "20"), "MAX_AMOUNT", "10");
        assertThatThrownBy(() -> insert("SALARIES", range))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("CK_SALARIES_RANGE");
        insert(
                "SALARIES",
                with(
                        with(
                                with(with(row, "MIN_AMOUNT", "10"), "MAX_AMOUNT", "10"),
                                "KIND",
                                "'EXPECTED'"),
                        "DOCUMENT_ID",
                        Long.toString(otherDocument)));
        insert(
                "SALARIES",
                with(
                        with(with(row, "MIN_AMOUNT", "5"), "KIND", "'EXPECTED'"),
                        "DOCUMENT_ID",
                        Long.toString(document("e"))));
        insert(
                "SALARIES",
                with(
                        with(with(row, "MAX_AMOUNT", "5"), "KIND", "'EXPECTED'"),
                        "DOCUMENT_ID",
                        Long.toString(document("f"))));
        for (String bad : List.of("'vnd'", "'VN'", "'V1D'")) {
            rejected("SALARIES", row, "CURRENCY", bad, "CK_SALARIES_CURRENCY");
        }
        rejected("SALARIES", row, "PERIOD", "'WEEK'", "CK_SALARIES_PERIOD");
        rejected("SALARIES", row, "TAX_BASIS", "'TAX'", "CK_SALARIES_TAX_BASIS");
        for (String documentId : List.of("NULL", Long.toString(document))) {
            var keyed = with(row, "DOCUMENT_ID", documentId);
            keyed = with(keyed, "CURRENCY", "'USD'");
            keyed = with(keyed, "PERIOD", "'MONTH'");
            keyed = with(keyed, "TAX_BASIS", "'GROSS'");
            long id = insert("SALARIES", keyed);
            duplicate("SALARIES", keyed);
            insert("SALARIES", with(keyed, "KIND", "'EXPECTED'"));
            jdbc.update(
                    "UPDATE \"CANDIDATE\".\"SALARIES\" SET \"DELETED\"=true WHERE \"ID\"=?", id);
            insert("SALARIES", keyed);
        }
    }

    @Test
    void linksValidateKindSourceLengthAndUniqueNormalizedUrl() {
        var row = valid("LINKS");
        rejected("LINKS", row, "KIND", "'BLOG'", "CK_LINKS_KIND");
        rejected("LINKS", row, "SOURCE", "'PDF'", "CK_LINKS_SOURCE");
        rejected("LINKS", row, "URL_RAW", "' '", "CK_LINKS_URL_RAW");
        rejected(
                "LINKS",
                row,
                "URL_NORMALIZED",
                "'" + "a".repeat(2049) + "'",
                "CK_LINKS_URL_NORMALIZED");
        rejected("LINKS", row, "URL_NORMALIZED", "NULL", "URL_NORMALIZED");
        insert("LINKS", with(row, "URL_NORMALIZED", "'" + "a".repeat(2048) + "'"));
        rejected("LINKS", row, "SOURCE", "'TEXT'", "CK_LINKS_SOURCE_ORIGIN");
        var mapped = with(with(row, "ORIGIN", "'MAPPING'"), "DOCUMENT_ID", Long.toString(document));
        mapped = with(mapped, "RESULT_ID", Long.toString(result));
        rejected("LINKS", mapped, "SOURCE", "NULL", "CK_LINKS_SOURCE_ORIGIN");
        insert(
                "LINKS",
                with(
                        with(mapped, "SOURCE", "'ANNOTATION'"),
                        "URL_NORMALIZED",
                        "'https://example.invalid/x'"));
        insert(
                "LINKS",
                with(
                        with(mapped, "SOURCE", "'TEXT'"),
                        "URL_NORMALIZED",
                        "'https://example.invalid/y'"));
        for (String documentId : List.of("NULL", Long.toString(document))) {
            var keyed =
                    with(
                            with(row, "DOCUMENT_ID", documentId),
                            "URL_NORMALIZED",
                            "'https://example.invalid/k" + documentId + "'");
            long id = insert("LINKS", keyed);
            duplicate("LINKS", keyed);
            insert("LINKS", with(keyed, "DOCUMENT_ID", Long.toString(otherDocument)));
            jdbc.update("UPDATE \"CANDIDATE\".\"LINKS\" SET \"DELETED\"=true WHERE \"ID\"=?", id);
            insert("LINKS", keyed);
        }
    }

    private static Map<String, String> valid(String table) {
        var row = new HashMap<String, String>();
        row.put("CANDIDATE_ID", Long.toString(candidate));
        row.put("STATE", "'UNVERIFIED'");
        row.put("ORIGIN", "'USER'");
        row.put("DOCUMENT_ID", "NULL");
        switch (table) {
            case "REFERENCES" -> {
                row.put("NAME_RAW", "'Synthetic Referee'");
                row.put("NAME_FOLDED", "'synthetic referee'");
                row.put("TITLE_RAW", "'Synthetic Title'");
                row.put("TITLE_FOLDED", "'synthetic title'");
            }
            case "ACHIEVEMENTS" -> {
                row.put("KIND", "'ACHIEVEMENT'");
                row.put("NAME_RAW", "'Synthetic Award'");
                row.put("NAME_FOLDED", "'synthetic award'");
            }
            case "SALARIES" -> {
                row.put("KIND", "'CURRENT'");
                row.put("RAW", "'Synthetic salary'");
            }
            case "LINKS" -> {
                row.put("URL_RAW", "'https://example.invalid/u'");
                row.put("URL_NORMALIZED", "'https://example.invalid/u'");
                row.put("KIND", "'OTHER'");
            }
            default -> throw new IllegalArgumentException(table);
        }
        return row;
    }

    private static Map<String, String> with(Map<String, String> row, String column, String value) {
        var copy = new HashMap<>(row);
        copy.put(column, value);
        return copy;
    }

    private static long insert(String table, Map<String, String> row) {
        return insertRaw(table, row);
    }

    private static long insertRaw(String table, Map<String, String> row) {
        var columns = new java.util.ArrayList<>(row.keySet());
        String names = String.join(",", columns.stream().map(c -> "\"" + c + "\"").toList());
        String values = String.join(",", columns.stream().map(row::get).toList());
        return jdbc.queryForObject(
                "INSERT INTO \"CANDIDATE\".\""
                        + table
                        + "\" ("
                        + names
                        + ") VALUES ("
                        + values
                        + ") RETURNING \"ID\"",
                Long.class);
    }

    private static void rejected(
            String table, Map<String, String> row, String column, String value, String constraint) {
        assertThatThrownBy(() -> insert(table, with(row, column, value)))
                .as(table + "." + column)
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining(constraint);
    }

    private static void duplicate(String table, Map<String, String> row) {
        assertThatThrownBy(() -> insert(table, row))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("UQ_" + table + "_ACTIVE");
    }

    private static long document(String hashCharacter) {
        return jdbc.queryForObject(
                "INSERT INTO \"INGESTION\".\"DOCUMENTS\" (\"ORIGINAL_FILENAME\",\"STORAGE_PATH\",\"FILE_SIZE\",\"MIME_TYPE\",\"SHA256\",\"STATUS\") VALUES ('synthetic.pdf','synthetic.pdf',1,'application/pdf',?,'COMPLETED') RETURNING \"ID\"",
                Long.class,
                hashCharacter.repeat(64));
    }
}
