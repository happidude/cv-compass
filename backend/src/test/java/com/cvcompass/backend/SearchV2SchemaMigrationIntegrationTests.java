package com.cvcompass.backend;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.HashMap;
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

class SearchV2SchemaMigrationIntegrationTests {
    private static final List<String> CANDIDATE_COLUMNS =
            List.of(
                    "PROVINCE_CODE",
                    "BIRTH_YEAR",
                    "GENDER",
                    "LANGUAGE_CODES",
                    "NAME_FOLDED",
                    "EMAIL_NORMALIZED",
                    "PHONE_NORMALIZED");
    private static IsolatedPostgresSchema database;
    private static SingleConnectionDataSource source;
    private static JdbcTemplate jdbc;

    @BeforeAll
    static void migrateFromV18AndPreserveExistingIndex() throws Exception {
        database = new IsolatedPostgresSchema();
        Map<String, Object> properties = new HashMap<>();
        database.configure((name, supplier) -> properties.put(name, supplier.get()));
        var plain =
                new DriverManagerDataSource(
                        database.jdbcUrl(),
                        properties.get("spring.datasource.username").toString(),
                        properties.get("spring.datasource.password").toString());
        Flyway.configure().dataSource(plain).target("18").load().migrate();
        // Autocommit isolates each expected constraint violation from subsequent assertions.
        source = new SingleConnectionDataSource(plain.getConnection(), true);
        jdbc = new JdbcTemplate(source);
        long candidate = candidateIndex();
        String before =
                jdbc.queryForObject(
                        "SELECT to_jsonb(i)::text FROM \"SEARCH\".\"CANDIDATE_INDEX\" i WHERE \"CANDIDATE_ID\"=?",
                        String.class,
                        candidate);
        var flyway = Flyway.configure().dataSource(plain).target("19").load();
        assertThat(flyway.migrate().migrationsExecuted).isEqualTo(1);
        flyway.validate();
        assertThat(flyway.info().current().getVersion().getVersion()).isEqualTo("19");
        assertThat(
                        jdbc.queryForObject(
                                "SELECT (to_jsonb(i)-?::text[])::text FROM \"SEARCH\".\"CANDIDATE_INDEX\" i WHERE \"CANDIDATE_ID\"=?",
                                String.class,
                                "{" + String.join(",", CANDIDATE_COLUMNS) + "}",
                                candidate))
                .isEqualTo(before);
        for (String column : CANDIDATE_COLUMNS) {
            assertThat(
                            jdbc.queryForObject(
                                    "SELECT \""
                                            + column
                                            + "\" IS NULL FROM \"SEARCH\".\"CANDIDATE_INDEX\" WHERE \"CANDIDATE_ID\"=?",
                                    Boolean.class,
                                    candidate))
                    .as(column)
                    .isTrue();
        }
        for (String table : List.of("PROVINCES", "PROVINCE_ALIASES")) {
            assertThat(count("\"CATALOG\".\"" + table + "\"")).isZero();
        }
        assertThat(count("\"SEARCH\".\"EXPERIENCE_INDEX\"")).isZero();
        assertThat(count("\"SEARCH\".\"SUGGESTIONS\"")).isZero();
    }

    @AfterAll
    static void cleanup() throws Exception {
        if (source != null) source.destroy();
        if (database != null) database.close();
    }

