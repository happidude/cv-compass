package com.cvcompass.backend;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestContextManager;

/** OCR integration disabled: no document can be admitted. */
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"cv.mapping.enabled=false", "cv.candidate.publication.enabled=false"})
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class OcrRerunNotAdmittedIntegrationTests extends OcrRerunTestSupport {
    private static final IsolatedPostgresSchema DATABASE = new IsolatedPostgresSchema();

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) throws Exception {
        DATABASE.configure(registry);
    }

    @AfterAll
    static void cleanup() throws Exception {
        new TestContextManager(OcrRerunNotAdmittedIntegrationTests.class)
                .getTestContext()
                .markApplicationContextDirty(DirtiesContext.HierarchyMode.EXHAUSTIVE);
        DATABASE.close();
    }

    @Test
    void notAdmittedDocumentIsRejectedAndCountedInBatch() throws Exception {
        long batch = batch();
        long doc = document(batch);
        var admin = session("ADMIN");
        var single = post(admin, "/api/admin/documents/" + doc + "/ocr-reruns");
        assertThat(single.statusCode()).isEqualTo(409);
        assertThat(code(single)).isEqualTo("OCR_NOT_ADMITTED");
        var counts =
                json.readTree(post(admin, "/api/admin/batches/" + batch + "/ocr-reruns").body());
        assertThat(counts.path("selected").asInt()).isEqualTo(1);
        assertThat(counts.path("queued").asInt()).isZero();
        assertThat(counts.path("skippedNotAdmitted").asInt()).isEqualTo(1);
        assertThat(jobs(doc)).isZero();
    }
}
