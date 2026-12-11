package com.cvcompass.backend;

import static org.assertj.core.api.Assertions.assertThat;

import com.cvcompass.backend.mapping.api.Provinces;
import com.cvcompass.backend.text.Fold;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

class ProvinceSeedIntegrationTests {
    private static final List<String> OLD_PROVINCES =
            List.of(
                    "An Giang",
                    "Bà Rịa - Vũng Tàu",
                    "Bắc Giang",
                    "Bắc Kạn",
                    "Bạc Liêu",
                    "Bắc Ninh",
                    "Bến Tre",
                    "Bình Định",
                    "Bình Dương",
                    "Bình Phước",
                    "Bình Thuận",
                    "Cà Mau",
                    "Cần Thơ",
                    "Cao Bằng",
                    "Đà Nẵng",
                    "Đắk Lắk",
                    "Đắk Nông",
                    "Điện Biên",
                    "Đồng Nai",
                    "Đồng Tháp",
                    "Gia Lai",
                    "Hà Giang",
                    "Hà Nam",
                    "Hà Nội",
                    "Hà Tĩnh",
                    "Hải Dương",
                    "Hải Phòng",
                    "Hậu Giang",
                    "Hòa Bình",
                    "Hồ Chí Minh",
                    "Hưng Yên",
                    "Khánh Hòa",
                    "Kiên Giang",
                    "Kon Tum",
                    "Lai Châu",
                    "Lâm Đồng",
                    "Lạng Sơn",
                    "Lào Cai",
                    "Long An",
                    "Nam Định",
                    "Nghệ An",
                    "Ninh Bình",
                    "Ninh Thuận",
                    "Phú Thọ",
                    "Phú Yên",
                    "Quảng Bình",
                    "Quảng Nam",
                    "Quảng Ngãi",
                    "Quảng Ninh",
                    "Quảng Trị",
                    "Sóc Trăng",
                    "Sơn La",
                    "Tây Ninh",
                    "Thái Bình",
                    "Thái Nguyên",
                    "Thanh Hóa",
                    "Thừa Thiên Huế",
                    "Tiền Giang",
                    "Trà Vinh",
                    "Tuyên Quang",
                    "Vĩnh Long",
                    "Vĩnh Phúc",
                    "Yên Bái");

    private static final String UNITS =
            """
            01|Hà Nội|
            04|Cao Bằng|
            08|Tuyên Quang|Hà Giang
            11|Điện Biên|
            12|Lai Châu|
            14|Sơn La|
            15|Lào Cai|Yên Bái
            19|Thái Nguyên|Bắc Kạn
            20|Lạng Sơn|
            22|Quảng Ninh|
            24|Bắc Ninh|Bắc Giang
            25|Phú Thọ|Vĩnh Phúc,Hòa Bình
            31|Hải Phòng|Hải Dương
            33|Hưng Yên|Thái Bình
            37|Ninh Bình|Hà Nam,Nam Định
            38|Thanh Hóa|
            40|Nghệ An|
            42|Hà Tĩnh|
            44|Quảng Trị|Quảng Bình
            46|Huế|Thừa Thiên Huế
            48|Đà Nẵng|Quảng Nam
            51|Quảng Ngãi|Kon Tum
            52|Gia Lai|Bình Định
            56|Khánh Hòa|Ninh Thuận
            66|Đắk Lắk|Phú Yên
            68|Lâm Đồng|Đắk Nông,Bình Thuận
            75|Đồng Nai|Bình Phước
            79|Hồ Chí Minh|Bà Rịa - Vũng Tàu,Bình Dương
            80|Tây Ninh|Long An
            82|Đồng Tháp|Tiền Giang
            86|Vĩnh Long|Bến Tre,Trà Vinh
            91|An Giang|Kiên Giang
            92|Cần Thơ|Sóc Trăng,Hậu Giang
            96|Cà Mau|Bạc Liêu
            """;

