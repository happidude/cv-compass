package com.cvcompass.backend;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.cvcompass.backend.mapping.api.DomainLabels;
import com.cvcompass.backend.mapping.api.DomainLabels.Entry;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;

class StructuredExtractionSchemaMigrationIntegrationTests {
    private static final List<String> TABLES =
            List.of("EXPERIENCE_PRODUCTS", "SKILLS", "EDUCATIONS", "LANGUAGES", "CERTIFICATES");
    private static IsolatedPostgresSchema database;
    private static SingleConnectionDataSource source;
    private static JdbcTemplate jdbc;
    private static long candidate;
    private static long otherCandidate;
    private static long document;
    private static long otherDocument;
    private static long result;
    private static long extraction;
    private static long config;
    private static UUID experience;
    private static int sequence;

    @BeforeAll
    static void migrateAndCreateSyntheticSources() throws Exception {
        database = new IsolatedPostgresSchema();
        Map<String, Object> properties = new HashMap<>();
        database.configure((name, supplier) -> properties.put(name, supplier.get()));
        var plain =
                new DriverManagerDataSource(
                        database.jdbcUrl(),
                        properties.get("spring.datasource.username").toString(),
                        properties.get("spring.datasource.password").toString());
        Flyway.configure().dataSource(plain).target("17").load().migrate();
        var flyway = Flyway.configure().dataSource(plain).target("18").load();
        assertThat(flyway.migrate().migrationsExecuted).isEqualTo(1);
        flyway.validate();
        assertThat(flyway.info().current().getVersion().getVersion()).isEqualTo("18");
        // Autocommit keeps rejected statements independent of subsequent constraint checks.
        source = new SingleConnectionDataSource(plain.getConnection(), true);
        jdbc = new JdbcTemplate(source);
        candidate = candidate();
        otherCandidate = candidate();
        document = document("a");
        otherDocument = document("b");
        long processing =
                jdbc.queryForObject(
                        "INSERT INTO \"INGESTION\".\"PROCESSING_JOBS\" (\"CV_DOCUMENT_ID\",\"STATUS\") VALUES (?,'COMPLETED') RETURNING \"ID\"",
                        Long.class,
                        document);
        extraction =
                jdbc.queryForObject(
                        "INSERT INTO \"INGESTION\".\"EXTRACTIONS\" (\"CV_DOCUMENT_ID\",\"PROCESSING_JOB_ID\",\"RAW_TEXT\",\"STRUCTURED_DATA\",\"EXTRACTION_METHOD\") VALUES (?,?,'Synthetic structured text','{}','TEXT_EXTRACTION') RETURNING \"ID\"",
                        Long.class,
                        document,
                        processing);
        config =
                jdbc.queryForObject(
                        "INSERT INTO \"MAPPING\".\"CONFIGS\" (\"REVISION\",\"DEFINITION\") VALUES ('synthetic-structured','{}') RETURNING \"ID\"",
                        Long.class);
        long job =
                jdbc.queryForObject(
                        "INSERT INTO \"MAPPING\".\"JOBS\" (\"EXTRACTION_ID\",\"CONFIG_ID\",\"ENGINE_VERSION\") VALUES (?,?,'synthetic/1.0') RETURNING \"ID\"",
                        Long.class,
                        extraction,
                        config);
        result =
                jdbc.queryForObject(
                        "INSERT INTO \"MAPPING\".\"RESULTS\" (\"JOB_ID\",\"SCHEMA_VERSION\",\"QUALITY\",\"DIGEST\",\"RESULT\") VALUES (?,4,'NEEDS_REVIEW',?,'{}') RETURNING \"ID\"",
                        Long.class,
                        job,
                        "c".repeat(64));
        jdbc.update(
                "INSERT INTO \"CANDIDATE\".\"PUBLICATIONS\" (\"RESULT_ID\",\"CANDIDATE_ID\",\"DOCUMENT_ID\",\"EXTRACTION_ID\",\"CONFIG_ID\",\"STATUS\") VALUES (?,?,?,?,?,'PUBLISHED')",
                result,
                candidate,
                document,
                extraction,
                config);
        experience = experience();
    }

    @AfterAll
    static void cleanup() throws Exception {
        if (source != null) source.destroy();
        if (database != null) database.close();
    }

