package com.cvcompass.backend;

import static org.assertj.core.api.Assertions.assertThat;

import com.cvcompass.backend.mapping.dto.MappingDefinition;
import com.cvcompass.backend.mapping.dto.MappingDefinition.Field;
import com.cvcompass.backend.mapping.dto.RemapRequest;
import com.cvcompass.backend.mapping.repository.MappingRemoteRepository;
import com.cvcompass.backend.mapping.repository.MappingRepository;
import com.cvcompass.backend.mapping.service.MappingRemoteFixtures;
import com.cvcompass.backend.mapping.service.MappingService;
import com.cvcompass.backend.mapping.service.RemapService;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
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

/**
 * TF-FIX F2: a rerun maps each document once, on its latest extraction, after OCR finished.
 * Synthetic rows only; a fake worker drains the remote queue and records which extractions it got.
 */
@SpringBootTest(properties = {"cv.mapping.enabled=false", "cv.candidate.publication.enabled=false"})
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@Transactional
class TfRerunMappingIntegrationTests {
    private static final IsolatedPostgresSchema DATABASE = new IsolatedPostgresSchema();
    private static final String V3 = "llm-extraction/3.0";
    @Autowired JdbcTemplate jdbc;
    @Autowired MappingService mapping;
    @Autowired MappingRepository jobs;
    @Autowired MappingRemoteRepository remoteJobs;
    @Autowired RemapService remaps;
    private int generation;

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) throws Exception {
        DATABASE.configure(registry);
    }

    @AfterAll
    static void cleanup() throws Exception {
        new TestContextManager(TfRerunMappingIntegrationTests.class)
                .getTestContext()
                .markApplicationContextDirty(DirtiesContext.HierarchyMode.EXHAUSTIVE);
        DATABASE.close();
    }

    private long v6() {
        var definition = MappingRemoteFixtures.definitionV3();
        return mapping.register(definition.revision(), definition);
    }

    private long v5() {
        var definition = MappingRemoteFixtures.definitionV2();
        return mapping.register(definition.revision(), definition);
    }

    private long document() {
        return jdbc.queryForObject(
                """
                INSERT INTO "INGESTION"."DOCUMENTS" ("ORIGINAL_FILENAME","STORAGE_PATH","FILE_SIZE","MIME_TYPE","SHA256","STATUS")
                VALUES ('synthetic.pdf','synthetic.pdf',1,'application/pdf',?,'COMPLETED') RETURNING "ID"
                """,
                Long.class,
                "a".repeat(64));
    }

    /** Legacy (no profile) OCR job, so it never counts as an active OCR rerun. */
    private long extraction(long document) {
        long ocrJob =
                jdbc.queryForObject(
                        "INSERT INTO \"INGESTION\".\"PROCESSING_JOBS\" (\"CV_DOCUMENT_ID\",\"STATUS\") VALUES (?,'COMPLETED') RETURNING \"ID\"",
                        Long.class,
                        document);
        return jdbc.queryForObject(
                "INSERT INTO \"INGESTION\".\"EXTRACTIONS\" (\"CV_DOCUMENT_ID\",\"PROCESSING_JOB_ID\",\"EXTRACTION_METHOD\") VALUES (?,?,'OCR') RETURNING \"ID\"",
                Long.class,
                document,
                ocrJob);
    }

    /** New-protocol (OCR 2.1) job in the given state. */
    private long ocrJob(long document, String status) {
        boolean ended = !status.equals("PENDING");
        return jdbc.queryForObject(
                "INSERT INTO \"INGESTION\".\"PROCESSING_JOBS\" (\"CV_DOCUMENT_ID\",\"STATUS\",\"PROFILE_REVISION\",\"GENERATION\",\"MAX_ATTEMPTS\",\"ATTEMPTS_STARTED\",\"NEXT_ATTEMPT_AT\",\"ADMISSION_SNAPSHOT\",\"END_REASON\",\"COMPLETED_AT\") VALUES (?,?,'test-v1',?,3,0,clock_timestamp(),'{}'::jsonb,?,CASE WHEN ? THEN clock_timestamp() END) RETURNING \"ID\"",
                Long.class,
                document,
                status,
                ++generation,
                !ended ? null : status.equals("COMPLETED") ? "RESULT_SUCCESS" : "OCR_FAILED",
                ended);
    }

    private void finishOcr(long ocrJob) {
        jdbc.update(
                "UPDATE \"INGESTION\".\"PROCESSING_JOBS\" SET \"STATUS\"='COMPLETED',\"END_REASON\"='RESULT_SUCCESS',\"COMPLETED_AT\"=clock_timestamp() WHERE \"ID\"=?",
                ocrJob);
    }

    private void sweep(int page) {
        while (mapping.scan(page) == page) {}
    }

    /** Fake llm-worker: claims every ready job of the engine once; returns the extraction ids. */
    private List<Long> drain(String engine) {
        var claimed = new ArrayList<Long>();
        for (var job = remoteJobs.ready(engine); job.isPresent(); job = remoteJobs.ready(engine)) {
            remoteJobs.start(
                    job.get(), UUID.randomUUID(), Duration.ofMinutes(5), Duration.ofMinutes(5));
            claimed.add(
                    jdbc.queryForObject(
                            "SELECT \"EXTRACTION_ID\" FROM \"MAPPING\".\"JOBS\" WHERE \"ID\"=?",
                            Long.class,
                            job.get()));
        }
        return claimed;
    }

    private long jobsOn(long extraction) {
        return jdbc.queryForObject(
                "SELECT count(*) FROM \"MAPPING\".\"JOBS\" WHERE \"EXTRACTION_ID\"=?",
                Long.class,
                extraction);
    }

    private String statusOn(long extraction, String engine) {
        return jdbc.queryForObject(
                "SELECT \"STATUS\"||':'||COALESCE(\"ERROR_CODE\",'') FROM \"MAPPING\".\"JOBS\" WHERE \"EXTRACTION_ID\"=? AND \"ENGINE_VERSION\"=?",
                String.class,
                extraction,
                engine);
    }

    @Test
    void scanSkipsSupersededAndOcrActiveDocumentsThenPicksThemUpAfterOcr() {
        long a = document();
        long aOld = extraction(a);
        long aNew = extraction(a);
        long b = document();
        long bOnly = extraction(b);
        long bOcr = ocrJob(b, "PENDING");
        mapping.activate(v6());
        sweep(2);
        sweep(2);
        assertThat(jobsOn(aOld)).isZero();
        assertThat(jobsOn(aNew)).isEqualTo(1);
        assertThat(jobsOn(bOnly)).isZero();
        finishOcr(bOcr);
        sweep(2);
        assertThat(jobsOn(bOnly)).isEqualTo(1);
    }

    @Test
    void filterBeforeLimitKeepsSweepingPastManyFilteredRows() {
        long config = v6();
        var latest = new ArrayList<Long>();
        var docs = new ArrayList<Long>();
        // Six documents: their old extractions (low ids) are superseded; two are also being OCR'd.
        for (int i = 0; i < 6; i++) docs.add(document());
        for (long d : docs) extraction(d);
        for (long d : docs) latest.add(extraction(d));
        ocrJob(docs.get(4), "PENDING");
        ocrJob(docs.get(5), "PENDING");
        mapping.activate(config);
        int total = 0;
        int page;
        do {
            page = mapping.scan(2);
            total += page;
        } while (page == 2);
        // Page size 2 with eligible rows after many filtered ones: still all four are enqueued.
        assertThat(total).isEqualTo(4);
        for (int i = 0; i < 4; i++) assertThat(jobsOn(latest.get(i))).isEqualTo(1);
        assertThat(jobsOn(latest.get(4)) + jobsOn(latest.get(5))).isZero();
        assertThat(
                        jdbc.queryForObject(
                                "SELECT \"SCAN_AFTER_ID\" FROM \"MAPPING\".\"SETTINGS\" WHERE \"ID\"=1",
                                Long.class))
                .isZero();
    }

    @Test
    void remoteClaimSkipsSupersededOcrActiveAndInactiveConfigJobs() {
        long v5 = v5();
        long v6 = v6();
        mapping.activate(v6);
        long a = document();
        long aOld = extraction(a);
        long b = document();
        long bExt = extraction(b);
        long bOcr = ocrJob(b, "PENDING");
        long c = document();
        long cExt = extraction(c);
        jobs.enqueue(aOld, v6, V3, 3);
        jobs.enqueue(bExt, v6, V3, 3);
        jobs.enqueue(cExt, v5, "llm-extraction/2.0", 3);
        long aNew = extraction(a);
        assertThat(drain(V3)).isEmpty();
        assertThat(drain("llm-extraction/2.0")).isEmpty();
        // Superseded job is closed by the scan, OCR-active and inactive-config jobs wait.
        sweep(5);
        assertThat(statusOn(aOld, V3)).isEqualTo("FAILED:EXTRACTION_SUPERSEDED");
        assertThat(statusOn(bExt, V3)).isEqualTo("PENDING:");
        assertThat(statusOn(cExt, "llm-extraction/2.0")).isEqualTo("PENDING:");
        assertThat(drain(V3)).containsExactlyInAnyOrder(aNew, cExt);
        finishOcr(bOcr);
        assertThat(drain(V3)).containsExactly(bExt);
        // Switching back to the old config lets its pending job run.
        mapping.activate(v5);
        assertThat(drain("llm-extraction/2.0")).containsExactly(cExt);
    }

    @Test
    void localClaimSkipsSupersededAndOcrActiveExtractions() {
        long config =
                mapping.register(
                        "synthetic-" + UUID.randomUUID(),
                        new MappingDefinition(
                                1,
                                List.of(
                                        new Field(
                                                "sample", "STRING", "PAGE", "FIRST_LINE", null))));
        long a = document();
        long aOld = extraction(a);
        extraction(a);
        long b = document();
        long bExt = extraction(b);
        long bOcr = ocrJob(b, "PENDING");
        jobs.enqueue(aOld, config, "literal-mapping/1.0", 3);
        jobs.enqueue(bExt, config, "literal-mapping/1.0", 3);
        assertThat(mapping.claim()).isEmpty();
        finishOcr(bOcr);
        assertThat(mapping.claim().orElseThrow().extractionId()).isEqualTo(bExt);
        assertThat(mapping.claim()).isEmpty();
    }

    @Test
    void failedOrNotAdmittedRerunStillMapsOldExtractionExactlyOnce() {
        mapping.activate(v6());
        long failed = document();
        long failedExt = extraction(failed);
        ocrJob(failed, "FAILED");
        long notAdmitted = document();
        long notAdmittedExt = extraction(notAdmitted);
        sweep(1);
        assertThat(drain(V3)).containsExactlyInAnyOrder(failedExt, notAdmittedExt);
        sweep(1);
        assertThat(drain(V3)).isEmpty();
        assertThat(jobsOn(failedExt)).isEqualTo(1);
        assertThat(jobsOn(notAdmittedExt)).isEqualTo(1);
    }

    @Test
    void runbookScenarioOcrFirstMapsEachDocumentOnceOnOcr21() {
        runbookScenario(true);
    }

    @Test
    void runbookScenarioConfigFirstMapsEachDocumentOnceOnOcr21() {
        runbookScenario(false);
    }

    private void runbookScenario(boolean ocrFirst) {
        {
            long v5 = v5();
            long v6 = v6();
            mapping.activate(v5);
            var docs = new ArrayList<Long>();
            var oldIds = new ArrayList<Long>();
            var ocr = new ArrayList<Long>();
            for (int i = 0; i < 3; i++) {
                long d = document();
                docs.add(d);
                long old = extraction(d);
                oldIds.add(old);
                jobs.enqueue(old, v5, "llm-extraction/2.0", 3);
                jdbc.update(
                        "UPDATE \"MAPPING\".\"JOBS\" SET \"STATUS\"='COMPLETED',\"COMPLETED_AT\"=clock_timestamp(),\"INPUT_SHA256\"=? WHERE \"EXTRACTION_ID\"=?",
                        "a".repeat(64),
                        old);
            }
            // llm-worker is stopped while switching: nothing may be claimed before OCR 2.1 ends.
            if (ocrFirst) {
                for (long d : docs) ocr.add(ocrJob(d, "PENDING"));
                mapping.activate(v6);
                sweep(2);
            } else {
                mapping.activate(v6);
                sweep(2);
                for (long d : docs) ocr.add(ocrJob(d, "PENDING"));
            }
            assertThat(drain(V3)).isEmpty();
            var fresh = new ArrayList<Long>();
            for (int i = 0; i < 3; i++) {
                fresh.add(extraction(docs.get(i)));
                finishOcr(ocr.get(i));
            }
            sweep(2);
            sweep(2);
            assertThat(drain(V3)).containsExactlyInAnyOrderElementsOf(fresh);
            for (long old : oldIds)
                assertThat(
                                jdbc.queryForObject(
                                        "SELECT count(*) FROM \"MAPPING\".\"JOBS\" WHERE \"EXTRACTION_ID\"=? AND \"ENGINE_VERSION\"=? AND \"STATUS\"='PROCESSING'",
                                        Long.class,
                                        old,
                                        V3))
                        .isZero();
            assertThat(
                            jdbc.queryForObject(
                                    "SELECT count(*) FROM \"MAPPING\".\"JOBS\" WHERE \"ENGINE_VERSION\"=? AND \"STATUS\"='PROCESSING'",
                                    Long.class,
                                    V3))
                    .isEqualTo(3);
        }
    }

    @Test
    void remapCreatedBeforeOcrFinishesDoesNotRunOldExtractionAndSupersededIsNotAFailure() {
        long v6 = v6();
        mapping.activate(v6);
        long d = document();
        long old = extraction(d);
        long ocr = ocrJob(d, "PENDING");
        // Remap only picks extractions that already have a mapping job (here: the finished v5 one).
        jobs.enqueue(old, v5(), "llm-extraction/2.0", 3);
        jdbc.update(
                "UPDATE \"MAPPING\".\"JOBS\" SET \"STATUS\"='COMPLETED',\"COMPLETED_AT\"=clock_timestamp(),\"INPUT_SHA256\"=?",
                "a".repeat(64));
        var run = remaps.create(new RemapRequest("ALL", null, null, null, null), "synthetic-admin");
        remaps.advance(run.id());
        assertThat(jobsOn(old)).isEqualTo(2);
        assertThat(drain(V3)).isEmpty();
        long fresh = extraction(d);
        finishOcr(ocr);
        assertThat(drain(V3)).isEmpty();
        sweep(5);
        assertThat(
                        jdbc.queryForList(
                                "SELECT \"STATUS\"||':'||\"ERROR_CODE\" FROM \"MAPPING\".\"JOBS\" WHERE \"EXTRACTION_ID\"=? AND \"ENGINE_VERSION\"=?",
                                String.class,
                                old,
                                V3))
                .containsExactly("FAILED:EXTRACTION_SUPERSEDED");
        assertThat(drain(V3)).containsExactly(fresh);
        // The close-out of the superseded remap job is not a failure of the run.
        assertThat(remaps.get(run.id()).failed()).isZero();
    }
}