    private static final String EXTRA_ALIASES =
            """
            79|HCMC,HCM,TP.HCM,TPHCM,TP Hồ Chí Minh,Saigon,Sài Gòn
            01|Hanoi,HN
            48|Danang
            31|Haiphong
            92|Cantho
            79|Vũng Tàu,BRVT,Bà Rịa Vũng Tàu
            66|Daklak,Dak Lak,Đắc Lắc
            46|Hue City
            """;

    private static IsolatedPostgresSchema database;
    private static JdbcTemplate jdbc;

    @BeforeAll
    static void migrateFromV19() throws Exception {
        database = new IsolatedPostgresSchema();
        Map<String, Object> properties = new HashMap<>();
        database.configure((name, supplier) -> properties.put(name, supplier.get()));
        var source =
                new DriverManagerDataSource(
                        database.jdbcUrl(),
                        properties.get("spring.datasource.username").toString(),
                        properties.get("spring.datasource.password").toString());
        Flyway.configure().dataSource(source).target("19").load().migrate();
        jdbc = new JdbcTemplate(source);
        assertThat(jdbc.queryForObject("SELECT current_database()", String.class))
                .isEqualTo(database.databaseName());
        var flyway = Flyway.configure().dataSource(source).load();
        assertThat(flyway.migrate().migrationsExecuted).isEqualTo(4);
        flyway.validate();
        assertThat(flyway.info().current().getVersion().getVersion()).isEqualTo("23");
        assertThat(flyway.migrate().migrationsExecuted).isZero();
    }

    @AfterAll
    static void cleanup() throws Exception {
        if (database != null) database.close();
    }

    @Test
    void seedsExactlyTheApprovedActiveProvincesAndMergedNames() {
        var provinces =
                jdbc.queryForList(
                        "SELECT \"CODE\",\"NAME\",\"NAME_FOLDED\",\"ACTIVE\" FROM \"CATALOG\".\"PROVINCES\"");
        assertThat(provinces).hasSize(34);
        assertThat(UNITS.lines()).hasSize(34);
        for (var row : provinces) {
            assertThat(row.get("ACTIVE")).isEqualTo(true);
            assertThat(row.get("NAME_FOLDED")).isEqualTo(Fold.fold((String) row.get("NAME")));
        }
        for (String unit : UNITS.lines().toList()) {
            String[] parts = unit.split("\\|", -1);
            assertThat(provinces)
                    .filteredOn(row -> parts[0].equals(row.get("CODE")))
                    .singleElement()
                    .satisfies(row -> assertThat(row.get("NAME")).isEqualTo(parts[1]));
            assertAlias(parts[1], parts[0], "NAME");
            if (!parts[2].isEmpty()) {
                for (String oldName : parts[2].split(",")) {
                    assertAlias(oldName, parts[0], "OLD_NAME");
                }
            }
        }
        assertAlias("Bình Dương", "79", "OLD_NAME");
        assertAlias("Bà Rịa - Vũng Tàu", "79", "OLD_NAME");
    }

    @Test
    void allHistoricalAndCanonicalNamesResolveThroughTheExistingGrammarAndSeed() {
        assertThat(OLD_PROVINCES).hasSize(63).doesNotHaveDuplicates().contains("Thừa Thiên Huế");
        var canonical = Stream.concat(OLD_PROVINCES.stream(), Stream.of("Huế")).toList();
        assertThat(canonical).hasSize(64).doesNotHaveDuplicates();
        var aliases =
                jdbc.queryForList(
                        "SELECT \"ALIAS_FOLDED\" FROM \"CATALOG\".\"PROVINCE_ALIASES\"",
                        String.class);
        for (String name : canonical) {
            assertThat(aliases).as(name).contains(Fold.fold(name));
            assertThat(Provinces.canonical(name)).as(name).isEqualTo(name);
            assertThat(aliases)
                    .as("canonical lookup for %s", name)
                    .contains(Fold.fold(Provinces.canonical(name)));
        }
    }

