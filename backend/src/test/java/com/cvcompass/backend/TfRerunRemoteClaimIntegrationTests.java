package com.cvcompass.backend;

import static org.assertj.core.api.Assertions.assertThat;

import com.cvcompass.backend.ingestion.dto.OcrAttemptKey;
import com.cvcompass.backend.ingestion.dto.OcrClaimRequest;
import com.cvcompass.backend.ingestion.entity.CvDocument;
import com.cvcompass.backend.ingestion.entity.CvProcessingJob;
import com.cvcompass.backend.ingestion.enums.DocumentStatus;
import com.cvcompass.backend.ingestion.enums.JobStatus;
import com.cvcompass.backend.ingestion.repository.CvDocumentRepository;
import com.cvcompass.backend.ingestion.repository.CvProcessingJobRepository;
import com.cvcompass.backend.ingestion.service.OcrJobService;
import com.cvcompass.backend.mapping.dto.MappingDefinition;
import com.cvcompass.backend.mapping.dto.MappingDefinition.Field;
import com.cvcompass.backend.mapping.repository.MappingRepository;
import com.cvcompass.backend.mapping.service.MappingDigests;
import com.cvcompass.backend.mapping.service.MappingRemoteFixtures;
import com.cvcompass.backend.mapping.service.MappingRemoteService;
import com.cvcompass.backend.mapping.service.MappingService;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestContextManager;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * TF-FIX F2 without a wrapping test transaction: the real remote claim, committed attempts and
 * operational log events. Synthetic data only.
 */
