package com.cvcompass.backend;

import static org.assertj.core.api.Assertions.assertThat;

import com.cvcompass.backend.candidate.service.CandidateQueryService;
import java.time.OffsetDateTime;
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
class ExtendedProfileIntegrationTests {
    private static final IsolatedPostgresSchema DATABASE = new IsolatedPostgresSchema();
    @Autowired JdbcTemplate jdbc;
    @Autowired ObjectMapper json;
    @Autowired CandidateQueryService queries;

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) throws Exception {
        DATABASE.configure(registry);
    }

    @AfterAll
    static void cleanup() throws Exception {
        new TestContextManager(ExtendedProfileIntegrationTests.class)
                .getTestContext()
                .markApplicationContextDirty(DirtiesContext.HierarchyMode.EXHAUSTIVE);
        DATABASE.close();
    }

    @Test
    void profileExposesMergedNotDeletedExtendedRowsWithSources() throws Exception {
        long candidate =
                jdbc.queryForObject(
                        "INSERT INTO \"CANDIDATE\".\"CANDIDATES\" (\"CREATED_AT\") VALUES (CURRENT_TIMESTAMP) RETURNING \"ID\"",
                        Long.class);
        jdbc.update(
                "INSERT INTO \"CANDIDATE\".\"PROFILES\" (\"CANDIDATE_ID\") VALUES (?)", candidate);
        long older = document(candidate, "2026-01-01T00:00:00Z");
        long newer = document(candidate, "2026-01-02T00:00:00Z");
        var live = experience(candidate, false);
        var gone = experience(candidate, true);

        skill(candidate, older, "Synthetic Tool", "synthetic tool", false);
        skill(candidate, newer, "synthetic  TOOL", "synthetic tool", false);
        skill(candidate, newer, "Removed Tool", "removed tool", true);
        jdbc.update(
                "INSERT INTO \"CANDIDATE\".\"LANGUAGES\" (\"CANDIDATE_ID\",\"STATE\",\"ORIGIN\",\"DOCUMENT_ID\",\"LANGUAGE_RAW\",\"LANGUAGE_FOLDED\",\"LANGUAGE_CODE\",\"LEVEL_RAW\") VALUES (?,'UNVERIFIED','USER',?,'Tiếng Anh','tieng anh','en','B2')",
                candidate,
                older);
        jdbc.update(
                "INSERT INTO \"CANDIDATE\".\"CERTIFICATES\" (\"CANDIDATE_ID\",\"STATE\",\"ORIGIN\",\"NAME_RAW\",\"NAME_FOLDED\",\"ISSUER_RAW\",\"YEAR\") VALUES (?,'EDITED','USER','Synthetic Cert','synthetic cert','Synthetic Body',2020)",
                candidate);
        jdbc.update(
                "INSERT INTO \"CANDIDATE\".\"EDUCATIONS\" (\"CANDIDATE_ID\",\"STATE\",\"ORIGIN\",\"DOCUMENT_ID\",\"SCHOOL_RAW\",\"SCHOOL_FOLDED\",\"DEGREE_RAW\",\"DEGREE_LEVEL\",\"START_DATE\",\"START_PRECISION\",\"END_DATE\",\"END_PRECISION\") VALUES (?,'UNVERIFIED','USER',?,'Synthetic Uni','synthetic uni','Cử nhân','BACHELOR','2010-01-01','YEAR','2014-01-01','YEAR')",
                candidate,
                older);
        jdbc.update(
                "INSERT INTO \"CANDIDATE\".\"EDUCATIONS\" (\"CANDIDATE_ID\",\"STATE\",\"ORIGIN\",\"DOCUMENT_ID\",\"SCHOOL_RAW\",\"SCHOOL_FOLDED\",\"DEGREE_RAW\",\"DEGREE_LEVEL\",\"START_DATE\",\"START_PRECISION\",\"END_DATE\",\"END_PRECISION\") VALUES (?,'UNVERIFIED','USER',?,'Synthetic Uni','synthetic uni','Cu nhan','BACHELOR','2010-01-01','YEAR','2014-01-01','YEAR')",
                candidate,
                newer);
        product(candidate, live, newer, "Alpha", "alpha", "BANKING", null, false);
        product(candidate, live, null, "Beta", "beta", "OTHER", "Synthetic Field", false);
        product(candidate, gone, newer, "Hidden", "hidden", "BANKING", null, false);

        var extended = queries.detail(candidate).extended();
        assertThat(extended.skills()).hasSize(1);
        assertThat(extended.skills().getFirst().documentId()).isEqualTo(newer);
        assertThat(extended.skills().getFirst().sources()).hasSize(2);
        assertThat(extended.languages().getFirst().values())
                .containsEntry("languageCode", "en")
                .containsEntry("levelRaw", "B2");
        assertThat(extended.certificates().getFirst().values()).containsEntry("year", 2020);
        assertThat(extended.educations()).hasSize(1);
        assertThat(extended.educations().getFirst().sources()).hasSize(2);
        assertThat(extended.educations().getFirst().values())
                .containsEntry("degreeLevel", "BACHELOR")
                .containsEntry("startDate", "2010-01-01")
                .containsEntry("startPrecision", "YEAR");
        assertThat(extended.products())
                .extracting(item -> item.values().get("nameRaw"))
                .containsExactly("Alpha", "Beta");
        assertThat(extended.products().getFirst().values())
                .containsEntry("domainLabel", "Ngân hàng")
                .containsEntry("experienceId", live.toString());
        assertThat(extended.products().get(1).values())
                .containsEntry("domainOtherLabel", "Synthetic Field");
        var node = json.valueToTree(queries.detail(candidate));
        assertThat(node.path("extended").path("skills").get(0).path("nameRaw").asString())
                .isEqualTo("synthetic  TOOL");
        assertThat(node.path("extended").path("skills").get(0).path("evidence").isObject())
                .isTrue();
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
                OffsetDateTime.parse(importedAt));
    }

    private UUID experience(long candidate, boolean deleted) {
        var id = UUID.randomUUID();
        jdbc.update(
                "INSERT INTO \"CANDIDATE\".\"EXPERIENCES\" (\"ID\",\"CANDIDATE_ID\",\"DATA\",\"STATE\",\"ORIGIN\",\"DELETED\") VALUES (?,?,'{}'::jsonb,'EDITED','USER',?)",
                id,
                candidate,
                deleted);
        return id;
    }

    private void skill(long candidate, long document, String raw, String folded, boolean deleted) {
        jdbc.update(
                "INSERT INTO \"CANDIDATE\".\"SKILLS\" (\"CANDIDATE_ID\",\"STATE\",\"ORIGIN\",\"DOCUMENT_ID\",\"NAME_RAW\",\"NAME_FOLDED\",\"DELETED\") VALUES (?,'UNVERIFIED','USER',?,?,?,?)",
                candidate,
                document,
                raw,
                folded,
                deleted);
    }

    private void product(
            long candidate,
            UUID experience,
            Long document,
            String raw,
            String folded,
            String domain,
            String other,
            boolean deleted) {
        jdbc.update(
                "INSERT INTO \"CANDIDATE\".\"EXPERIENCE_PRODUCTS\" (\"CANDIDATE_ID\",\"STATE\",\"ORIGIN\",\"DOCUMENT_ID\",\"EXPERIENCE_ID\",\"NAME_RAW\",\"NAME_FOLDED\",\"DOMAIN_CODE\",\"DOMAIN_OTHER_LABEL\",\"DELETED\") VALUES (?,'UNVERIFIED','USER',?,?,?,?,?,?,?)",
                candidate,
                document,
                experience,
                raw,
                folded,
                domain,
                other,
                deleted);
    }
}