    @Test
    void provinceNamesCoverEveryGrammarNameAndKeepCurrentFormerStatus() {
        var rows =
                jdbc.queryForList(
                        "SELECT \"NAME_FOLDED\",\"NAME\",\"STATUS\",\"CURRENT_CODE\" FROM \"CATALOG\".\"PROVINCE_NAMES\"");
        assertThat(rows).hasSize(63);
        assertThat(rows).filteredOn(r -> "CURRENT".equals(r.get("STATUS"))).hasSize(34);
        assertThat(rows).filteredOn(r -> "FORMER".equals(r.get("STATUS"))).hasSize(29);
        var keys = rows.stream().map(r -> (String) r.get("NAME_FOLDED")).toList();
        for (var row : rows) {
            assertThat(row.get("NAME_FOLDED")).isEqualTo(Fold.fold((String) row.get("NAME")));
            assertThat(row.get("CURRENT_CODE")).as((String) row.get("NAME")).isNotNull();
        }
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM \"CATALOG\".\"PROVINCE_NAMES\" n JOIN \"CATALOG\".\"PROVINCES\" p ON p.\"CODE\"=n.\"CURRENT_CODE\" WHERE n.\"STATUS\"='CURRENT' AND p.\"NAME_FOLDED\"<>n.\"NAME_FOLDED\"",
                                Integer.class))
                .isZero();
        assertThat(rows)
                .filteredOn(r -> "bình dương".equals(((String) r.get("NAME")).toLowerCase()))
                .singleElement()
                .satisfies(
                        r -> {
                            assertThat(r.get("STATUS")).isEqualTo("FORMER");
                            assertThat(r.get("CURRENT_CODE")).isEqualTo("79");
                        });
        // Every name the grammar can return resolves to a key row; Thừa Thiên Huế shares Huế's key.
        for (String name : Stream.concat(OLD_PROVINCES.stream(), Stream.of("Huế")).toList()) {
            String folded = Fold.fold(Provinces.canonical(name));
            if (folded.equals("thua thien hue")) folded = "hue";
            assertThat(keys).as(name).contains(folded);
        }
    }

    @Test
    void aliasesUseExactFoldAndOnlyTheApprovedDistinctSpellings() {
        var aliases =
                jdbc.queryForList(
                        "SELECT \"ALIAS_FOLDED\",\"ALIAS_NAME\",\"KIND\" FROM \"CATALOG\".\"PROVINCE_ALIASES\"");
        assertThat(aliases).hasSize(82);
        assertThat(aliases).filteredOn(row -> "NAME".equals(row.get("KIND"))).hasSize(34);
        assertThat(aliases).filteredOn(row -> "OLD_NAME".equals(row.get("KIND"))).hasSize(30);
        assertThat(aliases).filteredOn(row -> "ALIAS".equals(row.get("KIND"))).hasSize(18);
        for (var row : aliases) {
            assertThat(row.get("ALIAS_FOLDED"))
                    .isEqualTo(Fold.fold((String) row.get("ALIAS_NAME")));
        }
        for (String extra : EXTRA_ALIASES.lines().toList()) {
            String[] parts = extra.split("\\|");
            for (String name : parts[1].split(",")) {
                // Dak Lak shares the canonical name's folded key; NAME takes precedence.
                assertAlias(name, parts[0], name.equals("Dak Lak") ? "NAME" : "ALIAS");
            }
        }
    }

    private static void assertAlias(String name, String code, String kind) {
        var row =
                jdbc.queryForMap(
                        "SELECT \"PROVINCE_CODE\",\"KIND\" FROM \"CATALOG\".\"PROVINCE_ALIASES\" WHERE \"ALIAS_FOLDED\"=?",
                        Fold.fold(name));
        assertThat(row.get("PROVINCE_CODE")).as(name).isEqualTo(code);
        assertThat(row.get("KIND")).as(name).isEqualTo(kind);
    }
}
