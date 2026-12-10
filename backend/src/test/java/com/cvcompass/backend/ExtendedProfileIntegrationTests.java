package com.cvcompass.backend;

import static org.assertj.core.api.Assertions.assertThat;

import com.cvcompass.backend.candidate.service.CandidateQueryService;
import com.cvcompass.backend.mapping.dto.PersonalInfoDefinition;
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
import tools.jackson.databind.node.ObjectNode;

@SpringBootTest(properties = {"cv.mapping.enabled=false", "cv.candidate.publication.enabled=false"})
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@Transactional
class ExtendedProfileIntegrationTests {
    private static final IsolatedPostgresSchema DATABASE = new IsolatedPostgresSchema();
    @Autowired JdbcTemplate jdbc;
    @Autowired ObjectMapper json;
    @Autowired CandidateQueryService queries;
    @Autowired com.cvcompass.backend.mapping.service.MappingService mapping;
    @Autowired com.cvcompass.backend.candidate.service.CandidateRevisionService revisions;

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

    @Test
    void templateMergesAcrossDocumentsAndHrSalaryBeatsNewerDocument() throws Exception {
        long candidate = candidate();
        long older = document(candidate, "2026-01-01T00:00:00Z");
        long newer = document(candidate, "2026-01-02T00:00:00Z");
        for (long doc : new long[] {older, newer})
            jdbc.update(
                    "INSERT INTO \"CANDIDATE\".\"REFERENCES\" (\"CANDIDATE_ID\",\"STATE\",\"ORIGIN\",\"DOCUMENT_ID\",\"NAME_RAW\",\"NAME_FOLDED\",\"TITLE_RAW\",\"TITLE_FOLDED\",\"COMPANY_RAW\",\"COMPANY_FOLDED\",\"EMAIL\") VALUES (?,'UNVERIFIED','USER',?,'Synthetic Ref','synthetic ref','Lead','lead','Acme','acme','ref@example.invalid')",
                    candidate,
                    doc);
        jdbc.update(
                "INSERT INTO \"CANDIDATE\".\"ACHIEVEMENTS\" (\"CANDIDATE_ID\",\"STATE\",\"ORIGIN\",\"DOCUMENT_ID\",\"KIND\",\"NAME_RAW\",\"NAME_FOLDED\") VALUES (?,'UNVERIFIED','USER',?,'TRAINING','Synthetic Course','synthetic course')",
                candidate,
                older);
        jdbc.update(
                "INSERT INTO \"CANDIDATE\".\"SALARIES\" (\"CANDIDATE_ID\",\"STATE\",\"ORIGIN\",\"DOCUMENT_ID\",\"KIND\",\"RAW\",\"MIN_AMOUNT\",\"MAX_AMOUNT\",\"CURRENCY\",\"PERIOD\") VALUES (?,'EDITED','USER',?,'CURRENT','HR 30M',30000000,30000000,'VND','MONTH')",
                candidate,
                older);
        jdbc.update(
                "INSERT INTO \"CANDIDATE\".\"SALARIES\" (\"CANDIDATE_ID\",\"STATE\",\"ORIGIN\",\"DOCUMENT_ID\",\"RESULT_ID\",\"KIND\",\"RAW\") VALUES (?,'UNVERIFIED','MAPPING',?,?,'CURRENT','newer unparsed')",
                candidate,
                newer,
                mappingResult(newer));
        jdbc.update(
                "INSERT INTO \"CANDIDATE\".\"SALARIES\" (\"CANDIDATE_ID\",\"STATE\",\"ORIGIN\",\"DOCUMENT_ID\",\"KIND\",\"RAW\") VALUES (?,'UNVERIFIED','USER',?,'EXPECTED','khó nói')",
                candidate,
                newer);
        for (long doc : new long[] {older, newer})
            jdbc.update(
                    "INSERT INTO \"CANDIDATE\".\"LINKS\" (\"CANDIDATE_ID\",\"STATE\",\"ORIGIN\",\"DOCUMENT_ID\",\"URL_RAW\",\"URL_NORMALIZED\",\"KIND\") VALUES (?,'UNVERIFIED','USER',?,'github.com/abc','https://github.com/abc','GITHUB')",
                    candidate,
                    doc);
        jdbc.update(
                "UPDATE \"CANDIDATE\".\"PROFILES\" SET \"REFERENCES_ON_REQUEST\"=true WHERE \"CANDIDATE_ID\"=?",
                candidate);

        var template = queries.detail(candidate).template();
        assertThat(template.referencesOnRequest()).isTrue();
        assertThat(template.references()).hasSize(1);
        assertThat(template.references().getFirst().sources()).hasSize(2);
        assertThat(template.achievements()).hasSize(1);
        assertThat(template.links()).hasSize(1);
        assertThat(template.links().getFirst().sources()).hasSize(2);
        var current = template.salaries().current();
        assertThat(current.values())
                .containsEntry("raw", "HR 30M")
                .containsEntry("normalized", true);
        assertThat(current.sources()).hasSize(2);
        assertThat(template.salaries().expected().values())
                .containsEntry("raw", "khó nói")
                .containsEntry("normalized", false);

        var node = json.valueToTree(queries.detail(candidate)).path("template");
        assertThat(node.propertyNames())
                .containsExactly(
                        "references", "referencesOnRequest", "achievements", "salaries", "links");
        assertThat(node.path("salaries").propertyNames()).containsExactly("current", "expected");
        assertThat(node.path("salaries").path("current").propertyNames())
                .contains(
                        "id",
                        "state",
                        "origin",
                        "evidence",
                        "sources",
                        "raw",
                        "minAmount",
                        "maxAmount",
                        "currency",
                        "period",
                        "taxBasis",
                        "negotiable",
                        "normalized");
        assertThat(node.path("links").get(0).path("urlNormalized").asString())
                .isEqualTo("https://github.com/abc");
    }