    @Test
    void provincesRequireTwoDigitUniqueCodesAndFoldedNames() {
        for (String code : List.of("1", "001", "A1", " 1", "")) {
            rejected(
                    "CK_PROVINCES_CODE",
                    "INSERT INTO \"CATALOG\".\"PROVINCES\" VALUES (?,'Synthetic','invalid',true)",
                    code);
        }
        jdbc.update(
                "INSERT INTO \"CATALOG\".\"PROVINCES\" (\"CODE\",\"NAME\",\"NAME_FOLDED\") VALUES ('01','Synthetic province','synthetic province')");
        assertThat(
                        jdbc.queryForObject(
                                "SELECT \"ACTIVE\" FROM \"CATALOG\".\"PROVINCES\" WHERE \"CODE\"='01'",
                                Boolean.class))
                .isTrue();
        rejected(
                "PK_PROVINCES",
                "INSERT INTO \"CATALOG\".\"PROVINCES\" VALUES ('01','Other','other',true)");
        rejected(
                "UQ_PROVINCES_NAME_FOLDED",
                "INSERT INTO \"CATALOG\".\"PROVINCES\" VALUES ('02','Other','synthetic province',true)");
        for (String kind : List.of("NAME", "OLD_NAME", "ALIAS")) {
            jdbc.update(
                    "INSERT INTO \"CATALOG\".\"PROVINCE_ALIASES\" VALUES (?,'01','Synthetic alias',?)",
                    "synthetic " + kind,
                    kind);
        }
        rejected(
                "PK_PROVINCE_ALIASES",
                "INSERT INTO \"CATALOG\".\"PROVINCE_ALIASES\" VALUES ('synthetic NAME','01','Other','ALIAS')");
        rejected(
                "CK_PROVINCE_ALIASES_KIND",
                "INSERT INTO \"CATALOG\".\"PROVINCE_ALIASES\" VALUES ('invalid','01','Synthetic','INVALID')");
        rejected(
                "FK_PROVINCE_ALIASES_PROVINCE",
                "INSERT INTO \"CATALOG\".\"PROVINCE_ALIASES\" VALUES ('missing','99','Synthetic','ALIAS')");
        rejected(
                "FK_PROVINCE_ALIASES_PROVINCE",
                "DELETE FROM \"CATALOG\".\"PROVINCES\" WHERE \"CODE\"='01'");
        for (String column : List.of("NAME", "NAME_FOLDED", "ACTIVE")) {
            rejected(
                    column,
                    "UPDATE \"CATALOG\".\"PROVINCES\" SET \""
                            + column
                            + "\"=NULL WHERE \"CODE\"='01'");
        }
        for (String column : List.of("PROVINCE_CODE", "ALIAS_NAME", "KIND")) {
            rejected(
                    column,
                    "UPDATE \"CATALOG\".\"PROVINCE_ALIASES\" SET \""
                            + column
                            + "\"=NULL WHERE \"ALIAS_FOLDED\"='synthetic NAME'");
        }
    }

    @Test
    void candidateFiltersAcceptUnknownValuesAndEnforceKnownValueBounds() {
        long candidate = candidateIndex();
        for (int year : List.of(1899, 2101)) {
            rejected(
                    "CK_CANDIDATE_INDEX_BIRTH_YEAR",
                    "UPDATE \"SEARCH\".\"CANDIDATE_INDEX\" SET \"BIRTH_YEAR\"=? WHERE \"CANDIDATE_ID\"=?",
                    year,
                    candidate);
        }
        for (int year : List.of(1900, 2100)) {
            jdbc.update(
                    "UPDATE \"SEARCH\".\"CANDIDATE_INDEX\" SET \"BIRTH_YEAR\"=? WHERE \"CANDIDATE_ID\"=?",
                    year,
                    candidate);
        }
        rejected(
                "CK_CANDIDATE_INDEX_GENDER",
                "UPDATE \"SEARCH\".\"CANDIDATE_INDEX\" SET \"GENDER\"='OTHER' WHERE \"CANDIDATE_ID\"=?",
                candidate);
        for (String gender : List.of("MALE", "FEMALE")) {
            jdbc.update(
                    "UPDATE \"SEARCH\".\"CANDIDATE_INDEX\" SET \"GENDER\"=? WHERE \"CANDIDATE_ID\"=?",
                    gender,
                    candidate);
        }
        for (String phone : List.of("", "+84123", "12 34", "abc", "12-34")) {
            rejected(
                    "CK_CANDIDATE_INDEX_PHONE_NORMALIZED",
                    "UPDATE \"SEARCH\".\"CANDIDATE_INDEX\" SET \"PHONE_NORMALIZED\"=? WHERE \"CANDIDATE_ID\"=?",
                    phone,
                    candidate);
        }
        rejected(
                "FK_CANDIDATE_INDEX_PROVINCE",
                "UPDATE \"SEARCH\".\"CANDIDATE_INDEX\" SET \"PROVINCE_CODE\"='99' WHERE \"CANDIDATE_ID\"=?",
                candidate);
        jdbc.update(
                "INSERT INTO \"CATALOG\".\"PROVINCES\" VALUES ('03','Synthetic filter','synthetic filter',true)");
        jdbc.update(
                "UPDATE \"SEARCH\".\"CANDIDATE_INDEX\" SET \"PROVINCE_CODE\"='03',\"PHONE_NORMALIZED\"='001234',\"LANGUAGE_CODES\"=ARRAY['vi','en'],\"NAME_FOLDED\"='synthetic',\"EMAIL_NORMALIZED\"='synthetic@example.invalid' WHERE \"CANDIDATE_ID\"=?",
                candidate);
        assertThat(
                        jdbc.queryForObject(
                                "SELECT cardinality(\"LANGUAGE_CODES\") FROM \"SEARCH\".\"CANDIDATE_INDEX\" WHERE \"CANDIDATE_ID\"=?",
                                Integer.class,
                                candidate))
                .isEqualTo(2);
        rejected(
                "FK_CANDIDATE_INDEX_PROVINCE",
                "DELETE FROM \"CATALOG\".\"PROVINCES\" WHERE \"CODE\"='03'");
        for (String column : CANDIDATE_COLUMNS) {
            jdbc.update(
                    "UPDATE \"SEARCH\".\"CANDIDATE_INDEX\" SET \""
                            + column
                            + "\"=NULL WHERE \"CANDIDATE_ID\"=?",
                    candidate);
        }
    }

