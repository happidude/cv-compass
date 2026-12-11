package com.cvcompass.backend;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestContextManager;

@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
            "cv.ocr.enabled=true",
            "cv.ocr.integration.enabled=true",
            "cv.ocr.integration.admission.mode=local",
            "cv.ocr.integration.admission.local-profile-revision=test-v1",
            "cv.ocr.integration.reaper-delay=1d",
            "cv.mapping.enabled=false",
            "cv.candidate.publication.enabled=false"
        })
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class OcrRerunIntegrationTests extends OcrRerunTestSupport {
    private static final IsolatedPostgresSchema DATABASE = new IsolatedPostgresSchema();

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) throws Exception {
        DATABASE.configure(registry);
        ocrProperties(registry);
    }

    @AfterAll
    static void cleanup() throws Exception {
        new TestContextManager(OcrRerunIntegrationTests.class)
                .getTestContext()
                .markApplicationContextDirty(DirtiesContext.HierarchyMode.EXHAUSTIVE);
        DATABASE.close();
    }

    @Test
    void adminRerunAddsNextGenerationAndLeavesOldJobsUntouched() throws Exception {
        long doc = document(null);
        long old = job(doc, "COMPLETED", 3);
        String before =
                jdbc.queryForObject(
                        "SELECT to_jsonb(j)::text FROM \"INGESTION\".\"PROCESSING_JOBS\" j WHERE \"ID\"=?",
                        String.class,
                        old);
        String path = "/api/admin/documents/" + doc + "/ocr-reruns";
        assertThat(post(session("USER"), path).statusCode()).isEqualTo(403);
        assertThat(jobs(doc)).isEqualTo(1);
        var admin = session("ADMIN");
        var accepted = post(admin, path);
        assertThat(accepted.statusCode()).isEqualTo(202);
        var body = json.readTree(accepted.body());
        assertThat(body.path("generation").asInt()).isEqualTo(4);
        assertThat(
                        jdbc.queryForObject(
                                "SELECT \"STATUS\"||':'||\"GENERATION\"||':'||\"PROFILE_REVISION\" FROM \"INGESTION\".\"PROCESSING_JOBS\" WHERE \"ID\"=?",
                                String.class,
                                body.path("jobId").asLong()))
                .isEqualTo("PENDING:4:test-v1");
        assertThat(
                        jdbc.queryForObject(
                                "SELECT to_jsonb(j)::text FROM \"INGESTION\".\"PROCESSING_JOBS\" j WHERE \"ID\"=?",
                                String.class,
                                old))
                .isEqualTo(before);
        var active = post(admin, path);
        assertThat(active.statusCode()).isEqualTo(409);
        assertThat(code(active)).isEqualTo("OCR_JOB_ACTIVE");
        assertThat(jobs(doc)).isEqualTo(2);
        assertThat(post(admin, "/api/admin/documents/9223372036854775807/ocr-reruns").statusCode())
                .isEqualTo(404);
    }

    @Test
    void batchRerunCountsQueuedAndSkippedAndRejectsUnknownBatch() throws Exception {
        long batch = batch();
        long fresh = document(batch);
        job(fresh, "COMPLETED", 1);
        long busy = document(batch);
        job(busy, "PENDING", 1);
        long none = document(batch);
        String path = "/api/admin/batches/" + batch + "/ocr-reruns";
        assertThat(post(session("USER"), path).statusCode()).isEqualTo(403);
        var admin = session("ADMIN");
        var response = post(admin, path);
        assertThat(response.statusCode()).isEqualTo(200);
        var counts = json.readTree(response.body());
        assertThat(counts.path("selected").asInt()).isEqualTo(3);
        assertThat(counts.path("queued").asInt()).isEqualTo(2);
        assertThat(counts.path("skippedActive").asInt()).isEqualTo(1);
        assertThat(counts.path("skippedNotAdmitted").asInt()).isZero();
        assertThat(jobs(fresh)).isEqualTo(2);
        assertThat(jobs(busy)).isEqualTo(1);
        assertThat(jobs(none)).isEqualTo(1);
        var again = json.readTree(post(admin, path).body());
        assertThat(again.path("queued").asInt()).isZero();
        assertThat(again.path("skippedActive").asInt()).isEqualTo(3);
        assertThat(post(admin, "/api/admin/batches/9223372036854775807/ocr-reruns").statusCode())
                .isEqualTo(404);
    }
}