    @Test
    void templateHidesDeletedRowsAndOtherCandidatesAndIsEmptyWithoutRows() {
        long candidate = candidate();
        long other = candidate();
        long doc = document(candidate, "2026-01-01T00:00:00Z");
        jdbc.update(
                "INSERT INTO \"CANDIDATE\".\"LINKS\" (\"CANDIDATE_ID\",\"STATE\",\"ORIGIN\",\"DOCUMENT_ID\",\"URL_RAW\",\"URL_NORMALIZED\",\"KIND\",\"DELETED\") VALUES (?,'EDITED','USER',?,'x.invalid/a','https://x.invalid/a','OTHER',true)",
                candidate,
                doc);
        jdbc.update(
                "INSERT INTO \"CANDIDATE\".\"LINKS\" (\"CANDIDATE_ID\",\"STATE\",\"ORIGIN\",\"URL_RAW\",\"URL_NORMALIZED\",\"KIND\") VALUES (?,'EDITED','USER','x.invalid/b','https://x.invalid/b','OTHER')",
                other);
        var template = queries.detail(candidate).template();
        assertThat(template.links()).isEmpty();
        assertThat(template.references()).isEmpty();
        assertThat(template.achievements()).isEmpty();
        assertThat(template.referencesOnRequest()).isFalse();
        assertThat(template.salaries().current()).isNull();
        assertThat(template.salaries().expected()).isNull();
        assertThat(queries.detail(other).template().links()).hasSize(1);
    }

    @Test
    void unreviewedMappingSalaryIsNormalizedOnlyWhenParserIsSure() throws Exception {
        long candidate = candidate();
        long doc = document(candidate, "2026-01-01T00:00:00Z");
        long result = mappingResult(doc);
        String[][] cases = {
            {"CURRENT", "15 triệu", "false"},
            {"EXPECTED", "15 triệu + thưởng", "false"}
        };
        for (var c : cases)
            jdbc.update(
                    "INSERT INTO \"CANDIDATE\".\"SALARIES\" (\"CANDIDATE_ID\",\"STATE\",\"ORIGIN\",\"DOCUMENT_ID\",\"RESULT_ID\",\"KIND\",\"RAW\",\"MIN_AMOUNT\",\"MAX_AMOUNT\") VALUES (?,'UNVERIFIED','MAPPING',?,?,?,?,15000000,15000000)",
                    candidate,
                    doc,
                    result,
                    c[0],
                    c[1]);
        var salaries = queries.detail(candidate).template().salaries();
        assertThat(salaries.current().values()).containsEntry("normalized", false);
        assertThat(salaries.expected().values()).containsEntry("normalized", false);
        jdbc.update(
                "UPDATE \"CANDIDATE\".\"SALARIES\" SET \"RAW\"='15-20 triệu/tháng' WHERE \"CANDIDATE_ID\"=? AND \"KIND\"='CURRENT'",
                candidate);
        assertThat(queries.detail(candidate).template().salaries().current().values())
                .containsEntry("normalized", true);
    }