    @Test
    void domainSeedMatchesEveryJavaEntryInBothDirections() {
        var entries =
                jdbc.query(
                        "SELECT \"CODE\",\"LABEL_VI\" FROM \"CATALOG\".\"TAXONOMY_CODES\" WHERE \"KIND\"='DOMAIN'",
                        (rs, row) -> new Entry(rs.getString(1), rs.getString(2)));
        assertThat(entries).containsExactlyInAnyOrderElementsOf(DomainLabels.entries());
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM \"CATALOG\".\"TAXONOMY_CODES\" WHERE \"KIND\"='DOMAIN' AND \"TAXONOMY_VERSION\"='domain-v0' AND \"ACTIVE\"",
                                Integer.class))
                .isEqualTo(27);
        assertThatThrownBy(
                        () ->
                                jdbc.update(
                                        "INSERT INTO \"CATALOG\".\"TAXONOMY_CODES\" VALUES ('INVALID','SYNTHETIC','Mẫu','synthetic',true)"))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("CK_TAXONOMY_CODES_KIND");
    }

    @Test
    void tablesHaveAllCommentsDefaultsIdentityAndOnlyApprovedIndexes() {
        for (String table : TABLES) {
            String qualified = qualified(table);
            assertThat(
                            jdbc.queryForObject(
                                    "SELECT obj_description(?::regclass,'pg_class')",
                                    String.class,
                                    qualified))
                    .isNotBlank();
            assertThat(
                            jdbc.queryForList(
                                    "SELECT attname FROM pg_attribute WHERE attrelid=?::regclass AND attnum>0 AND NOT attisdropped AND NULLIF(btrim(col_description(attrelid,attnum)),'') IS NULL",
                                    String.class,
                                    qualified))
                    .as(table)
                    .isEmpty();
            assertThat(
                            jdbc.queryForObject(
                                    "SELECT col_description(?::regclass,attnum) FROM pg_attribute WHERE attrelid=?::regclass AND attname='EVIDENCE'",
                                    String.class,
                                    qualified,
                                    qualified))
                    .contains("{extractionId,page,start,end,text}");
            assertThat(
                            jdbc.queryForObject(
                                    "SELECT is_identity || ':' || identity_generation FROM information_schema.columns WHERE table_schema='CANDIDATE' AND table_name=? AND column_name='ID'",
                                    String.class,
                                    table))
                    .isEqualTo("YES:ALWAYS");
            assertThat(
                            jdbc.queryForObject(
                                    "SELECT indexdef FROM pg_indexes WHERE schemaname='CANDIDATE' AND indexname=?",
                                    String.class,
                                    "IX_" + table + "_CANDIDATE_DOCUMENT"))
                    .contains("(\"CANDIDATE_ID\", \"DOCUMENT_ID\")");
            assertThat(
                            jdbc.queryForList(
                                    "SELECT indexdef FROM pg_indexes WHERE schemaname='CANDIDATE' AND tablename=?",
                                    String.class,
                                    table))
                    .allSatisfy(index -> assertThat(index).contains("USING btree"));
            long id = insert(table, valid(table));
            assertThat(
                            jdbc.queryForObject(
                                    "SELECT \"EVIDENCE\"='{}'::jsonb AND NOT \"DELETED\" AND \"CREATED_AT\" IS NOT NULL AND \"UPDATED_AT\" IS NOT NULL FROM "
                                            + qualified
                                            + " WHERE \"ID\"=?",
                                    Boolean.class,
                                    id))
                    .isTrue();
        }
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM pg_indexes WHERE schemaname='CANDIDATE' AND tablename='EDUCATIONS' AND indexdef LIKE 'CREATE UNIQUE INDEX%'",
                                Integer.class))
                .isEqualTo(1);
    }

    @Test
    void sharedChecksAndForeignKeysRejectInvalidValuesForEveryTable() {
        for (String table : TABLES) {
            var row = valid(table);
            for (String evidence :
                    List.of("'[]'::jsonb", "'null'::jsonb", "'1'::jsonb", "'true'::jsonb")) {
                rejected(table, row, "EVIDENCE", evidence, "CK_" + table + "_EVIDENCE");
            }
            rejected(table, row, "STATE", "'INVALID'", "CK_" + table + "_STATE");
            rejected(table, row, "ORIGIN", "'INVALID'", "CK_" + table + "_ORIGIN");
            var mapping = with(row, "ORIGIN", "'MAPPING'");
            rejected(table, mapping, "DOCUMENT_ID", "NULL", "CK_" + table + "_MAPPING_SOURCE");
            rejected(
                    table,
                    with(mapping, "RESULT_ID", Long.toString(result)),
                    "DOCUMENT_ID",
                    "NULL",
                    "CK_" + table + "_MAPPING_SOURCE");
            rejected(
                    table,
                    with(mapping, "DOCUMENT_ID", Long.toString(document)),
                    "RESULT_ID",
                    "NULL",
                    "CK_" + table + "_MAPPING_SOURCE");
            insert(
                    table,
                    with(
                            with(mapping, "DOCUMENT_ID", Long.toString(document)),
                            "RESULT_ID",
                            Long.toString(result)));
            rejected(table, valid(table), "CANDIDATE_ID", "-1", "FK_" + table + "_CANDIDATE");
            rejected(table, valid(table), "DOCUMENT_ID", "-1", "FK_" + table + "_DOCUMENT");
            rejected(table, valid(table), "RESULT_ID", "-1", "FK_" + table + "_RESULT");
            for (String state : List.of("UNVERIFIED", "CONFIRMED", "EDITED")) {
                insert(table, with(valid(table), "STATE", "'" + state + "'"));
            }
            for (String column :
                    List.of(
                            "CANDIDATE_ID",
                            "EVIDENCE",
                            "STATE",
                            "ORIGIN",
                            "DELETED",
                            "CREATED_AT",
                            "UPDATED_AT")) {
                rejected(table, row, column, "NULL", column);
            }
        }
    }

    @Test
    void rawTextMustContainNonWhitespaceAndFoldedPairsMustAgree() {
        for (String table : TABLES) {
            var rawColumns =
                    switch (table) {
                        case "EXPERIENCE_PRODUCTS" -> List.of("NAME_RAW", "CLIENT_RAW");
                        case "SKILLS" -> List.of("NAME_RAW");
                        case "EDUCATIONS" -> List.of("SCHOOL_RAW", "DEGREE_RAW", "MAJOR_RAW");
                        case "LANGUAGES" -> List.of("LANGUAGE_RAW", "LEVEL_RAW");
                        default -> List.of("NAME_RAW", "ISSUER_RAW");
                    };
            for (String raw : rawColumns) {
                var row = with(valid(table), raw, "'Synthetic'");
                String folded = raw.replace("_RAW", "_FOLDED");
                boolean hasFolded = !List.of("DEGREE_RAW", "LEVEL_RAW", "ISSUER_RAW").contains(raw);
                if (hasFolded) row = with(row, folded, "'synthetic'");
                if (raw.equals("DEGREE_RAW")) row = with(row, "DEGREE_LEVEL", "'OTHER'");
                if (table.equals("EDUCATIONS") && raw.equals("SCHOOL_RAW")) {
                    row =
                            with(
                                    with(row, "DEGREE_RAW", "'Synthetic degree'"),
                                    "DEGREE_LEVEL",
                                    "'OTHER'");
                }
                rejected(table, row, raw, "''", "CK_" + table + "_" + raw);
                rejected(table, row, raw, "E' \\t\\r\\n '", "CK_" + table + "_" + raw);
                if (hasFolded) {
                    String pair = "CK_" + table + "_" + raw.replace("_RAW", "") + "_PAIR";
                    boolean required = !table.equals("EDUCATIONS") && !raw.equals("CLIENT_RAW");
                    rejected(table, row, raw, "NULL", required ? raw : pair);
                    rejected(table, row, folded, "NULL", required ? folded : pair);
                }
            }
        }
    }

    @Test
    void productDomainAndExperienceConstraintsAreEnforced() {
        var row = valid("EXPERIENCE_PRODUCTS");
        rejected(
                "EXPERIENCE_PRODUCTS",
                row,
                "EXPERIENCE_ID",
                "'" + UUID.randomUUID() + "'::uuid",
                "FK_EXPERIENCE_PRODUCTS_EXPERIENCE");
        rejected("EXPERIENCE_PRODUCTS", row, "EXPERIENCE_ID", "NULL", "EXPERIENCE_ID");
        rejected(
                "EXPERIENCE_PRODUCTS",
                row,
                "DOMAIN_CODE",
                "'MISSING'",
                "FK_EXPERIENCE_PRODUCTS_DOMAIN");
        jdbc.update(
                "INSERT INTO \"CATALOG\".\"TAXONOMY_CODES\" VALUES ('SCOPE','SYNTHETIC_ONLY','Mẫu','synthetic',true)");
        rejected(
                "EXPERIENCE_PRODUCTS",
                row,
                "DOMAIN_CODE",
                "'SYNTHETIC_ONLY'",
                "FK_EXPERIENCE_PRODUCTS_DOMAIN");
        rejected(
                "EXPERIENCE_PRODUCTS",
                row,
                "DOMAIN_CODE",
                "'OTHER'",
                "CK_EXPERIENCE_PRODUCTS_DOMAIN_OTHER");
        rejected(
                "EXPERIENCE_PRODUCTS",
                row,
                "DOMAIN_OTHER_LABEL",
                "'Synthetic'",
                "CK_EXPERIENCE_PRODUCTS_DOMAIN_OTHER");
        rejected(
                "EXPERIENCE_PRODUCTS",
                with(row, "DOMAIN_CODE", "'BANKING'"),
                "DOMAIN_OTHER_LABEL",
                "'Synthetic'",
                "CK_EXPERIENCE_PRODUCTS_DOMAIN_OTHER");
        for (var entry : DomainLabels.entries()) {
            var domain =
                    with(valid("EXPERIENCE_PRODUCTS"), "DOMAIN_CODE", "'" + entry.code() + "'");
            if (entry.code().equals("OTHER")) domain = with(domain, "DOMAIN_OTHER_LABEL", "'Mẫu'");
            long id = insert("EXPERIENCE_PRODUCTS", domain);
            assertThat(
                            jdbc.queryForObject(
                                    "SELECT \"DOMAIN_KIND\" FROM \"CANDIDATE\".\"EXPERIENCE_PRODUCTS\" WHERE \"ID\"=?",
                                    String.class,
                                    id))
                    .isEqualTo("DOMAIN");
        }
    }

    @Test
    void educationRequiresSchoolOrDegreeAndValidPairedDates() {
        var row = valid("EDUCATIONS");
        rejected(
                "EDUCATIONS",
                with(row, "SCHOOL_FOLDED", "NULL"),
                "SCHOOL_RAW",
                "NULL",
                "CK_EDUCATIONS_SCHOOL_OR_DEGREE");
        rejected(
                "EDUCATIONS", row, "DEGREE_RAW", "'Synthetic degree'", "CK_EDUCATIONS_DEGREE_PAIR");
        rejected("EDUCATIONS", row, "DEGREE_LEVEL", "'MASTER'", "CK_EDUCATIONS_DEGREE_PAIR");
        rejected(
                "EDUCATIONS",
                with(row, "DEGREE_RAW", "'Synthetic degree'"),
                "DEGREE_LEVEL",
                "'INVALID'",
                "CK_EDUCATIONS_DEGREE_LEVEL");
        for (String level :
                List.of(
                        "VOCATIONAL",
                        "COLLEGE",
                        "ASSOCIATE",
                        "BACHELOR",
                        "ENGINEER",
                        "MASTER",
                        "MBA",
                        "DOCTOR",
                        "OTHER")) {
            var degreeOnly =
                    with(with(valid("EDUCATIONS"), "SCHOOL_RAW", "NULL"), "SCHOOL_FOLDED", "NULL");
            insert(
                    "EDUCATIONS",
                    with(
                            with(degreeOnly, "DEGREE_RAW", "'Synthetic degree'"),
                            "DEGREE_LEVEL",
                            "'" + level + "'"));
        }
        for (String side : List.of("START", "END")) {
            rejected(
                    "EDUCATIONS",
                    row,
                    side + "_DATE",
                    "'2020-01-01'",
                    "CK_EDUCATIONS_" + side + "_PAIR");
            rejected(
                    "EDUCATIONS",
                    row,
                    side + "_PRECISION",
                    "'DAY'",
                    "CK_EDUCATIONS_" + side + "_PAIR");
            rejected(
                    "EDUCATIONS",
                    with(row, side + "_DATE", "'2020-01-01'"),
                    side + "_PRECISION",
                    "'WEEK'",
                    "CK_EDUCATIONS_" + side + "_PRECISION");
            for (String precision : List.of("YEAR", "MONTH", "DAY")) {
                insert(
                        "EDUCATIONS",
                        with(
                                with(valid("EDUCATIONS"), side + "_DATE", "'2020-01-01'"),
                                side + "_PRECISION",
                                "'" + precision + "'"));
            }
        }
        var period =
                with(
                        with(with(row, "START_DATE", "'2020-01-01'"), "START_PRECISION", "'DAY'"),
                        "END_PRECISION",
                        "'DAY'");
        rejected("EDUCATIONS", period, "END_DATE", "'2019-12-31'", "CK_EDUCATIONS_PERIOD");
        insert("EDUCATIONS", with(period, "END_DATE", "'2020-01-01'"));
        insert("EDUCATIONS", with(period, "END_DATE", "'2021-01-01'"));
        insert("EDUCATIONS", row);
        insert("EDUCATIONS", row);
    }

    @Test
    void languageCodesAndCertificateYearsUseApprovedFormatsAndBounds() {
        var language = valid("LANGUAGES");
        for (String code : List.of("EN", "e1", "e", "1a")) {
            rejected("LANGUAGES", language, "LANGUAGE_CODE", "'" + code + "'", "CK_LANGUAGES_CODE");
        }
        long id = insert("LANGUAGES", with(language, "LANGUAGE_CODE", "'en'"));
        assertThat(
                        jdbc.queryForObject(
                                "SELECT \"LANGUAGE_KEY\" FROM \"CANDIDATE\".\"LANGUAGES\" WHERE \"ID\"=?",
                                String.class,
                                id))
                .isEqualTo("en");
        id = insert("LANGUAGES", valid("LANGUAGES"));
        assertThat(
                        jdbc.queryForObject(
                                "SELECT \"LANGUAGE_KEY\"=\"LANGUAGE_FOLDED\" FROM \"CANDIDATE\".\"LANGUAGES\" WHERE \"ID\"=?",
                                Boolean.class,
                                id))
                .isTrue();
        var certificate = valid("CERTIFICATES");
        for (String year : List.of("1949", "2101")) {
            rejected("CERTIFICATES", certificate, "YEAR", year, "CK_CERTIFICATES_YEAR");
        }
        insert("CERTIFICATES", with(valid("CERTIFICATES"), "YEAR", "1950"));
        insert("CERTIFICATES", with(valid("CERTIFICATES"), "YEAR", "2100"));
    }

    @Test
    void activeKeysAreUniquePerDocumentIncludingNullAndAllowDeletedRows() {
        for (String table : List.of("SKILLS", "LANGUAGES", "CERTIFICATES")) {
            for (String documentId : List.of("NULL", Long.toString(document))) {
                var row = with(valid(table), "DOCUMENT_ID", documentId);
                long id = insert(table, row);
                duplicate(table, row);
                insert(table, with(row, "DOCUMENT_ID", Long.toString(otherDocument)));
                insert(table, with(row, "CANDIDATE_ID", Long.toString(otherCandidate)));
                insert(table, with(row, "DELETED", "true"));
                jdbc.update(
                        "UPDATE " + qualified(table) + " SET \"DELETED\"=true WHERE \"ID\"=?", id);
                insert(table, row);
            }
        }
        var product = valid("EXPERIENCE_PRODUCTS");
        long id = insert("EXPERIENCE_PRODUCTS", product);
        duplicate("EXPERIENCE_PRODUCTS", product);
        var otherSource = with(product, "DOCUMENT_ID", Long.toString(otherDocument));
        duplicate("EXPERIENCE_PRODUCTS", otherSource);
        insert(
                "EXPERIENCE_PRODUCTS",
                with(product, "EXPERIENCE_ID", "'" + experience() + "'::uuid"));
        insert("EXPERIENCE_PRODUCTS", with(product, "DELETED", "true"));
        jdbc.update(
                "UPDATE \"CANDIDATE\".\"EXPERIENCE_PRODUCTS\" SET \"DELETED\"=true WHERE \"ID\"=?",
                id);
        insert("EXPERIENCE_PRODUCTS", product);
        var language = with(valid("LANGUAGES"), "LANGUAGE_CODE", "'vi'");
        insert("LANGUAGES", language);
        duplicate(
                "LANGUAGES",
                with(
                        with(language, "LANGUAGE_RAW", "'Synthetic alias'"),
                        "LANGUAGE_FOLDED",
                        "'synthetic alias'"));
    }

    @Test
    void resultsAdmitFourAndProposalsAdmitExtendedWhileRejectingUnknownValues() {
        for (int version : List.of(1, 2, 3, 4)) {
            long id = mappingResult(version);
            assertThat(
                            jdbc.queryForObject(
                                    "SELECT \"SCHEMA_VERSION\" FROM \"MAPPING\".\"RESULTS\" WHERE \"ID\"=?",
                                    Integer.class,
                                    id))
                    .isEqualTo(version);
        }
        assertThatThrownBy(() -> mappingResult(5))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("CK_MAPPING_RESULT_SCHEMA");
        for (String kind : List.of("EXPERIENCE", "PERSONAL_INFO", "EXTENDED")) {
            assertThat(
                            jdbc.update(
                                    "INSERT INTO \"CANDIDATE\".\"PROPOSALS\" (\"ID\",\"CANDIDATE_ID\",\"RESULT_ID\",\"DOCUMENT_ID\",\"DATA\",\"KIND\") VALUES (?,?,?,?,'{}',?)",
                                    UUID.randomUUID(),
                                    candidate,
                                    result,
                                    document,
                                    kind))
                    .isEqualTo(1);
        }
        assertThatThrownBy(
                        () ->
                                jdbc.update(
                                        "INSERT INTO \"CANDIDATE\".\"PROPOSALS\" (\"ID\",\"CANDIDATE_ID\",\"RESULT_ID\",\"DOCUMENT_ID\",\"DATA\",\"KIND\") VALUES (?,?,?,?,'{}','INVALID')",
                                        UUID.randomUUID(),
                                        candidate,
                                        result,
                                        document))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("CK_CANDIDATE_PROPOSALS_KIND");
    }

    private static long mappingResult(int version) {
        long job =
                jdbc.queryForObject(
                        "INSERT INTO \"MAPPING\".\"JOBS\" (\"EXTRACTION_ID\",\"CONFIG_ID\",\"ENGINE_VERSION\") VALUES (?,?,?) RETURNING \"ID\"",
                        Long.class,
                        extraction,
                        config,
                        "synthetic/schema-" + version);
        return jdbc.queryForObject(
                "INSERT INTO \"MAPPING\".\"RESULTS\" (\"JOB_ID\",\"SCHEMA_VERSION\",\"QUALITY\",\"DIGEST\",\"RESULT\") VALUES (?,?,'NEEDS_REVIEW',?,'{}') RETURNING \"ID\"",
                Long.class,
                job,
                version,
                "d".repeat(64));
    }

    private static Map<String, String> valid(String table) {
        var row = new LinkedHashMap<String, String>();
        row.put("CANDIDATE_ID", Long.toString(candidate));
        row.put("STATE", "'UNVERIFIED'");
        row.put("ORIGIN", "'USER'");
        String stem =
                switch (table) {
                    case "EDUCATIONS" -> "SCHOOL";
                    case "LANGUAGES" -> "LANGUAGE";
                    default -> "NAME";
                };
        String name = "'Synthetic structured " + ++sequence + "'";
        row.put(stem + "_RAW", name);
        row.put(stem + "_FOLDED", name);
        if (table.equals("EXPERIENCE_PRODUCTS")) {
            row.put("EXPERIENCE_ID", "'" + experience + "'::uuid");
        }
        return row;
    }

    private static Map<String, String> with(Map<String, String> row, String column, String value) {
        var copy = new LinkedHashMap<>(row);
        copy.put(column, value);
        return copy;
    }

    private static String qualified(String table) {
        return "\"CANDIDATE\".\"" + table + "\"";
    }

    private static long insert(String table, Map<String, String> row) {
        return jdbc.queryForObject(
                "INSERT INTO "
                        + qualified(table)
                        + " (\""
                        + String.join("\",\"", row.keySet())
                        + "\") VALUES ("
                        + String.join(",", row.values())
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

    private static long candidate() {
        long id =
                jdbc.queryForObject(
                        "INSERT INTO \"CANDIDATE\".\"CANDIDATES\" (\"FULL_NAME\") VALUES ('Synthetic structured profile') RETURNING \"ID\"",
                        Long.class);
        jdbc.update("INSERT INTO \"CANDIDATE\".\"PROFILES\" (\"CANDIDATE_ID\") VALUES (?)", id);
        return id;
    }

    private static long document(String hashCharacter) {
        return jdbc.queryForObject(
                "INSERT INTO \"INGESTION\".\"DOCUMENTS\" (\"ORIGINAL_FILENAME\",\"STORAGE_PATH\",\"FILE_SIZE\",\"MIME_TYPE\",\"SHA256\",\"STATUS\") VALUES ('synthetic.pdf','synthetic.pdf',1,'application/pdf',?,'COMPLETED') RETURNING \"ID\"",
                Long.class,
                hashCharacter.repeat(64));
    }

    private static UUID experience() {
        UUID id = UUID.randomUUID();
        jdbc.update(
                "INSERT INTO \"CANDIDATE\".\"EXPERIENCES\" (\"ID\",\"CANDIDATE_ID\",\"DATA\",\"STATE\",\"ORIGIN\") VALUES (?,?,'{}','UNVERIFIED','USER')",
                id,
                candidate);
        return id;
    }
}
