package com.cvcompass.backend;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.HashMap;
import java.util.Map;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

class ProvinceNamesV22MigrationIntegrationTests {
    @Test
    void v22RunsOverExistingV21IndexRowsAndLeavesTheNewKeysNull() throws Exception {
        try (var database = new IsolatedPostgresSchema()) {
            Map<String, Object> properties = new HashMap<>();
            database.configure((name, supplier) -> properties.put(name, supplier.get()));
            var source =
                    new DriverManagerDataSource(
                            database.jdbcUrl(),
                            properties.get("spring.datasource.username").toString(),
                            properties.get("spring.datasource.password").toString());
            Flyway.configure().dataSource(source).target("21").load().migrate();
            var jdbc = new JdbcTemplate(source);
            long id =
                    jdbc.queryForObject(
                            "INSERT INTO \"CANDIDATE\".\"CANDIDATES\" DEFAULT VALUES RETURNING \"ID\"",
                            Long.class);
            jdbc.update(
                    "INSERT INTO \"SEARCH\".\"CANDIDATE_INDEX\" (\"CANDIDATE_ID\",\"SEARCH_TEXT\",\"SEARCH_TSV\",\"UPDATED_AT\") VALUES (?,'synthetic','synthetic'::tsvector,now())",
                    id);
            var flyway = Flyway.configure().dataSource(source).load();
            assertThat(flyway.migrate().migrationsExecuted).isEqualTo(1);
            assertThat(
                            jdbc.queryForObject(
                                    "SELECT count(*) FROM \"SEARCH\".\"CANDIDATE_INDEX\" WHERE \"CANDIDATE_ID\"=? AND \"LOCATION_PROVINCE_KEY\" IS NULL AND \"HOMETOWN_PROVINCE_KEY\" IS NULL",
                                    Integer.class,
                                    id))
                    .isEqualTo(1);
            assertThat(
                            jdbc.queryForObject(
                                    "SELECT count(*) FROM pg_indexes WHERE schemaname='SEARCH' AND tablename='CANDIDATE_INDEX' AND (indexdef LIKE '%(\"LOCATION_PROVINCE_KEY\")%' OR indexdef LIKE '%(\"HOMETOWN_PROVINCE_KEY\")%')",
                                    Integer.class))
                    .isEqualTo(2);

            // CURRENT rows point at their own province; FORMER rows at a valid, different unit.
            assertThat(
                            jdbc.queryForObject(
                                    "SELECT count(*) FROM \"CATALOG\".\"PROVINCE_NAMES\" n LEFT JOIN \"CATALOG\".\"PROVINCES\" p ON p.\"CODE\"=n.\"CURRENT_CODE\" WHERE n.\"CURRENT_CODE\" IS NOT NULL AND p.\"CODE\" IS NULL",
                                    Integer.class))
                    .isZero();
            assertThat(
                            jdbc.queryForObject(
                                    "SELECT count(*) FROM \"CATALOG\".\"PROVINCE_NAMES\" n JOIN \"CATALOG\".\"PROVINCES\" p ON p.\"CODE\"=n.\"CURRENT_CODE\" WHERE n.\"STATUS\"='FORMER' AND p.\"NAME_FOLDED\"=n.\"NAME_FOLDED\"",
                                    Integer.class))
                    .isZero();
            assertThat(
                            jdbc.queryForObject(
                                    "SELECT count(DISTINCT \"CURRENT_CODE\") FROM \"CATALOG\".\"PROVINCE_NAMES\" WHERE \"STATUS\"='CURRENT'",
                                    Integer.class))
                    .isEqualTo(34);

            assertThatThrownBy(
                            () ->
                                    jdbc.update(
                                            "INSERT INTO \"CATALOG\".\"PROVINCE_NAMES\" VALUES ('synthetic bad','Synthetic','OTHER',NULL)"))
                    .isInstanceOf(DataIntegrityViolationException.class);
            assertThatThrownBy(
                            () ->
                                    jdbc.update(
                                            "INSERT INTO \"CATALOG\".\"PROVINCE_NAMES\" VALUES ('synthetic fk','Synthetic','FORMER','ZZ')"))
                    .isInstanceOf(DataIntegrityViolationException.class);
            assertThatThrownBy(
                            () ->
                                    jdbc.update(
                                            "UPDATE \"SEARCH\".\"CANDIDATE_INDEX\" SET \"LOCATION_PROVINCE_KEY\"='no such key' WHERE \"CANDIDATE_ID\"=?",
                                            id))
                    .isInstanceOf(DataIntegrityViolationException.class);
            assertThatThrownBy(
                            () ->
                                    jdbc.update(
                                            "UPDATE \"SEARCH\".\"CANDIDATE_INDEX\" SET \"HOMETOWN_PROVINCE_KEY\"='no such key' WHERE \"CANDIDATE_ID\"=?",
                                            id))
                    .isInstanceOf(DataIntegrityViolationException.class);
        }
    }
}