    @Test
    void profileBasicCarriesDerivedProvincesWithoutTouchingStoredBasic() {
        long candidate = candidate();
        jdbc.update(
                "UPDATE \"CANDIDATE\".\"PROFILES\" SET \"HOMETOWN_PROVINCE\"='Nghệ An',\"LOCATION_PROVINCE\"='Hà Nội' WHERE \"CANDIDATE_ID\"=?",
                candidate);
        var basic = queries.detail(candidate).basic();
        assertThat(basic.path("hometownProvince").asString()).isEqualTo("Nghệ An");
        assertThat(basic.path("locationProvince").asString()).isEqualTo("Hà Nội");
        assertThat(
                        jdbc.queryForObject(
                                "SELECT \"BASIC\"::text FROM \"CANDIDATE\".\"PROFILES\" WHERE \"CANDIDATE_ID\"=?",
                                String.class,
                                candidate))
                .doesNotContain("Province");
    }

    @Test
    void liveRowKeepsGroupWhenOtherDocumentRowIsDeletedAndKindsStaySeparate() throws Exception {
        long candidate = candidate();
        long older = document(candidate, "2026-01-01T00:00:00Z");
        long newer = document(candidate, "2026-01-02T00:00:00Z");
        long result = mappingResult(newer);
        String ach =
                "INSERT INTO \"CANDIDATE\".\"ACHIEVEMENTS\" (\"CANDIDATE_ID\",\"STATE\",\"ORIGIN\",\"DOCUMENT_ID\",\"RESULT_ID\",\"KIND\",\"NAME_RAW\",\"NAME_FOLDED\",\"DELETED\") VALUES (?,'UNVERIFIED','MAPPING',?,?,?,'Synthetic Award','synthetic award',?)";
        jdbc.update(ach, candidate, newer, result, "ACHIEVEMENT", false);
        jdbc.update(
                ach.replace("'MAPPING',?,?", "'USER',?,NULL"),
                candidate,
                older,
                "ACHIEVEMENT",
                true);
        jdbc.update(ach, candidate, newer, result, "TRAINING", false);
        var achievements = queries.detail(candidate).template().achievements();
        assertThat(achievements).hasSize(2);
        assertThat(achievements).allSatisfy(item -> assertThat(item.sources()).hasSize(1));

        long other = candidate();
        long d1 = document(other, "2026-01-01T00:00:00Z");
        long d2 = document(other, "2026-01-02T00:00:00Z");
        long r1 = mappingResult(d1);
        long r2 = mappingResult(d2);
        String salary =
                "INSERT INTO \"CANDIDATE\".\"SALARIES\" (\"CANDIDATE_ID\",\"STATE\",\"ORIGIN\",\"DOCUMENT_ID\",\"RESULT_ID\",\"KIND\",\"RAW\") VALUES (?,'UNVERIFIED','MAPPING',?,?,'CURRENT',?)";
        jdbc.update(salary, other, d1, r1, "old 10 triệu/tháng");
        jdbc.update(salary, other, d2, r2, "new 12 triệu/tháng");
        var current = queries.detail(other).template().salaries().current();
        assertThat(current.documentId()).isEqualTo(d2);
        assertThat(current.values()).containsEntry("raw", "new 12 triệu/tháng");
        assertThat(current.sources()).hasSize(2);
    }

