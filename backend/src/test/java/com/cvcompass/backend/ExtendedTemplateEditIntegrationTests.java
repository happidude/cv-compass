package com.cvcompass.backend;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.cvcompass.backend.candidate.mapping.ExtendedItems;
import com.cvcompass.backend.candidate.service.ExtendedPublication;
import com.cvcompass.backend.mapping.dto.PersonalInfoDefinition;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestContextManager;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

@SpringBootTest(properties = {"cv.mapping.enabled=false", "cv.candidate.publication.enabled=false"})
@AutoConfigureMockMvc
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class ExtendedTemplateEditIntegrationTests {
    private static final IsolatedPostgresSchema DATABASE = new IsolatedPostgresSchema();
    @Autowired JdbcTemplate jdbc;
    @Autowired ObjectMapper json;
    @Autowired MockMvc mvc;
    @Autowired com.cvcompass.backend.mapping.service.MappingService mapping;
    @Autowired ExtendedPublication publication;

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) throws Exception {
        DATABASE.configure(registry);
    }

    @AfterAll
    static void cleanup() throws Exception {
        new TestContextManager(ExtendedTemplateEditIntegrationTests.class)
                .getTestContext()
                .markApplicationContextDirty(DirtiesContext.HierarchyMode.EXHAUSTIVE);
        DATABASE.close();
    }

    private record Login(
            MockHttpSession session, String token, jakarta.servlet.http.Cookie cookie) {}

    private Login login() throws Exception {
        jdbc.update(
                "INSERT INTO \"IDENTITY\".\"USERS\"(\"USERNAME\",\"PASSWORD_HASH\",\"ROLE\") VALUES ('synthetic-user',?,'USER') ON CONFLICT DO NOTHING",
                new BCryptPasswordEncoder(4).encode("synthetic-test-only"));
        var csrf = mvc.perform(get("/api/auth/csrf")).andExpect(status().isOk()).andReturn();
        String token =
                json.readTree(csrf.getResponse().getContentAsString()).path("token").asString();
        var cookie = csrf.getResponse().getCookie("XSRF-TOKEN");
        var response =
                mvc.perform(
                                post("/api/auth/login")
                                        .cookie(cookie)
                                        .header("X-XSRF-TOKEN", token)
                                        .param("username", "synthetic-user")
                                        .param("password", "synthetic-test-only"))
                        .andExpect(status().isNoContent())
                        .andReturn();
        var session = (MockHttpSession) response.getRequest().getSession(false);
        var refreshed = mvc.perform(get("/api/auth/csrf").session(session)).andReturn();
        return new Login(
                session,
                json.readTree(refreshed.getResponse().getContentAsString())
                        .path("token")
                        .asString(),
                refreshed.getResponse().getCookie("XSRF-TOKEN"));
    }

    private long candidate() {
        long candidate =
                jdbc.queryForObject(
                        "INSERT INTO \"CANDIDATE\".\"CANDIDATES\" (\"CREATED_AT\") VALUES (CURRENT_TIMESTAMP) RETURNING \"ID\"",
                        Long.class);
        jdbc.update(
                "INSERT INTO \"CANDIDATE\".\"PROFILES\" (\"CANDIDATE_ID\") VALUES (?)", candidate);
        return candidate;
    }

    private long version(long candidate) {
        return jdbc.queryForObject(
                "SELECT \"VERSION\" FROM \"CANDIDATE\".\"PROFILES\" WHERE \"CANDIDATE_ID\"=?",
                Long.class,
                candidate);
    }

    private JsonNode send(
            Login login,
            long candidate,
            String section,
            String operation,
            Long itemId,
            String data,
            int expected)
            throws Exception {
        return sendAt(
                login, candidate, version(candidate), section, operation, itemId, data, expected);
    }

    private JsonNode sendAt(
            Login login,
            long candidate,
            long version,
            String section,
            String operation,
            Long itemId,
            String data,
            int expected)
            throws Exception {
        var body =
                "{\"version\":%d,\"operation\":\"%s\"%s%s}"
                        .formatted(
                                version,
                                operation,
                                itemId == null ? "" : ",\"itemId\":" + itemId,
                                data == null ? "" : ",\"data\":" + data);
        var result =
                mvc.perform(
                                post("/api/candidates/" + candidate + "/extended/" + section)
                                        .session(login.session())
                                        .cookie(login.cookie())
                                        .header("X-XSRF-TOKEN", login.token())
                                        .contentType("application/json")
                                        .content(body))
                        .andExpect(status().is(expected))
                        .andReturn();
        return json.readTree(result.getResponse().getContentAsString());
    }

    private String state(String table, long id) {
        return jdbc.queryForObject(
                "SELECT \"STATE\" FROM \"CANDIDATE\".\"" + table + "\" WHERE \"ID\"=?",
                String.class,
                id);
    }

    private long single(String sql, Object... args) {
        return jdbc.queryForObject(sql, Long.class, args);
    }

    private long document(long candidate) {
        return single(
                "INSERT INTO \"INGESTION\".\"DOCUMENTS\" (\"CANDIDATE_ID\",\"ORIGINAL_FILENAME\",\"STORAGE_PATH\",\"FILE_SIZE\",\"MIME_TYPE\",\"SHA256\",\"STATUS\") VALUES (?,'synthetic.pdf','synthetic.pdf',1,'application/pdf',?,'COMPLETED') RETURNING \"ID\"",
                candidate,
                "a".repeat(64));
    }

    /** A MAPPING row needs a document and a result; returns {documentId, resultId}. */
    private long[] source(long candidate) throws Exception {
        long document = document(candidate);
        var tree =
                (ObjectNode)
                        json.readTree(
                                getClass()
                                        .getResourceAsStream(
                                                "/mapping/personal-info-config-v3.5.json"));
        tree.put("revision", "synthetic-template-edit-" + UUID.randomUUID());
        var definition = json.treeToValue(tree, PersonalInfoDefinition.class);
        long config = mapping.register(definition.revision(), definition);
        long ocr =
                single(
                        "INSERT INTO \"INGESTION\".\"PROCESSING_JOBS\" (\"CV_DOCUMENT_ID\",\"STATUS\") VALUES (?,'PENDING') RETURNING \"ID\"",
                        document);
        long extraction =
                single(
                        "INSERT INTO \"INGESTION\".\"EXTRACTIONS\" (\"CV_DOCUMENT_ID\",\"PROCESSING_JOB_ID\",\"EXTRACTION_METHOD\") VALUES (?,?,'OCR') RETURNING \"ID\"",
                        document,
                        ocr);
        long job =
                single(
                        "INSERT INTO \"MAPPING\".\"JOBS\" (\"EXTRACTION_ID\",\"CONFIG_ID\",\"ENGINE_VERSION\") VALUES (?,?,'synthetic-engine') RETURNING \"ID\"",
                        extraction,
                        config);
        long result =
                single(
                        "INSERT INTO \"MAPPING\".\"RESULTS\" (\"JOB_ID\",\"SCHEMA_VERSION\",\"QUALITY\",\"DIGEST\",\"RESULT\") VALUES (?,5,'NEEDS_REVIEW',?,'{}'::jsonb) RETURNING \"ID\"",
                        job,
                        "b".repeat(64));
        return new long[] {document, result};
    }

    private long mappingRow(long candidate, String table, String columns, String values)
            throws Exception {
        var s = source(candidate);
        return single(
                "INSERT INTO \"CANDIDATE\".\""
                        + table
                        + "\" (\"CANDIDATE_ID\",\"STATE\",\"ORIGIN\",\"DOCUMENT_ID\",\"RESULT_ID\","
                        + columns
                        + ") VALUES (?,'UNVERIFIED','MAPPING',?,?,"
                        + values
                        + ") RETURNING \"ID\"",
                candidate,
                s[0],
                s[1]);
    }

    private void tombstoneRepublishCheck(long candidate, String section, String itemJson)
            throws Exception {
        var body = json.readTree("{\"" + section + "\":[" + itemJson + "]}");
        var plan = publication.plan(candidate, 1L, body, true, true);
        assertThat(plan.suppressed()).isEqualTo(1);
        assertThat(plan.sections().stream().mapToInt(p -> p.insert().size()).sum()).isZero();
        assertThat(
                        ExtendedItems.parse(
                                com.cvcompass.backend.candidate.dto.ExtendedSection.of(section)
                                        .orElseThrow(),
                                body.path(section)))
                .hasSize(1);
    }

    private java.util.List<String> actions(long candidate) {
        return jdbc.queryForList(
                "SELECT \"ACTION\" FROM \"CANDIDATE\".\"HISTORY\" WHERE \"CANDIDATE_ID\"=? ORDER BY \"ID\"",
                String.class,
                candidate);
    }

    @Test
    void referenceLifecycleRecomputesRelationAndKeepsTombstone() throws Exception {
        var login = login();
        long c = candidate();
        var saved =
                send(
                        login,
                        c,
                        "references",
                        "SAVE",
                        null,
                        "{\"name\":\"Trần Văn Mẫu\",\"title\":\"Trưởng phòng\",\"company\":\"Công ty Giả Lập\",\"relation\":\"Quản lý trực tiếp\",\"email\":\"mau@example.invalid\",\"phone\":\"0900 000 000\"}",
                        200);
        assertThat(saved.path("template").path("references")).hasSize(1);
        long id =
                single(
                        "SELECT \"ID\" FROM \"CANDIDATE\".\"REFERENCES\" WHERE \"CANDIDATE_ID\"=?",
                        c);
        assertThat(
                        jdbc.queryForMap(
                                "SELECT \"RELATION_CODE\",\"STATE\",\"ORIGIN\" FROM \"CANDIDATE\".\"REFERENCES\" WHERE \"ID\"=?",
                                id))
                .containsEntry("RELATION_CODE", "DIRECT_MANAGER")
                .containsEntry("STATE", "EDITED")
                .containsEntry("ORIGIN", "USER");
        assertThat(
                        send(
                                        login,
                                        c,
                                        "references",
                                        "SAVE",
                                        null,
                                        "{\"name\":\"TRAN VAN MAU\",\"title\":\"trưởng phòng\",\"company\":\"công ty giả lập\"}",
                                        409)
                                .path("code")
                                .asString())
                .isEqualTo("DUPLICATE_VALUE");
        send(
                login,
                c,
                "references",
                "SAVE",
                id,
                "{\"name\":\"Trần Văn Mẫu\",\"relation\":\"Đồng nghiệp\"}",
                200);
        assertThat(
                        jdbc.queryForObject(
                                "SELECT \"RELATION_CODE\" FROM \"CANDIDATE\".\"REFERENCES\" WHERE \"ID\"=?",
                                String.class,
                                id))
                .isEqualTo("COLLEAGUE");
        send(login, c, "references", "CONFIRM", id, null, 200);
        assertThat(state("REFERENCES", id)).isEqualTo("CONFIRMED");
        send(login, c, "references", "DELETE", id, null, 200);
        assertThat(
                        send(
                                        login,
                                        c,
                                        "references",
                                        "SAVE",
                                        null,
                                        "{\"name\":\"Another Ref\"}",
                                        200)
                                .path("template")
                                .path("references"))
                .hasSize(1);
        assertThat(actions(c))
                .containsExactly(
                        "SAVE_REFERENCE",
                        "SAVE_REFERENCE",
                        "CONFIRM_REFERENCE",
                        "DELETE_REFERENCE",
                        "SAVE_REFERENCE");
        tombstoneRepublishCheck(c, "references", "{\"name\":\"Trần Văn Mẫu\"}");
    }

    @Test
    void editingAMappingRowMakesItEditedUserOwned() throws Exception {
        var login = login();
        long c = candidate();
        long ref =
                mappingRow(
                        c,
                        "REFERENCES",
                        "\"NAME_RAW\",\"NAME_FOLDED\"",
                        "'Synthetic Ref','synthetic ref'");
        send(login, c, "references", "SAVE", ref, "{\"name\":\"Synthetic Ref Two\"}", 200);
        assertThat(
                        jdbc.queryForMap(
                                "SELECT \"STATE\",\"ORIGIN\" FROM \"CANDIDATE\".\"REFERENCES\" WHERE \"ID\"=?",
                                ref))
                .containsEntry("STATE", "EDITED")
                .containsEntry("ORIGIN", "USER");
        long link =
                mappingRow(
                        c,
                        "LINKS",
                        "\"URL_RAW\",\"URL_NORMALIZED\",\"KIND\",\"SOURCE\"",
                        "'github.com/abc','https://github.com/abc','GITHUB','TEXT'");
        send(login, c, "links", "SAVE", link, "{\"url\":\"https://example.invalid/me\"}", 200);
        assertThat(
                        jdbc.queryForMap(
                                "SELECT \"STATE\",\"ORIGIN\",\"SOURCE\",\"KIND\",\"URL_NORMALIZED\" FROM \"CANDIDATE\".\"LINKS\" WHERE \"ID\"=?",
                                link))
                .containsEntry("STATE", "EDITED")
                .containsEntry("ORIGIN", "USER")
                .containsEntry("SOURCE", null)
                .containsEntry("KIND", "OTHER")
                .containsEntry("URL_NORMALIZED", "https://example.invalid/me");
        long sal = mappingRow(c, "SALARIES", "\"KIND\",\"RAW\"", "'CURRENT','10 triệu/tháng'");
        send(
                login,
                c,
                "salaries",
                "SAVE",
                sal,
                "{\"kind\":\"CURRENT\",\"raw\":\"20 triệu/tháng net\"}",
                200);
        assertThat(
                        jdbc.queryForMap(
                                "SELECT \"STATE\",\"ORIGIN\",\"MIN_AMOUNT\",\"TAX_BASIS\" FROM \"CANDIDATE\".\"SALARIES\" WHERE \"ID\"=?",
                                sal))
                .containsEntry("STATE", "EDITED")
                .containsEntry("ORIGIN", "USER")
                .containsEntry("TAX_BASIS", "NET");
        long ach =
                mappingRow(
                        c,
                        "ACHIEVEMENTS",
                        "\"KIND\",\"NAME_RAW\",\"NAME_FOLDED\"",
                        "'TRAINING','Course','course'");
        send(
                login,
                c,
                "achievements",
                "SAVE",
                ach,
                "{\"kind\":\"ACHIEVEMENT\",\"name\":\"Award\",\"year\":2022}",
                200);
        assertThat(state("ACHIEVEMENTS", ach)).isEqualTo("EDITED");
    }

    @Test
    void achievementLifecycleDuplicateAndTombstone() throws Exception {
        var login = login();
        long c = candidate();
        send(
                login,
                c,
                "achievements",
                "SAVE",
                null,
                "{\"kind\":\"TRAINING\",\"name\":\"Khóa Giả Lập\",\"organization\":\"Org\",\"year\":2021}",
                200);
        long id =
                single(
                        "SELECT \"ID\" FROM \"CANDIDATE\".\"ACHIEVEMENTS\" WHERE \"CANDIDATE_ID\"=?",
                        c);
        assertThat(
                        send(
                                        login,
                                        c,
                                        "achievements",
                                        "SAVE",
                                        null,
                                        "{\"kind\":\"TRAINING\",\"name\":\"khoa gia lap\"}",
                                        409)
                                .path("code")
                                .asString())
                .isEqualTo("DUPLICATE_VALUE");
        // Same name with the other kind is a different key.
        send(
                login,
                c,
                "achievements",
                "SAVE",
                null,
                "{\"kind\":\"ACHIEVEMENT\",\"name\":\"Khóa Giả Lập\"}",
                200);
        send(login, c, "achievements", "CONFIRM", id, null, 200);
        send(login, c, "achievements", "DELETE", id, null, 200);
        assertThat(actions(c))
                .containsExactly(
                        "SAVE_ACHIEVEMENT",
                        "SAVE_ACHIEVEMENT",
                        "CONFIRM_ACHIEVEMENT",
                        "DELETE_ACHIEVEMENT");
        tombstoneRepublishCheck(
                c, "achievements", "{\"kind\":\"TRAINING\",\"name\":\"Khóa Giả Lập\"}");
    }

    @Test
    void salaryReparsesRawOrTakesHrNormalizationAsOverride() throws Exception {
        var login = login();
        long c = candidate();
        var profile =
                send(
                        login,
                        c,
                        "salaries",
                        "SAVE",
                        null,
                        "{\"kind\":\"CURRENT\",\"raw\":\"15-18 triệu/tháng (net)\"}",
                        200);
        long id =
                single("SELECT \"ID\" FROM \"CANDIDATE\".\"SALARIES\" WHERE \"CANDIDATE_ID\"=?", c);
        var row = jdbc.queryForMap("SELECT * FROM \"CANDIDATE\".\"SALARIES\" WHERE \"ID\"=?", id);
        assertThat(((java.math.BigDecimal) row.get("MIN_AMOUNT")).longValue())
                .isEqualTo(15_000_000L);
        assertThat(row)
                .containsEntry("CURRENCY", "VND")
                .containsEntry("PERIOD", "MONTH")
                .containsEntry("TAX_BASIS", "NET");
        assertThat(
                        profile.path("template")
                                .path("salaries")
                                .path("current")
                                .path("normalized")
                                .asBoolean())
                .isTrue();
        send(
                login,
                c,
                "salaries",
                "SAVE",
                id,
                "{\"kind\":\"CURRENT\",\"raw\":\"30 triệu/tháng\"}",
                200);
        assertThat(
                        ((java.math.BigDecimal)
                                        jdbc.queryForObject(
                                                "SELECT \"MIN_AMOUNT\" FROM \"CANDIDATE\".\"SALARIES\" WHERE \"ID\"=?",
                                                java.math.BigDecimal.class,
                                                id))
                                .longValue())
                .isEqualTo(30_000_000L);
        send(
                login,
                c,
                "salaries",
                "SAVE",
                id,
                "{\"kind\":\"CURRENT\",\"raw\":\"khó nói\",\"minAmount\":1000,\"maxAmount\":2000,\"currency\":\"USD\",\"period\":\"MONTH\",\"taxBasis\":\"GROSS\",\"negotiable\":false}",
                200);
        assertThat(
                        jdbc.queryForMap(
                                "SELECT \"MIN_AMOUNT\",\"CURRENCY\",\"TAX_BASIS\",\"STATE\",\"ORIGIN\" FROM \"CANDIDATE\".\"SALARIES\" WHERE \"ID\"=?",
                                id))
                .containsEntry("CURRENCY", "USD")
                .containsEntry("TAX_BASIS", "GROSS")
                .containsEntry("STATE", "EDITED")
                .containsEntry("ORIGIN", "USER");
        assertThat(
                        send(
                                        login,
                                        c,
                                        "salaries",
                                        "SAVE",
                                        null,
                                        "{\"kind\":\"CURRENT\",\"raw\":\"x 5\"}",
                                        409)
                                .path("code")
                                .asString())
                .isEqualTo("DUPLICATE_VALUE");
        send(login, c, "salaries", "CONFIRM", id, null, 200);
        send(login, c, "salaries", "DELETE", id, null, 200);
        assertThat(actions(c)).contains("DELETE_SALARY", "CONFIRM_SALARY", "SAVE_SALARY");
        tombstoneRepublishCheck(c, "salaries", "{\"kind\":\"CURRENT\",\"raw\":\"15 triệu\"}");
    }

    @Test
    void linkIsNormalizedKindedAndInvalidOnesAreRejected() throws Exception {
        var login = login();
        long c = candidate();
        send(login, c, "links", "SAVE", null, "{\"url\":\"www.linkedin.com/in/synthetic\"}", 200);
        long id = single("SELECT \"ID\" FROM \"CANDIDATE\".\"LINKS\" WHERE \"CANDIDATE_ID\"=?", c);
        assertThat(
                        jdbc.queryForMap(
                                "SELECT \"KIND\",\"SOURCE\",\"ORIGIN\" FROM \"CANDIDATE\".\"LINKS\" WHERE \"ID\"=?",
                                id))
                .containsEntry("KIND", "LINKEDIN")
                .containsEntry("SOURCE", null);
        assertThat(
                        send(
                                        login,
                                        c,
                                        "links",
                                        "SAVE",
                                        null,
                                        "{\"url\":\"https://linkedin.com/in/synthetic\"}",
                                        409)
                                .path("code")
                                .asString())
                .isEqualTo("DUPLICATE_VALUE");
        for (String bad :
                new String[] {
                    "ftp://example.invalid/x",
                    "mailto:a@example.invalid",
                    "javascript:alert(1)",
                    "not a url",
                    "   "
                })
            assertThat(
                            send(login, c, "links", "SAVE", null, "{\"url\":\"" + bad + "\"}", 400)
                                    .path("code")
                                    .asString())
                    .as(bad)
                    .isEqualTo("LINK_INVALID");
        assertThat(
                        send(login, c, "links", "SAVE", null, "{\"url\":5}", 400)
                                .path("code")
                                .asString())
                .isEqualTo("LINK_INVALID");
        send(login, c, "links", "CONFIRM", id, null, 200);
        send(login, c, "links", "DELETE", id, null, 200);
        assertThat(actions(c)).containsExactly("SAVE_LINK", "CONFIRM_LINK", "DELETE_LINK");
        tombstoneRepublishCheck(
                c, "links", "{\"url\":\"https://linkedin.com/in/synthetic\",\"source\":\"TEXT\"}");
    }

    @Test
    void badInputIsAlwaysFourHundredNeverFiveHundred() throws Exception {
        var login = login();
        long c = candidate();
        String[][] cases = {
            {"references", "{\"relation\":\"Quản lý\"}"},
            {"references", "{\"name\":\"" + "x".repeat(501) + "\"}"},
            {"references", "{\"name\":\"A\",\"email\":\"not-an-email\"}"},
            {
                "references",
                "{\"name\":\"A\",\"email\":\"" + "a".repeat(250) + "@example.invalid\"}"
            },
            {"references", "{\"name\":\"A\",\"phone\":\"abc\"}"},
            {"references", "{\"name\":\"A\",\"phone\":\"12\"}"},
            {"references", "{\"name\":\"A\",\"phone\":\"" + "1".repeat(51) + "\"}"},
            {"references", "{\"name\":\"  \"}"},
            {"references", "{\"name\":\"A\",\"extra\":1}"},
            {"achievements", "{\"kind\":\"OTHER\",\"name\":\"A\"}"},
            {"achievements", "{\"name\":\"A\"}"},
            {"achievements", "{\"kind\":\"TRAINING\",\"name\":\"A\",\"year\":1949}"},
            {"achievements", "{\"kind\":\"TRAINING\",\"name\":\"A\",\"year\":2101}"},
            {"achievements", "{\"kind\":\"TRAINING\",\"name\":\"A\",\"year\":\"2020\"}"},
            {"achievements", "{\"kind\":\"TRAINING\",\"name\":\"\"}"},
            {"salaries", "{\"kind\":\"CURRENT\"}"},
            {"salaries", "{\"kind\":\"PAST\",\"raw\":\"1\"}"},
            {"salaries", "{\"kind\":\"CURRENT\",\"raw\":\"1\",\"minAmount\":-1}"},
            {"salaries", "{\"kind\":\"CURRENT\",\"raw\":\"1\",\"minAmount\":5,\"maxAmount\":1}"},
            {"salaries", "{\"kind\":\"CURRENT\",\"raw\":\"1\",\"minAmount\":\"5\"}"},
            {"salaries", "{\"kind\":\"CURRENT\",\"raw\":\"1\",\"minAmount\":1e30}"},
            {"salaries", "{\"kind\":\"CURRENT\",\"raw\":\"1\",\"minAmount\":1.234}"},
            {"salaries", "{\"kind\":\"CURRENT\",\"raw\":\"1\",\"currency\":\"vnd\"}"},
            {"salaries", "{\"kind\":\"CURRENT\",\"raw\":\"1\",\"period\":\"DAY\"}"},
            {"salaries", "{\"kind\":\"CURRENT\",\"raw\":\"1\",\"taxBasis\":\"X\"}"},
            {"salaries", "{\"kind\":\"CURRENT\",\"raw\":\"1\",\"negotiable\":\"yes\"}"},
            {"links", "[]"},
            {"links", "null"},
        };
        for (var test : cases) {
            long before =
                    single(
                            "SELECT count(*) FROM \"CANDIDATE\".\""
                                    + test[0].toUpperCase()
                                    + "\" WHERE \"CANDIDATE_ID\"=?",
                            c);
            var error = send(login, c, test[0], "SAVE", null, test[1], 400);
            assertThat(error.path("code").asString()).as(test[1]).isNotEmpty();
            assertThat(
                            single(
                                    "SELECT count(*) FROM \"CANDIDATE\".\""
                                            + test[0].toUpperCase()
                                            + "\" WHERE \"CANDIDATE_ID\"=?",
                                    c))
                    .isEqualTo(before);
        }
        send(login, c, "references", "DELETE", null, null, 400);
    }

    @Test
    void staleVersionAndForeignItemsAreRejectedForEverySection() throws Exception {
        var login = login();
        long c = candidate();
        long other = candidate();
        var data =
                java.util.Map.of(
                        "references", "{\"name\":\"A\"}",
                        "achievements", "{\"kind\":\"TRAINING\",\"name\":\"A\"}",
                        "salaries", "{\"kind\":\"CURRENT\",\"raw\":\"1 triệu\"}",
                        "links", "{\"url\":\"https://example.invalid/a\"}");
        for (var entry : data.entrySet()) {
            var error =
                    sendAt(
                            login,
                            c,
                            version(c) + 7,
                            entry.getKey(),
                            "SAVE",
                            null,
                            entry.getValue(),
                            409);
            assertThat(error.path("code").asString()).isEqualTo("VERSION_CONFLICT");
            send(login, other, entry.getKey(), "SAVE", null, entry.getValue(), 200);
            long foreign =
                    single(
                            "SELECT max(\"ID\") FROM \"CANDIDATE\".\""
                                    + entry.getKey().toUpperCase()
                                    + "\" WHERE \"CANDIDATE_ID\"=?",
                            other);
            send(login, c, entry.getKey(), "CONFIRM", foreign, null, 404);
            send(login, c, entry.getKey(), "SAVE", foreign, entry.getValue(), 404);
            send(login, c, entry.getKey(), "DELETE", foreign, null, 404);
        }
    }

    @Test
    void deletingAMappingLinkClearsSourceAndKeepsTombstone() throws Exception {
        var login = login();
        long c = candidate();
        long link =
                mappingRow(
                        c,
                        "LINKS",
                        "\"URL_RAW\",\"URL_NORMALIZED\",\"KIND\",\"SOURCE\"",
                        "'github.com/abc','https://github.com/abc','GITHUB','TEXT'");
        send(login, c, "links", "DELETE", link, null, 200);
        assertThat(
                        jdbc.queryForMap(
                                "SELECT \"DELETED\",\"ORIGIN\",\"SOURCE\" FROM \"CANDIDATE\".\"LINKS\" WHERE \"ID\"=?",
                                link))
                .containsEntry("DELETED", true)
                .containsEntry("ORIGIN", "USER")
                .containsEntry("SOURCE", null);
        assertThat(actions(c)).containsExactly("DELETE_LINK");
    }

    @Test
    void salaryOverrideMergesWithParserAndValidatesTheResult() throws Exception {
        var login = login();
        long c = candidate();
        send(
                login,
                c,
                "salaries",
                "SAVE",
                null,
                "{\"kind\":\"CURRENT\",\"raw\":\"15-18 triệu/tháng (net)\"}",
                200);
        long id =
                single("SELECT \"ID\" FROM \"CANDIDATE\".\"SALARIES\" WHERE \"CANDIDATE_ID\"=?", c);
        send(
                login,
                c,
                "salaries",
                "SAVE",
                id,
                "{\"kind\":\"CURRENT\",\"raw\":\"15-18 triệu/tháng (net)\",\"negotiable\":true}",
                200);
        var row = jdbc.queryForMap("SELECT * FROM \"CANDIDATE\".\"SALARIES\" WHERE \"ID\"=?", id);
        assertThat(((java.math.BigDecimal) row.get("MIN_AMOUNT")).longValue())
                .isEqualTo(15_000_000L);
        assertThat(row).containsEntry("TAX_BASIS", "NET").containsEntry("NEGOTIABLE", true);
        send(
                login,
                c,
                "salaries",
                "SAVE",
                id,
                "{\"kind\":\"CURRENT\",\"raw\":\"15-18 triệu/tháng (net)\",\"maxAmount\":null}",
                200);
        assertThat(
                        jdbc.queryForObject(
                                "SELECT \"MAX_AMOUNT\" IS NULL FROM \"CANDIDATE\".\"SALARIES\" WHERE \"ID\"=?",
                                Boolean.class,
                                id))
                .isTrue();
        send(
                login,
                c,
                "salaries",
                "SAVE",
                id,
                "{\"kind\":\"CURRENT\",\"raw\":\"15-18 triệu/tháng (net)\",\"minAmount\":99000000,\"maxAmount\":18000000}",
                400);
        // Only min is sent: the merge with the parsed max (18M) must stay ordered.
        send(
                login,
                c,
                "salaries",
                "SAVE",
                null,
                "{\"kind\":\"EXPECTED\",\"raw\":\"15-18 triệu/tháng\",\"minAmount\":99000000}",
                400);
    }

    @Test
    void missingItemIsNotFoundBeforeKeyComparisonAndLongUrlIsInvalid() throws Exception {
        var login = login();
        long c = candidate();
        send(login, c, "references", "SAVE", null, "{\"name\":\"Dup Ref\"}", 200);
        send(login, c, "references", "SAVE", 999999999L, "{\"name\":\"Dup Ref\"}", 404);
        var url = "https://example.invalid/" + "a".repeat(2100);
        assertThat(
                        send(login, c, "links", "SAVE", null, "{\"url\":\"" + url + "\"}", 400)
                                .path("code")
                                .asString())
                .isEqualTo("LINK_INVALID");
    }
}
