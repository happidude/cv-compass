package com.cvcompass.backend;

import static org.assertj.core.api.Assertions.assertThat;

import com.cvcompass.backend.candidate.service.CandidateQueryService;
import com.cvcompass.backend.candidate.service.CandidateRevisionService;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestContextManager;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

@SpringBootTest(properties = {"cv.mapping.enabled=false", "cv.candidate.publication.enabled=false"})
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@Transactional
class ProfileDocumentSourceIntegrationTests {
    private static final IsolatedPostgresSchema DATABASE = new IsolatedPostgresSchema();
    @Autowired JdbcTemplate jdbc;
    @Autowired ObjectMapper json;
    @Autowired CandidateQueryService queries;
    @Autowired CandidateRevisionService revisions;

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) throws Exception {
        DATABASE.configure(registry);
    }

    @AfterAll
    static void cleanup() throws Exception {
        new TestContextManager(ProfileDocumentSourceIntegrationTests.class)
                .getTestContext()
                .markApplicationContextDirty(DirtiesContext.HierarchyMode.EXHAUSTIVE);
        DATABASE.close();
    }

    @Test
    void basicSourceReflectsEveryLinkedDocumentNotJustTheNewest() {
        long none = candidate("MAPPING");
        assertThat(queries.detail(none).basicSource()).isNull();
        assertThat(queries.detail(none).basicAutoApproved()).isFalse();

        long onlyImport = candidate("MAPPING");
        document(onlyImport, true);
        assertThat(queries.detail(onlyImport).basicSource()).isEqualTo("IMPORT");
        assertThat(queries.detail(onlyImport).basicAutoApproved()).isTrue();

        long onlyUpload = candidate("MAPPING");
        document(onlyUpload, false);
        assertThat(queries.detail(onlyUpload).basicSource()).isEqualTo("UPLOAD");
        assertThat(queries.detail(onlyUpload).basicAutoApproved()).isFalse();

        long uploadThenImport = candidate("MAPPING");
        document(uploadThenImport, false);
        document(uploadThenImport, true);
        assertThat(queries.detail(uploadThenImport).basicSource()).isEqualTo("UPLOAD");

        long importThenUpload = candidate("MAPPING");
        document(importThenUpload, true);
        document(importThenUpload, false);
        assertThat(queries.detail(importThenUpload).basicSource()).isEqualTo("UPLOAD");

        long userBasic = candidate("USER");
        document(userBasic, true);
        assertThat(queries.detail(userBasic).basicSource()).isNull();
    }

    @Test
    void itemsExposeDocumentSourceAndAutoApprovedOnlyForUntouchedImports() {
        long candidate = candidate("MAPPING");
        long imported = document(candidate, true);
        long uploaded = document(candidate, false);
        var auto = experience(candidate, imported, "UNVERIFIED", "MAPPING");
        var edited = experience(candidate, imported, "EDITED", "USER");
        var viaUpload = experience(candidate, uploaded, "UNVERIFIED", "MAPPING");
        var experiences = queries.detail(candidate).experiences();
        assertThat(experiences)
                .filteredOn(e -> e.id().equals(auto))
                .allMatch(e -> "IMPORT".equals(e.documentSource()) && e.autoApproved());
        assertThat(experiences)
                .filteredOn(e -> e.id().equals(edited))
                .allMatch(e -> "IMPORT".equals(e.documentSource()) && !e.autoApproved());
        assertThat(experiences)
                .filteredOn(e -> e.id().equals(viaUpload))
                .allMatch(e -> "UPLOAD".equals(e.documentSource()) && !e.autoApproved());
        var node = json.valueToTree(queries.detail(candidate));
        assertThat(node.path("basicSource").asString()).isEqualTo("UPLOAD");
        assertThat(node.path("basicAutoApproved").asBoolean()).isFalse();
        // The flag is derived, so assert it really reaches the serialized JSON.
        var autoNode =
                java.util.stream.StreamSupport.stream(node.path("experiences").spliterator(), false)
                        .filter(e -> auto.toString().equals(e.path("id").asString()))
                        .findFirst()
                        .orElseThrow();
        assertThat(autoNode.path("autoApproved").isBoolean()).isTrue();
        assertThat(autoNode.path("autoApproved").asBoolean()).isTrue();
        for (var e : node.path("experiences")) assertThat(e.has("autoApproved")).isTrue();
    }

    @Test
    void extendedItemJsonCarriesAutoApproved() {
        long candidate = candidate("MAPPING");
        long imported = document(candidate, true);
        jdbc.update(
                "INSERT INTO \"CANDIDATE\".\"LANGUAGES\" (\"CANDIDATE_ID\",\"DOCUMENT_ID\",\"STATE\",\"ORIGIN\",\"LANGUAGE_RAW\",\"LANGUAGE_FOLDED\",\"LANGUAGE_CODE\") VALUES (?,?,'UNVERIFIED','USER','Synthetic English','synthetic english','en')",
                candidate,
                imported);
        var languages =
                json.valueToTree(queries.detail(candidate)).path("extended").path("languages");
        assertThat(languages.size()).isEqualTo(1);
        assertThat(languages.get(0).path("autoApproved").isBoolean()).isTrue();
        assertThat(languages.get(0).path("autoApproved").asBoolean()).isFalse();
    }

    @Test
    void historyCarriesActionLabelAndChangesWithoutDerivedSourceFlags() {
        long candidate = candidate("MAPPING");
        document(candidate, true);
        var before = queries.detail(candidate);
        revisions.revision(
                candidate, before.version(), "synthetic-hr", "EDIT_BASIC", before, before);
        var entry = revisions.history(candidate, null, 10).getFirst();
        assertThat(entry.actionLabel()).isEqualTo("Sửa thông tin cá nhân");
        assertThat(entry.changes()).isNotNull();
        var snapshot = entry.after().toString();
        assertThat(snapshot)
                .doesNotContain("documentSource")
                .doesNotContain("basicSource")
                .doesNotContain("autoApproved")
                .doesNotContain("basicAutoApproved");
    }

    private long candidate(String basicOrigin) {
        long id =
                jdbc.queryForObject(
                        "INSERT INTO \"CANDIDATE\".\"CANDIDATES\" (\"CREATED_AT\") VALUES (CURRENT_TIMESTAMP) RETURNING \"ID\"",
                        Long.class);
        jdbc.update(
                "INSERT INTO \"CANDIDATE\".\"PROFILES\" (\"CANDIDATE_ID\",\"BASIC_STATE\",\"BASIC_ORIGIN\") VALUES (?,?,?)",
                id,
                "MAPPING".equals(basicOrigin) ? "UNVERIFIED" : "EDITED",
                basicOrigin);
        return id;
    }

    private long document(long candidate, boolean imported) {
        Long batch =
                imported
                        ? jdbc.queryForObject(
                                "INSERT INTO \"INGESTION\".\"IMPORT_BATCHES\" (\"TOTAL_FILES\",\"STATUS\") VALUES (1,'COMPLETED') RETURNING \"ID\"",
                                Long.class)
                        : null;
        return jdbc.queryForObject(
                """
                INSERT INTO "INGESTION"."DOCUMENTS" ("CANDIDATE_ID","BATCH_ID","ORIGINAL_FILENAME","STORAGE_PATH","FILE_SIZE","MIME_TYPE","SHA256","STATUS")
                VALUES (?,?,'synthetic.pdf','synthetic.pdf',1,'application/pdf',?,'COMPLETED') RETURNING "ID"
                """,
                Long.class,
                candidate,
                batch,
                UUID.randomUUID().toString().replace("-", "").repeat(2));
    }

    private UUID experience(long candidate, long document, String state, String origin) {
        var id = UUID.randomUUID();
        jdbc.update(
                "INSERT INTO \"CANDIDATE\".\"EXPERIENCES\" (\"ID\",\"CANDIDATE_ID\",\"DATA\",\"STATE\",\"ORIGIN\",\"DOCUMENT_ID\") VALUES (?,?,'{}'::jsonb,?,?,?)",
                id,
                candidate,
                state,
                origin,
                document);
        return id;
    }
}