@SpringBootTest(
        properties = {
            "cv.ocr.enabled=true",
            "cv.mapping.remote.enabled=true",
            "cv.candidate.publication.enabled=false"
        })
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@ExtendWith(OutputCaptureExtension.class)
class TfRerunRemoteClaimIntegrationTests {
    private static final IsolatedPostgresSchema DATABASE = new IsolatedPostgresSchema();
    private static final String HASH = MappingDigests.sha256("synthetic-lease-token-only");
    private static final String V3 = "llm-extraction/3.0";
    @Autowired MappingService mapping;
    @Autowired MappingRepository jobs;
    @Autowired MappingRemoteService remote;
    @Autowired OcrJobService ocr;
    @Autowired JdbcTemplate jdbc;
    @Autowired CvDocumentRepository documents;
    @Autowired CvProcessingJobRepository ocrJobs;
    @Autowired ObjectMapper json;

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) throws Exception {
        DATABASE.configure(registry);
    }

    @AfterAll
    static void cleanup() throws Exception {
        new TestContextManager(TfRerunRemoteClaimIntegrationTests.class)
                .getTestContext()
                .markApplicationContextDirty(DirtiesContext.HierarchyMode.EXHAUSTIVE);
        DATABASE.close();
    }

    @BeforeEach
    void reset() {
        assertThat(jdbc.queryForObject("SELECT current_database()", String.class))
                .isEqualTo(DATABASE.databaseName());
        jdbc.execute(
                "TRUNCATE \"INGESTION\".\"DOCUMENTS\",\"MAPPING\".\"RESULTS\",\"MAPPING\".\"ATTEMPTS\",\"MAPPING\".\"JOBS\" CASCADE");
        jdbc.update(
                "UPDATE \"MAPPING\".\"SETTINGS\" SET \"ACTIVE_CONFIG_ID\"=NULL,\"SCAN_AFTER_ID\"=0,\"SCAN_UPPER_ID\"=NULL");
    }

    private CvDocument document() {
        var doc = new CvDocument();
        doc.setOriginalFilename("synthetic.pdf");
        doc.setStoragePath(UUID.randomUUID() + ".pdf");
        doc.setFileSize(1024L);
        doc.setMimeType("application/pdf");
        doc.setSha256("a".repeat(64));
        doc.setStatus(DocumentStatus.PENDING);
        return documents.saveAndFlush(doc);
    }

    /** A new-protocol OCR job that is PENDING until {@link #finish}. */
    private String start(CvDocument doc) {
        var job = new CvProcessingJob();
        job.setDocument(doc);
        job.setStatus(JobStatus.PENDING);
        job.setProfileRevision("synthetic-" + UUID.randomUUID());
        job.setGeneration(1 + ocrJobs.findAll().size());
        job.setMaxAttempts(3);
        job.setAttemptsStarted(0);
        job.setNextAttemptAt(Instant.parse("2026-01-01T00:00:00Z"));
        job.setAdmissionSnapshot(Map.of("synthetic_only", true));
        ocrJobs.saveAndFlush(job);
        return job.getProfileRevision();
    }

    private long finish(String revision) {
        var request = new OcrClaimRequest("synthetic_worker", UUID.randomUUID(), HASH, revision);
        var claim = ocr.claim(request).orElseThrow();
        var envelope = (ObjectNode) json.readTree(OcrFixtures.success(claim));
        var result = (ObjectNode) envelope.path("ocr_result");
        result.put("schema_version", "cv-compass.ocr/2.0");
        var page = (ObjectNode) result.path("pages").get(0);
        page.remove("text");
        page.put("raw_text", MappingRemoteFixtures.RAW);
        return ocr.complete(
                        new OcrAttemptKey(claim.attemptId(), request.workerId(), HASH),
                        envelope.toString())
                .extractionId();
    }

    private long extraction(CvDocument doc) {
        return finish(start(doc));
    }

    private int claimV3() {
        var body = MappingRemoteFixtures.claimBody();
        body.putArray("engineVersions").removeAll().add(V3);
        return remote.claim("synthetic_worker", UUID.randomUUID(), HASH, body.toString()).status();
    }

    private long attemptsOn(long extraction) {
        return jdbc.queryForObject(
                "SELECT count(*) FROM \"MAPPING\".\"ATTEMPTS\" a JOIN \"MAPPING\".\"JOBS\" j ON j.\"ID\"=a.\"JOB_ID\" WHERE j.\"EXTRACTION_ID\"=? AND j.\"ENGINE_VERSION\"=?",
                Long.class,
                extraction,
                V3);
    }

    @Test
    void rerunClaimsEachDocumentOnceOnOcr21ThroughTheRealRemoteClaim(CapturedOutput output) {
        var definition = MappingRemoteFixtures.definitionV3();
        long config = mapping.register(definition.revision(), definition);
        int n = 3;
        var docs = new ArrayList<CvDocument>();
        var oldIds = new ArrayList<Long>();
        for (int i = 0; i < n; i++) {
            var doc = document();
            docs.add(doc);
            oldIds.add(extraction(doc));
        }
        // OCR rerun is queued, then v6 is enabled and scanned while the llm-worker is stopped.
        var revisions = new ArrayList<String>();
        for (var doc : docs) revisions.add(start(doc));
        mapping.activate(config);
        // An early-created v6 job on an old extraction (e.g. from a remap) must never run.
        jobs.enqueue(oldIds.getFirst(), config, V3, 5);
        while (mapping.scan(2) == 2) {}
        assertThat(claimV3()).isEqualTo(204);
        var fresh = new ArrayList<Long>();
        for (String revision : revisions) fresh.add(finish(revision));
        while (mapping.scan(2) == 2) {}
        int created = 0;
        while (claimV3() == 201) created++;
        assertThat(created).isEqualTo(n);
        for (long id : fresh) assertThat(attemptsOn(id)).isEqualTo(1);
        for (long id : oldIds) assertThat(attemptsOn(id)).isZero();
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM \"MAPPING\".\"ATTEMPTS\" a JOIN \"MAPPING\".\"JOBS\" j ON j.\"ID\"=a.\"JOB_ID\" WHERE j.\"ENGINE_VERSION\"=?",
                                Long.class,
                                V3))
                .isEqualTo(n);
        assertThat(
                        jdbc.queryForObject(
                                "SELECT \"STATUS\"||':'||\"ERROR_CODE\" FROM \"MAPPING\".\"JOBS\" WHERE \"EXTRACTION_ID\"=?",
                                String.class,
                                oldIds.getFirst()))
                .isEqualTo("FAILED:EXTRACTION_SUPERSEDED");
        // The scan close-out is logged with its own event, not as an attempt failure.
        assertThat(output.getAll()).contains("MAPPING_JOB_SUPERSEDED");
        assertThat(output.getAll()).doesNotContain("MAPPING_ATTEMPT_FAILED");
    }

    @Test
    void localFailAndReapKeepTheAttemptFailedEvent(CapturedOutput output) {
        long config =
                mapping.register(
                        "synthetic-" + UUID.randomUUID(),
                        new MappingDefinition(
                                1,
                                List.of(
                                        new Field(
                                                "sample", "STRING", "PAGE", "FIRST_LINE", null))));
        long first = extraction(document());
        long second = extraction(document());
        jobs.enqueue(first, config, "literal-mapping/1.0", 3);
        jobs.enqueue(second, config, "literal-mapping/1.0", 3);
        var claimed = mapping.claim().orElseThrow();
        mapping.fail(claimed);
        assertThat(output.getAll()).contains("MAPPING_ATTEMPT_FAILED");
        mapping.claim().orElseThrow();
        jdbc.update(
                "UPDATE \"MAPPING\".\"JOBS\" SET \"LEASE_EXPIRES_AT\"=clock_timestamp()-interval '1 second' WHERE \"STATUS\"='PROCESSING'");
        assertThat(mapping.reap(100)).isEqualTo(1);
        assertThat(output.getAll()).doesNotContain("MAPPING_JOB_SUPERSEDED");
        assertThat(output.getAll().split("MAPPING_ATTEMPT_FAILED", -1).length - 1)
                .isGreaterThanOrEqualTo(2);
    }
}
