package com.cvcompass.backend;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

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

@SpringBootTest(properties = {"cv.mapping.enabled=false", "cv.candidate.publication.enabled=false"})
@AutoConfigureMockMvc
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class ExtendedEditIntegrationTests {
    private static final IsolatedPostgresSchema DATABASE = new IsolatedPostgresSchema();
    @Autowired JdbcTemplate jdbc;
    @Autowired ObjectMapper json;
    @Autowired MockMvc mvc;

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) throws Exception {
        DATABASE.configure(registry);
    }

    @AfterAll
    static void cleanup() throws Exception {
        new TestContextManager(ExtendedEditIntegrationTests.class)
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

    private UUID experience(long candidate) {
        var id = UUID.randomUUID();
        jdbc.update(
                "INSERT INTO \"CANDIDATE\".\"EXPERIENCES\" (\"ID\",\"CANDIDATE_ID\",\"DATA\",\"STATE\",\"ORIGIN\") VALUES (?,?,'{}'::jsonb,'EDITED','USER')",
                id,
                candidate);
        return id;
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

    private long skillId(long candidate, String folded) {
        return jdbc.queryForObject(
                "SELECT \"ID\" FROM \"CANDIDATE\".\"SKILLS\" WHERE \"CANDIDATE_ID\"=? AND \"NAME_FOLDED\"=? AND NOT \"DELETED\"",
                Long.class,
                candidate,
                folded);
    }

    @Test
    void skillLifecycleAddDuplicateConfirmEditDeleteWritesHistory() throws Exception {
        var login = login();
        long candidate = candidate();
        send(login, candidate, "skills", "SAVE", null, "{\"name\":\"  Synthetic Tool \"}", 200);
        long id = skillId(candidate, "synthetic tool");
        var row = jdbc.queryForMap("SELECT * FROM \"CANDIDATE\".\"SKILLS\" WHERE \"ID\"=?", id);
        assertThat(row)
                .containsEntry("NAME_RAW", "Synthetic Tool")
                .containsEntry("STATE", "EDITED")
                .containsEntry("ORIGIN", "USER")
                .containsEntry("DOCUMENT_ID", null)
                .containsEntry("RESULT_ID", null);
        send(login, candidate, "skills", "SAVE", null, "{\"name\":\"SYNTHETIC tool\"}", 409)
                .path("code")
                .asString();
        send(login, candidate, "skills", "CONFIRM", id, null, 200);
        assertThat(state("SKILLS", id)).isEqualTo("CONFIRMED");
        send(login, candidate, "skills", "SAVE", id, "{\"name\":\"Other Tool\"}", 200);
        assertThat(skillId(candidate, "other tool")).isEqualTo(id);
        send(login, candidate, "skills", "DELETE", id, null, 200);
        assertThat(
                        jdbc.queryForMap(
                                "SELECT \"DELETED\",\"STATE\",\"ORIGIN\" FROM \"CANDIDATE\".\"SKILLS\" WHERE \"ID\"=?",
                                id))
                .containsEntry("DELETED", true)
                .containsEntry("STATE", "EDITED")
                .containsEntry("ORIGIN", "USER");
        send(login, candidate, "skills", "DELETE", id, null, 404);
        assertThat(
                        jdbc.queryForList(
                                "SELECT \"ACTION\" FROM \"CANDIDATE\".\"HISTORY\" WHERE \"CANDIDATE_ID\"=? ORDER BY \"ID\"",
                                String.class,
                                candidate))
                .containsExactly("SAVE_SKILL", "CONFIRM_SKILL", "SAVE_SKILL", "DELETE_SKILL");
    }

    @Test
    void duplicateKeyReturns409WithCode() throws Exception {
        var login = login();
        long candidate = candidate();
        send(
                login,
                candidate,
                "certificates",
                "SAVE",
                null,
                "{\"name\":\"Cert\",\"year\":2020}",
                200);
        var error =
                send(login, candidate, "certificates", "SAVE", null, "{\"name\":\"cert\"}", 409);
        assertThat(error.path("code").asString()).isEqualTo("DUPLICATE_VALUE");
    }

    @Test
    void editKeepsEvidenceOfUnchangedFieldsAndDropsChangedOnes() throws Exception {
        var login = login();
        long candidate = candidate();
        long id =
                jdbc.queryForObject(
                        "INSERT INTO \"CANDIDATE\".\"EDUCATIONS\" (\"CANDIDATE_ID\",\"STATE\",\"ORIGIN\",\"SCHOOL_RAW\",\"SCHOOL_FOLDED\",\"DEGREE_RAW\",\"DEGREE_LEVEL\",\"EVIDENCE\") VALUES (?,'UNVERIFIED','USER','Synthetic Uni','synthetic uni','Cu nhan','BACHELOR','{\"school\":{\"page\":1},\"degree\":{\"page\":1}}'::jsonb) RETURNING \"ID\"",
                        Long.class,
                        candidate);
        send(
                login,
                candidate,
                "educations",
                "SAVE",
                id,
                "{\"school\":\"Synthetic Uni\",\"degree\":\"Thạc sĩ\",\"start\":\"2010-09\",\"end\":\"2014\"}",
                200);
        var row =
                jdbc.queryForMap(
                        "SELECT \"STATE\",\"DEGREE_LEVEL\",\"START_PRECISION\",\"END_PRECISION\",\"EVIDENCE\"::text AS ev FROM \"CANDIDATE\".\"EDUCATIONS\" WHERE \"ID\"=?",
                        id);
        assertThat(row)
                .containsEntry("STATE", "EDITED")
                .containsEntry("DEGREE_LEVEL", "MASTER")
                .containsEntry("START_PRECISION", "MONTH")
                .containsEntry("END_PRECISION", "YEAR");
        var evidence = json.readTree((String) row.get("ev"));
        assertThat(evidence.has("school")).isTrue();
        assertThat(evidence.has("degree")).isFalse();
    }

    @Test
    void productNeedsLivePositionOfTheCandidateAndValidDomain() throws Exception {
        var login = login();
        long candidate = candidate();
        long other = candidate();
        var position = experience(candidate);
        var foreign = experience(other);
        send(
                login,
                candidate,
                "products",
                "SAVE",
                null,
                "{\"experienceId\":\"" + foreign + "\",\"name\":\"P\"}",
                404);
        send(
                login,
                candidate,
                "products",
                "SAVE",
                null,
                "{\"experienceId\":\"" + position + "\",\"name\":\"P\",\"domainCode\":\"OTHER\"}",
                400);
        send(
                login,
                candidate,
                "products",
                "SAVE",
                null,
                "{\"experienceId\":\"" + position + "\",\"name\":\"P\",\"domainCode\":\"NOPE\"}",
                400);
        send(
                login,
                candidate,
                "products",
                "SAVE",
                null,
                "{\"experienceId\":\""
                        + position
                        + "\",\"name\":\"P\",\"domainCode\":\"OTHER\",\"domainOtherLabel\":\"Synthetic Field\"}",
                200);
        send(
                login,
                candidate,
                "products",
                "SAVE",
                null,
                "{\"experienceId\":\"" + position + "\",\"name\":\"p\"}",
                409);
        long product =
                jdbc.queryForObject(
                        "SELECT \"ID\" FROM \"CANDIDATE\".\"EXPERIENCE_PRODUCTS\" WHERE \"CANDIDATE_ID\"=?",
                        Long.class,
                        candidate);
        send(login, other, "products", "DELETE", product, null, 404);
    }

    @Test
    void validationRejectsBadValuesUnknownKeysAndSections() throws Exception {
        var login = login();
        long candidate = candidate();
        for (String data :
                new String[] {
                    "{\"name\":\"   \"}",
                    "{}",
                    "{\"name\":\"x\",\"extra\":1}",
                    "{\"name\":\"" + "a".repeat(501) + "\"}",
                    "{\"name\":5}"
                }) send(login, candidate, "skills", "SAVE", null, data, 400);
        send(login, candidate, "educations", "SAVE", null, "{\"major\":\"Synthetic\"}", 400);
        send(
                login,
                candidate,
                "educations",
                "SAVE",
                null,
                "{\"school\":\"S\",\"start\":\"2015\",\"end\":\"2014\"}",
                400);
        send(
                login,
                candidate,
                "educations",
                "SAVE",
                null,
                "{\"school\":\"S\",\"start\":\"1949\"}",
                400);
        send(login, candidate, "certificates", "SAVE", null, "{\"name\":\"C\",\"year\":2101}", 400);
        send(login, candidate, "languages", "SAVE", null, "{}", 400);
        send(login, candidate, "skills", "DELETE", null, null, 400);
        send(login, candidate, "skills", "SAVE", 999999L, "{\"name\":\"S\"}", 404);
        send(login, candidate, "unknown", "SAVE", null, "{\"name\":\"S\"}", 404);
        send(
                login,
                candidate,
                "languages",
                "SAVE",
                null,
                "{\"language\":\"Tiếng Anh\",\"level\":\"B2\"}",
                200);
        assertThat(
                        jdbc.queryForObject(
                                "SELECT \"LANGUAGE_CODE\" FROM \"CANDIDATE\".\"LANGUAGES\" WHERE \"CANDIDATE_ID\"=?",
                                String.class,
                                candidate))
                .isEqualTo("en");
    }

    @Test
    void domainsEndpointListsTableInOrderWithOther() throws Exception {
        var login = login();
        mvc.perform(get("/api/candidates/domains").session(login.session()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].code").value("BANKING"))
                .andExpect(jsonPath("$[0].label").value("Ngân hàng"))
                .andExpect(jsonPath("$[26].code").value("OTHER"));
    }

    private long document(long candidate, String importedAt) {
        return jdbc.queryForObject(
                """
                INSERT INTO "INGESTION"."DOCUMENTS" ("CANDIDATE_ID","ORIGINAL_FILENAME","STORAGE_PATH","FILE_SIZE","MIME_TYPE","SHA256","STATUS","CREATED_AT")
                VALUES (?,'synthetic.pdf','synthetic.pdf',1,'application/pdf',?,'COMPLETED',?) RETURNING "ID"
                """,
                Long.class,
                candidate,
                "a".repeat(64),
                java.time.OffsetDateTime.parse(importedAt));
    }

    private long skillRow(long candidate, Long document, String raw) {
        return jdbc.queryForObject(
                "INSERT INTO \"CANDIDATE\".\"SKILLS\" (\"CANDIDATE_ID\",\"STATE\",\"ORIGIN\",\"DOCUMENT_ID\",\"NAME_RAW\",\"NAME_FOLDED\") VALUES (?,'UNVERIFIED','USER',?,?,lower(?)) RETURNING \"ID\"",
                Long.class,
                candidate,
                document,
                raw,
                raw);
    }

    private int count(String sql, Object... args) {
        return jdbc.queryForObject(sql, Integer.class, args);
    }

    @Test
    void deletingAMergedItemTombstonesEveryRowOfItsGroupWithOneHistoryEntry() throws Exception {
        var login = login();
        long candidate = candidate();
        long older = document(candidate, "2026-01-01T00:00:00Z");
        long newer = document(candidate, "2026-01-02T00:00:00Z");
        long a = skillRow(candidate, older, "merged");
        long b = skillRow(candidate, newer, "merged");
        send(login, candidate, "skills", "DELETE", a, null, 200);
        assertThat(
                        count(
                                "SELECT count(*) FROM \"CANDIDATE\".\"SKILLS\" WHERE \"CANDIDATE_ID\"=? AND \"DELETED\" AND \"STATE\"='EDITED' AND \"ORIGIN\"='USER' AND \"ID\" IN (?,?)",
                                candidate,
                                a,
                                b))
                .isEqualTo(2);
        assertThat(
                        count(
                                "SELECT count(*) FROM \"CANDIDATE\".\"HISTORY\" WHERE \"CANDIDATE_ID\"=?",
                                candidate))
                .isEqualTo(1);
        mvc.perform(get("/api/candidates/" + candidate).session(login.session()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.extended.skills.length()").value(0));
    }

    @Test
    void productsOfADeletedPositionAreNotEditable() throws Exception {
        var login = login();
        long candidate = candidate();
        var dead = experience(candidate);
        var live = experience(candidate);
        long product =
                jdbc.queryForObject(
                        "INSERT INTO \"CANDIDATE\".\"EXPERIENCE_PRODUCTS\" (\"CANDIDATE_ID\",\"STATE\",\"ORIGIN\",\"EXPERIENCE_ID\",\"NAME_RAW\",\"NAME_FOLDED\") VALUES (?,'EDITED','USER',?,'P','p') RETURNING \"ID\"",
                        Long.class,
                        candidate,
                        dead);
        jdbc.update(
                "UPDATE \"CANDIDATE\".\"EXPERIENCES\" SET \"DELETED\"=true WHERE \"ID\"=?", dead);
        send(login, candidate, "products", "DELETE", product, null, 404);
        send(login, candidate, "products", "CONFIRM", product, null, 404);
        send(
                login,
                candidate,
                "products",
                "SAVE",
                product,
                "{\"experienceId\":\"" + live + "\",\"name\":\"P2\"}",
                404);
    }

    @Test
    void productCanMoveToAnotherLivePositionAndDuplicatesAreRejected() throws Exception {
        var login = login();
        long candidate = candidate();
        var first = experience(candidate);
        var second = experience(candidate);
        send(
                login,
                candidate,
                "products",
                "SAVE",
                null,
                "{\"experienceId\":\"" + first + "\",\"name\":\"P\"}",
                200);
        long id =
                jdbc.queryForObject(
                        "SELECT \"ID\" FROM \"CANDIDATE\".\"EXPERIENCE_PRODUCTS\" WHERE \"CANDIDATE_ID\"=?",
                        Long.class,
                        candidate);
        send(
                login,
                candidate,
                "products",
                "SAVE",
                id,
                "{\"experienceId\":\"" + second + "\",\"name\":\"P\"}",
                200);
        assertThat(
                        jdbc.queryForObject(
                                "SELECT \"EXPERIENCE_ID\" FROM \"CANDIDATE\".\"EXPERIENCE_PRODUCTS\" WHERE \"ID\"=?",
                                UUID.class,
                                id))
                .isEqualTo(second);
        var error =
                send(
                        login,
                        candidate,
                        "products",
                        "SAVE",
                        null,
                        "{\"experienceId\":\"" + second + "\",\"name\":\" p \"}",
                        409);
        assertThat(error.path("code").asString()).isEqualTo("DUPLICATE_VALUE");
    }

    @Test
    void contactOnlyReferencesAreDistinctByEmail() throws Exception {
        var login = login();
        long candidate = candidate();
        send(login, candidate, "references", "SAVE", null, "{\"email\":\"a@example.test\"}", 200);
        send(login, candidate, "references", "SAVE", null, "{\"email\":\"b@example.test\"}", 200);
        var error =
                send(
                        login,
                        candidate,
                        "references",
                        "SAVE",
                        null,
                        "{\"email\":\"A@example.test\"}",
                        409);
        assertThat(error.path("code").asString()).isEqualTo("DUPLICATE_VALUE");
        assertThat(
                        count(
                                "SELECT count(*) FROM \"CANDIDATE\".\"REFERENCES\" WHERE \"CANDIDATE_ID\"=?",
                                candidate))
                .isEqualTo(2);
    }

    @Test
    void duplicateLanguageByCodeIsRejectedWithoutSideEffects() throws Exception {
        var login = login();
        long candidate = candidate();
        send(login, candidate, "languages", "SAVE", null, "{\"language\":\"Tiếng Anh\"}", 200);
        long versionBefore = version(candidate);
        int historyBefore =
                count(
                        "SELECT count(*) FROM \"CANDIDATE\".\"HISTORY\" WHERE \"CANDIDATE_ID\"=?",
                        candidate);
        var error =
                send(
                        login,
                        candidate,
                        "languages",
                        "SAVE",
                        null,
                        "{\"language\":\"English\"}",
                        409);
        assertThat(error.path("code").asString()).isEqualTo("DUPLICATE_VALUE");
        assertThat(version(candidate)).isEqualTo(versionBefore);
        assertThat(
                        count(
                                "SELECT count(*) FROM \"CANDIDATE\".\"HISTORY\" WHERE \"CANDIDATE_ID\"=?",
                                candidate))
                .isEqualTo(historyBefore);
        assertThat(
                        count(
                                "SELECT count(*) FROM \"CANDIDATE\".\"LANGUAGES\" WHERE \"CANDIDATE_ID\"=?",
                                candidate))
                .isEqualTo(1);
    }

    @Test
    void domainLabelCountsCodePointsAndRejectsUnicodeLineBreaks() throws Exception {
        var login = login();
        long candidate = candidate();
        var position = experience(candidate);
        String head =
                "{\"experienceId\":\""
                        + position
                        + "\",\"name\":\"%s\",\"domainCode\":\"OTHER\",\"domainOtherLabel\":\"%s\"}";
        send(login, candidate, "products", "SAVE", null, head.formatted("A", "a\\u2028b"), 400);
        send(login, candidate, "products", "SAVE", null, head.formatted("B", "😀".repeat(41)), 400);
        send(login, candidate, "products", "SAVE", null, head.formatted("C", "😀".repeat(40)), 200);
    }

    @Test
    void oversizedYearIsValidationError() throws Exception {
        var login = login();
        long candidate = candidate();
        send(
                login,
                candidate,
                "certificates",
                "SAVE",
                null,
                "{\"name\":\"C\",\"year\":4294969296}",
                400);
    }

    @Test
    void itemOfAnotherCandidateIsNotFoundForEveryOperation() throws Exception {
        var login = login();
        long mine = candidate();
        long other = candidate();
        long foreign = skillRow(other, null, "foreign");
        send(login, mine, "skills", "SAVE", foreign, "{\"name\":\"X\"}", 404);
        send(login, mine, "skills", "DELETE", foreign, null, 404);
        send(login, mine, "skills", "CONFIRM", foreign, null, 404);
        assertThat(
                        count(
                                "SELECT count(*) FROM \"CANDIDATE\".\"SKILLS\" WHERE \"ID\"=? AND NOT \"DELETED\" AND \"NAME_RAW\"='foreign'",
                                foreign))
                .isEqualTo(1);
    }

    @Test
    void staleVersionIsVersionConflict() throws Exception {
        var login = login();
        long candidate = candidate();
        var error =
                sendAt(
                        login,
                        candidate,
                        version(candidate) + 5,
                        "skills",
                        "SAVE",
                        null,
                        "{\"name\":\"S\"}",
                        409);
        assertThat(error.path("code").asString()).isEqualTo("VERSION_CONFLICT");
    }

    @Test
    void anonymousCallsAreRejected() throws Exception {
        var csrf = mvc.perform(get("/api/auth/csrf")).andReturn();
        var cookie = csrf.getResponse().getCookie("XSRF-TOKEN");
        var token = json.readTree(csrf.getResponse().getContentAsString()).path("token").asString();
        var post =
                mvc.perform(
                                post("/api/candidates/1/extended/skills")
                                        .cookie(cookie)
                                        .header("X-XSRF-TOKEN", token)
                                        .contentType("application/json")
                                        .content(
                                                "{\"version\":0,\"operation\":\"SAVE\",\"data\":{\"name\":\"S\"}}"))
                        .andReturn();
        assertThat(post.getResponse().getStatus()).isIn(401, 403);
        var domains = mvc.perform(get("/api/candidates/domains")).andReturn();
        assertThat(domains.getResponse().getStatus()).isIn(401, 403);
    }

    private String state(String table, long id) {
        return jdbc.queryForObject(
                "SELECT \"STATE\" FROM \"CANDIDATE\".\"" + table + "\" WHERE \"ID\"=?",
                String.class,
                id);
    }
}