    @Test
    void experienceIndexHasIndependentIdentityAndCascadesWithCandidate() {
        long candidate = candidateIndex();
        UUID experience = UUID.randomUUID();
        UUID group = UUID.randomUUID();
        String insert =
                "INSERT INTO \"SEARCH\".\"EXPERIENCE_INDEX\" (\"EXPERIENCE_ID\",\"CANDIDATE_ID\",\"GROUP_ID\",\"UPDATED_AT\") VALUES (?,?,?,now())";
        // No source experience exists: rebuilding the candidate index owns this row's lifetime.
        jdbc.update(insert, experience, candidate, group);
        rejected("PK_EXPERIENCE_INDEX", insert, experience, candidate, group);
        rejected("FK_EXPERIENCE_INDEX_CANDIDATE", insert, UUID.randomUUID(), -1L, group);
        for (String column : List.of("CANDIDATE_ID", "GROUP_ID", "UPDATED_AT")) {
            rejected(
                    column,
                    "UPDATE \"SEARCH\".\"EXPERIENCE_INDEX\" SET \""
                            + column
                            + "\"=NULL WHERE \"EXPERIENCE_ID\"=?",
                    experience);
        }
        jdbc.update("DELETE FROM \"CANDIDATE\".\"CANDIDATES\" WHERE \"ID\"=?", candidate);
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM \"SEARCH\".\"EXPERIENCE_INDEX\" WHERE \"EXPERIENCE_ID\"=?",
                                Integer.class,
                                experience))
                .isZero();
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM \"SEARCH\".\"CANDIDATE_INDEX\" WHERE \"CANDIDATE_ID\"=?",
                                Integer.class,
                                candidate))
                .isZero();
    }

    @Test
    void suggestionsEnforceKindIdentityCountAndNullAwareUniqueness() {
        long entry =
                jdbc.queryForObject(
                        "INSERT INTO \"CATALOG\".\"ENTRIES\" (\"KIND\",\"NAME\",\"NAME_FOLDED\",\"ORIGIN\") VALUES ('COMPANY','Synthetic suggestion','synthetic suggestion','USER') RETURNING \"ID\"",
                        Long.class);
        long title =
                jdbc.queryForObject(
                        "INSERT INTO \"CATALOG\".\"ENTRIES\" (\"KIND\",\"NAME\",\"NAME_FOLDED\",\"FUNCTION_CODES\",\"SENIORITY_CODE\",\"ORIGIN\") VALUES ('TITLE','Synthetic suggestion','synthetic suggestion','{IT}','MANAGER','USER') RETURNING \"ID\"",
                        Long.class);
        String insert =
                "INSERT INTO \"SEARCH\".\"SUGGESTIONS\" (\"KIND\",\"ENTRY_ID\",\"CODE\",\"LABEL\",\"TEXT_FOLDED\",\"CANDIDATE_COUNT\",\"UPDATED_AT\") VALUES (?,?,?,'Synthetic',?,0,now())";
        for (String kind : List.of("TITLE", "COMPANY", "PRODUCT", "DOMAIN")) {
            Long linkedEntry =
                    kind.equals("TITLE") ? (Long) title : kind.equals("COMPANY") ? entry : null;
            String code = kind.equals("DOMAIN") ? "SYNTHETIC" : null;
            jdbc.update(insert, kind, linkedEntry, code, "synthetic");
            rejected("UQ_SUGGESTIONS_KEY", insert, kind, linkedEntry, code, "synthetic");
            jdbc.update(insert, kind, linkedEntry, code, "synthetic other");
            rejected(
                    "CK_SUGGESTIONS_ENTRY",
                    insert,
                    kind,
                    linkedEntry == null ? entry : null,
                    code,
                    "invalid entry");
            rejected(
                    "CK_SUGGESTIONS_CODE",
                    insert,
                    kind,
                    linkedEntry,
                    code == null ? "SYNTHETIC" : null,
                    "invalid code");
        }
        rejected("CK_SUGGESTIONS_KIND", insert, "INVALID", null, null, "invalid kind");
        rejected("FK_SUGGESTIONS_ENTRY", insert, "TITLE", -1L, null, "missing entry");
        rejected("FK_SUGGESTIONS_ENTRY", insert, "TITLE", entry, null, "wrong kind");
        rejected("FK_SUGGESTIONS_ENTRY", insert, "COMPANY", title, null, "wrong kind");
        rejected(
                "CK_SUGGESTIONS_CANDIDATE_COUNT",
                "UPDATE \"SEARCH\".\"SUGGESTIONS\" SET \"CANDIDATE_COUNT\"=-1 WHERE \"KIND\"='PRODUCT'");
        for (String column :
                List.of("KIND", "LABEL", "TEXT_FOLDED", "CANDIDATE_COUNT", "UPDATED_AT")) {
            rejected(
                    column,
                    "UPDATE \"SEARCH\".\"SUGGESTIONS\" SET \""
                            + column
                            + "\"=NULL WHERE \"KIND\"='PRODUCT'");
        }
        jdbc.update("DELETE FROM \"CATALOG\".\"ENTRIES\" WHERE \"ID\" IN (?,?)", entry, title);
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM \"SEARCH\".\"SUGGESTIONS\" WHERE \"ENTRY_ID\" IN (?,?)",
                                Integer.class,
                                entry,
                                title))
                .isZero();
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM \"SEARCH\".\"SUGGESTIONS\" WHERE \"KIND\" IN ('PRODUCT','DOMAIN')",
                                Integer.class))
                .isEqualTo(4);
    }

    @Test
    void allNewIndexesUseTheRequiredColumnsMethodsAndOperatorClasses() {
        for (String column :
                List.of(
                        "PROVINCE_CODE",
                        "BIRTH_YEAR",
                        "GENDER",
                        "NAME_FOLDED",
                        "EMAIL_NORMALIZED",
                        "PHONE_NORMALIZED")) {
            index(
                    "SEARCH",
                    "CANDIDATE_INDEX",
                    "IX_CANDIDATE_INDEX_" + column,
                    "USING btree (\"" + column + "\")");
        }
        index(
                "CATALOG",
                "PROVINCE_ALIASES",
                "IX_PROVINCE_ALIASES_PROVINCE_CODE",
                "USING btree (\"PROVINCE_CODE\")");
        index(
                "SEARCH",
                "CANDIDATE_INDEX",
                "IX_CANDIDATE_INDEX_LANGUAGE_CODES",
                "USING gin (\"LANGUAGE_CODES\")");
        index(
                "SEARCH",
                "EXPERIENCE_INDEX",
                "IX_EXPERIENCE_INDEX_CANDIDATE_ID",
                "USING btree (\"CANDIDATE_ID\")");
        index(
                "SEARCH",
                "EXPERIENCE_INDEX",
                "IX_EXPERIENCE_INDEX_TITLE_TRGM",
                "USING gin (\"TITLE_FOLDED\"",
                "gin_trgm_ops");
        index(
                "SEARCH",
                "EXPERIENCE_INDEX",
                "IX_EXPERIENCE_INDEX_COMPANY_TRGM",
                "USING gin (\"COMPANY_FOLDED\"",
                "gin_trgm_ops");
        index(
                "SEARCH",
                "SUGGESTIONS",
                "IX_SUGGESTIONS_TEXT_PREFIX",
                "USING btree (\"TEXT_FOLDED\" text_pattern_ops)");
        index(
                "SEARCH",
                "SUGGESTIONS",
                "IX_SUGGESTIONS_TEXT_TRGM",
                "USING gin (\"TEXT_FOLDED\"",
                "gin_trgm_ops");
        index(
                "CANDIDATE",
                "EXPERIENCE_PRODUCTS",
                "IX_EXPERIENCE_PRODUCTS_NAME_TRGM",
                "USING gin (\"NAME_FOLDED\"",
                "gin_trgm_ops",
                "WHERE (NOT \"DELETED\")");
        index(
                "CANDIDATE",
                "EXPERIENCE_PRODUCTS",
                "IX_EXPERIENCE_PRODUCTS_DOMAIN",
                "USING btree (\"DOMAIN_CODE\")",
                "WHERE (NOT \"DELETED\")");
    }

    @Test
    void everyNewTableAndColumnHasVietnameseDocumentation() {
        Map<String, List<String>> tables =
                Map.of(
                        "CATALOG.PROVINCES", List.of("CODE", "NAME", "NAME_FOLDED", "ACTIVE"),
                        "CATALOG.PROVINCE_ALIASES",
                                List.of("ALIAS_FOLDED", "PROVINCE_CODE", "ALIAS_NAME", "KIND"),
                        "SEARCH.EXPERIENCE_INDEX",
                                List.of(
                                        "EXPERIENCE_ID",
                                        "CANDIDATE_ID",
                                        "GROUP_ID",
                                        "TITLE_FOLDED",
                                        "COMPANY_FOLDED",
                                        "UPDATED_AT"),
                        "SEARCH.SUGGESTIONS",
                                List.of(
                                        "ID",
                                        "KIND",
                                        "ENTRY_ID",
                                        "CODE",
                                        "LABEL",
                                        "TEXT_FOLDED",
                                        "PARENT_NAME",
                                        "CANDIDATE_COUNT",
                                        "UPDATED_AT"),
                        "SEARCH.CANDIDATE_INDEX", CANDIDATE_COLUMNS);
        for (var table : tables.entrySet()) {
            String[] parts = table.getKey().split("\\.");
            String qualified = "\"" + parts[0] + "\".\"" + parts[1] + "\"";
            assertThat(
                            jdbc.queryForObject(
                                    "SELECT obj_description(?::regclass,'pg_class')",
                                    String.class,
                                    qualified))
                    .as(table.getKey())
                    .containsPattern("[^\\x00-\\x7F]");
            var comments =
                    jdbc.queryForList(
                            "SELECT a.attname, col_description(a.attrelid,a.attnum) AS comment FROM pg_attribute a WHERE a.attrelid=?::regclass AND a.attnum>0 AND NOT a.attisdropped",
                            qualified);
            for (String column : table.getValue()) {
                var matching =
                        comments.stream().filter(row -> column.equals(row.get("attname"))).toList();
                assertThat(matching).as(table.getKey() + "." + column).hasSize(1);
                assertThat((String) matching.getFirst().get("comment"))
                        .as(column)
                        .containsPattern("[^\\x00-\\x7F]");
            }
        }
    }

    private static void index(String schema, String table, String name, String... fragments) {
        String definition =
                jdbc.queryForObject(
                        "SELECT indexdef FROM pg_indexes WHERE schemaname=? AND tablename=? AND indexname=?",
                        String.class,
                        schema,
                        table,
                        name);
        assertThat(definition).as(name).contains(fragments);
    }

    private static void rejected(String constraint, String sql, Object... arguments) {
        assertThatThrownBy(() -> jdbc.update(sql, arguments))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining(constraint);
    }

    private static int count(String qualified) {
        return jdbc.queryForObject("SELECT count(*) FROM " + qualified, Integer.class);
    }

    private static long candidateIndex() {
        long id =
                jdbc.queryForObject(
                        "INSERT INTO \"CANDIDATE\".\"CANDIDATES\" (\"FULL_NAME\") VALUES ('Synthetic search schema') RETURNING \"ID\"",
                        Long.class);
        jdbc.update(
                "INSERT INTO \"SEARCH\".\"CANDIDATE_INDEX\" (\"CANDIDATE_ID\",\"SEARCH_TEXT\",\"SEARCH_TSV\",\"UPDATED_AT\") VALUES (?,'synthetic','synthetic'::tsvector,now())",
                id);
        return id;
    }
}
