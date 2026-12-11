package com.cvcompass.backend;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import tools.jackson.databind.ObjectMapper;

/** Shared synthetic setup for the admin OCR rerun HTTP tests. */
abstract class OcrRerunTestSupport {
    final HttpClient client = HttpClient.newHttpClient();
    @Autowired JdbcTemplate jdbc;
    @Autowired ObjectMapper json;
    @LocalServerPort int port;

    static void ocrProperties(DynamicPropertyRegistry registry) {
        registry.add("cv.ocr.integration.namespace", () -> "rerun-test");
        registry.add(
                "cv.ocr.integration.workers.worker.credential-sha256[0]", () -> "d".repeat(64));
        registry.add("cv.ocr.integration.workers.worker.profiles[0]", () -> "test-v1");
        registry.add("cv.ocr.integration.profiles.test-v1.worker-commit", () -> "a".repeat(40));
        registry.add(
                "cv.ocr.integration.profiles.test-v1.image-id", () -> "sha256:" + "b".repeat(64));
        registry.add(
                "cv.ocr.integration.profiles.test-v1.config-fingerprint", () -> "c".repeat(64));
        registry.add(
                "cv.ocr.integration.profiles.test-v1.engines-json",
                OcrWorkerIntegrationTests::engines);
    }

    long batch() {
        return jdbc.queryForObject(
                "INSERT INTO \"INGESTION\".\"IMPORT_BATCHES\" (\"TOTAL_FILES\",\"STATUS\") VALUES (3,'PENDING') RETURNING \"ID\"",
                Long.class);
    }

    long document(Long batch) {
        return jdbc.queryForObject(
                """
                INSERT INTO "INGESTION"."DOCUMENTS" ("BATCH_ID","ORIGINAL_FILENAME","STORAGE_PATH","FILE_SIZE","MIME_TYPE","SHA256","STATUS")
                VALUES (?,'synthetic.pdf','synthetic.pdf',1,'application/pdf',?,'COMPLETED') RETURNING "ID"
                """,
                Long.class,
                batch,
                "a".repeat(64));
    }

    /** Synthetic OCR job in the given state; generation is explicit to test MAX+1. */
    long job(long document, String status, Integer generation) {
        return jdbc.queryForObject(
                "INSERT INTO \"INGESTION\".\"PROCESSING_JOBS\" (\"CV_DOCUMENT_ID\",\"STATUS\",\"PROFILE_REVISION\",\"GENERATION\",\"MAX_ATTEMPTS\",\"ATTEMPTS_STARTED\",\"NEXT_ATTEMPT_AT\",\"ADMISSION_SNAPSHOT\",\"END_REASON\",\"COMPLETED_AT\") VALUES (?,?,'test-v1',?,3,0,clock_timestamp(),'{}'::jsonb,CASE WHEN ?='COMPLETED' THEN 'RESULT_SUCCESS' END,CASE WHEN ?='COMPLETED' THEN clock_timestamp() END) RETURNING \"ID\"",
                Long.class,
                document,
                status,
                generation,
                status,
                status);
    }

    TestUserSession session(String role) throws Exception {
        jdbc.update(
                "INSERT INTO \"IDENTITY\".\"USERS\" (\"USERNAME\",\"PASSWORD_HASH\",\"ROLE\") VALUES ('synthetic-http',?,?) ON CONFLICT (\"USERNAME\") DO UPDATE SET \"ROLE\"=EXCLUDED.\"ROLE\",\"PASSWORD_HASH\"=EXCLUDED.\"PASSWORD_HASH\"",
                new org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder(4)
                        .encode("synthetic-http-test-only"),
                role);
        return TestUserSession.login(client, port, jdbc, json);
    }

    HttpResponse<String> post(TestUserSession session, String path) throws Exception {
        return client.send(
                session.request(URI.create("http://localhost:" + port + path))
                        .header("Content-Type", "application/json")
                        .POST(HttpRequest.BodyPublishers.noBody())
                        .build(),
                HttpResponse.BodyHandlers.ofString());
    }

    String code(HttpResponse<String> response) {
        return json.readTree(response.body()).path("code").asString();
    }

    int jobs(long document) {
        return jdbc.queryForObject(
                "SELECT count(*) FROM \"INGESTION\".\"PROCESSING_JOBS\" WHERE \"CV_DOCUMENT_ID\"=?",
                Integer.class,
                document);
    }

    String row(String table, long id) {
        return jdbc.queryForObject(
                "SELECT to_jsonb(t)::text FROM \"INGESTION\".\"" + table + "\" t WHERE \"ID\"=?",
                String.class,
                id);
    }
}