    @Test
    void confirmedMappingSalaryStillFollowsParser() throws Exception {
        long candidate = candidate();
        long doc = document(candidate, "2026-01-01T00:00:00Z");
        jdbc.update(
                "INSERT INTO \"CANDIDATE\".\"SALARIES\" (\"CANDIDATE_ID\",\"STATE\",\"ORIGIN\",\"DOCUMENT_ID\",\"RESULT_ID\",\"KIND\",\"RAW\",\"MIN_AMOUNT\",\"MAX_AMOUNT\") VALUES (?,'CONFIRMED','MAPPING',?,?,'CURRENT','15 triệu',15000000,15000000)",
                candidate,
                doc,
                mappingResult(doc));
        assertThat(queries.detail(candidate).template().salaries().current().values())
                .containsEntry("normalized", false);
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

    @Test
    void deletedLanguagesEducationsAndCertificatesAreExcluded() {
        long candidate = candidate();
        jdbc.update(
                "INSERT INTO \"CANDIDATE\".\"LANGUAGES\" (\"CANDIDATE_ID\",\"STATE\",\"ORIGIN\",\"LANGUAGE_RAW\",\"LANGUAGE_FOLDED\",\"DELETED\") VALUES (?,'EDITED','USER','Synthetic Tongue','synthetic tongue',true)",
                candidate);
        jdbc.update(
                "INSERT INTO \"CANDIDATE\".\"EDUCATIONS\" (\"CANDIDATE_ID\",\"STATE\",\"ORIGIN\",\"SCHOOL_RAW\",\"SCHOOL_FOLDED\",\"DELETED\") VALUES (?,'EDITED','USER','Synthetic Uni','synthetic uni',true)",
                candidate);
        jdbc.update(
                "INSERT INTO \"CANDIDATE\".\"CERTIFICATES\" (\"CANDIDATE_ID\",\"STATE\",\"ORIGIN\",\"NAME_RAW\",\"NAME_FOLDED\",\"DELETED\") VALUES (?,'EDITED','USER','Synthetic Cert','synthetic cert',true)",
                candidate);
        var extended = queries.detail(candidate).extended();
        assertThat(extended.languages()).isEmpty();
        assertThat(extended.educations()).isEmpty();
        assertThat(extended.certificates()).isEmpty();
    }

    @Test
    void hrRowBeatsNewerDocumentRow() throws Exception {
        long candidate = candidate();
        long older = document(candidate, "2026-01-01T00:00:00Z");
        long newer = document(candidate, "2026-01-02T00:00:00Z");
        jdbc.update(
                "INSERT INTO \"CANDIDATE\".\"SKILLS\" (\"CANDIDATE_ID\",\"STATE\",\"ORIGIN\",\"DOCUMENT_ID\",\"NAME_RAW\",\"NAME_FOLDED\") VALUES (?,'EDITED','USER',?,'Hr Skill','synthetic skill')",
                candidate,
                older);
        jdbc.update(
                "INSERT INTO \"CANDIDATE\".\"SKILLS\" (\"CANDIDATE_ID\",\"STATE\",\"ORIGIN\",\"DOCUMENT_ID\",\"RESULT_ID\",\"NAME_RAW\",\"NAME_FOLDED\") VALUES (?,'UNVERIFIED','MAPPING',?,?,'Newer Skill','synthetic skill')",
                candidate,
                newer,
                mappingResult(newer));
        var skills = queries.detail(candidate).extended().skills();
        assertThat(skills).hasSize(1);
        assertThat(skills.getFirst().values()).containsEntry("nameRaw", "Hr Skill");
        assertThat(skills.getFirst().state()).isEqualTo("EDITED");
        assertThat(skills.getFirst().sources()).hasSize(2);
    }

    @Test
    void productsOfTwoPositionsInOneGroupMergeAcrossDocuments() {
        long candidate = candidate();
        long older = document(candidate, "2026-01-01T00:00:00Z");
        long newer = document(candidate, "2026-01-02T00:00:00Z");
        var first = groupedExperience(candidate, older);
        var second = groupedExperience(candidate, newer);
        product(candidate, first, older, "Alpha", "alpha", null, null, false);
        product(candidate, second, newer, "Alpha", "alpha", "BANKING", null, false);
        var groups = queries.detail(candidate);
        assertThat(groups.experienceGroups()).hasSize(1);
        var products = groups.extended().products();
        assertThat(products).hasSize(1);
        assertThat(products.getFirst().documentId()).isEqualTo(newer);
        assertThat(products.getFirst().sources()).hasSize(2);
    }

    @Test
    void productWithoutDomainHasNoLabel() {
        long candidate = candidate();
        var experience = experience(candidate, false);
        product(candidate, experience, null, "Alpha", "alpha", null, null, false);
        var values = queries.detail(candidate).extended().products().getFirst().values();
        assertThat(values).containsEntry("domainCode", null).containsEntry("domainLabel", null);
    }

    @Test
    void historySnapshotKeepsExtendedButNotDerivedSummaries() {
        long candidate = candidate();
        skill(
                candidate,
                document(candidate, "2026-01-01T00:00:00Z"),
                "Synthetic Tool",
                "synthetic tool",
                false);
        var profile = queries.detail(candidate);
        revisions.revision(candidate, profile.version(), "synthetic", "TEST", null, profile);
        var after = revisions.history(candidate, null, 10).getFirst().after();
        assertThat(after.has("extended")).isTrue();
        assertThat(after.path("extended").path("skills")).hasSize(1);
        assertThat(after.has("experienceSummary")).isFalse();
        assertThat(after.has("experienceGroups")).isFalse();
    }

    /** Minimal valid MAPPING.RESULTS row for a document, so ORIGIN=MAPPING rows satisfy V18. */
    private long mappingResult(long document) throws Exception {
        var tree =
                (ObjectNode)
                        json.readTree(
                                getClass()
                                        .getResourceAsStream(
                                                "/mapping/personal-info-config-v3.5.json"));
        tree.put("revision", "synthetic-extended-" + UUID.randomUUID());
        var definition = json.treeToValue(tree, PersonalInfoDefinition.class);
        long config = mapping.register(definition.revision(), definition);
        long ocrJob =
                jdbc.queryForObject(
                        "INSERT INTO \"INGESTION\".\"PROCESSING_JOBS\" (\"CV_DOCUMENT_ID\",\"STATUS\") VALUES (?,'PENDING') RETURNING \"ID\"",
                        Long.class,
                        document);
        long extraction =
                jdbc.queryForObject(
                        "INSERT INTO \"INGESTION\".\"EXTRACTIONS\" (\"CV_DOCUMENT_ID\",\"PROCESSING_JOB_ID\",\"EXTRACTION_METHOD\") VALUES (?,?,'OCR') RETURNING \"ID\"",
                        Long.class,
                        document,
                        ocrJob);
        long job =
                jdbc.queryForObject(
                        "INSERT INTO \"MAPPING\".\"JOBS\" (\"EXTRACTION_ID\",\"CONFIG_ID\",\"ENGINE_VERSION\") VALUES (?,?,'synthetic-engine') RETURNING \"ID\"",
                        Long.class,
                        extraction,
                        config);
        return jdbc.queryForObject(
                "INSERT INTO \"MAPPING\".\"RESULTS\" (\"JOB_ID\",\"SCHEMA_VERSION\",\"QUALITY\",\"DIGEST\",\"RESULT\") VALUES (?,3,'NEEDS_REVIEW',?,'{}'::jsonb) RETURNING \"ID\"",
                Long.class,
                job,
                "a".repeat(64));
    }

    private UUID groupedExperience(long candidate, long document) {
        var id = UUID.randomUUID();
        jdbc.update(
                "INSERT INTO \"CANDIDATE\".\"EXPERIENCES\" (\"ID\",\"CANDIDATE_ID\",\"DATA\",\"STATE\",\"ORIGIN\",\"DOCUMENT_ID\",\"START_DATE\",\"START_PRECISION\",\"END_DATE\",\"END_PRECISION\") VALUES (?,?,'{\"company\":{\"raw\":\"Synthetic Co\"},\"title\":{\"raw\":\"Synthetic Role\"}}'::jsonb,'EDITED','USER',?,'2020-01-01','DAY','2022-12-31','DAY')",
                id,
                candidate,
                document);
        return id;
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
