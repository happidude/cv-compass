package com.cvcompass.backend.ingestion.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.cvcompass.backend.ingestion.api.OcrExtractionReader.Link;
import java.sql.ResultSet;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import tools.jackson.databind.json.JsonMapper;

class StoredOcrExtractionReaderLinksTests {
    private static String result(String version, String linksJson) {
        return "{\"schema_version\":\""
                + version
                + "\",\"status\":\"success\",\"warnings\":[],\"pages\":[{\"page_number\":1,"
                + "\"status\":\"ok\",\"raw_text\":\"Synthetic\",\"warnings\":[]"
                + (linksJson == null ? "" : ",\"links\":" + linksJson)
                + "}]}";
    }

    @SuppressWarnings("unchecked")
    private static StoredOcrExtractionReader reader(String stored) throws Exception {
        var jdbc = mock(JdbcTemplate.class);
        var rs = mock(ResultSet.class);
        when(rs.getLong(1)).thenReturn(1L);
        when(rs.getLong(2)).thenReturn(2L);
        when(rs.getString(3)).thenReturn(stored);
        when(rs.getString(4)).thenReturn("synthetic-profile");
        when(jdbc.query(anyString(), any(RowMapper.class), anyLong()))
                .thenAnswer(call -> List.of(((RowMapper<?>) call.getArgument(1)).mapRow(rs, 0)));
        return new StoredOcrExtractionReader(jdbc, JsonMapper.builder().build());
    }

    @Test
    void readsLinksFromV21AndEmptyForOlderVersions() throws Exception {
        var v21 =
                reader(
                                result(
                                        "cv-compass.ocr/2.1",
                                        "[{\"uri\":\"https://example.invalid/a\",\"text\":\"A\"},"
                                                + "{\"uri\":\"tel:+0000\",\"text\":null}]"))
                        .find(1)
                        .orElseThrow();
        assertThat(v21.status()).isEqualTo("success");
        assertThat(v21.pages().get(0).links())
                .containsExactly(
                        new Link("https://example.invalid/a", "A"), new Link("tel:+0000", null));
        assertThat(
                        reader(result("cv-compass.ocr/2.0", null))
                                .find(1)
                                .orElseThrow()
                                .pages()
                                .get(0)
                                .links())
                .isEmpty();
        assertThat(
                        reader(result("cv-compass.ocr/1.0", null))
                                .find(1)
                                .orElseThrow()
                                .pages()
                                .get(0)
                                .links())
                .isEmpty();
    }

    @Test
    void malformedLinksAreRejected() throws Exception {
        String tooMany =
                "["
                        + "{\"uri\":\"https://example.invalid/a\",\"text\":null},".repeat(200)
                        + "{\"uri\":\"https://example.invalid/a\",\"text\":null}]";
        for (String links :
                List.of(
                        "{}",
                        "\"x\"",
                        tooMany,
                        "[{\"uri\":1,\"text\":null}]",
                        "[\"https://example.invalid/a\"]",
                        "[{\"uri\":\"https://example.invalid/a\",\"text\":5}]")) {
            var subject = reader(result("cv-compass.ocr/2.1", links));
            org.assertj.core.api.Assertions.assertThatThrownBy(() -> subject.find(1))
                    .isInstanceOf(IllegalArgumentException.class);
        }
    }

    @Test
    void validatedV21ResultIsReadBackWithLinks() throws Exception {
        var json = JsonMapper.builder().build();
        var validator =
                new OcrResultValidator(
                        json,
                        new com.cvcompass.backend.ingestion.config.OcrJobProperties(),
                        new org.springframework.core.io.ClassPathResource("ocr/ocr-v2.schema.json"),
                        new org.springframework.core.io.ClassPathResource("ocr/ocr-v1.schema.json"),
                        new org.springframework.core.io.ClassPathResource(
                                "ocr/ocr-v2.1.schema.json"));
        String envelope =
                "{\"protocol\":\"cv-compass.ocr-job/1.0\",\"profile_revision\":\"synthetic-v21\","
                        + "\"exit_code\":0,\"delivered\":true,\"provenance\":{\"worker_commit\":\""
                        + "a".repeat(40)
                        + "\",\"image_id\":\"sha256:"
                        + "b".repeat(64)
                        + "\"},\"ocr_result\":{\"type\":\"result\",\"schema_version\":\"cv-compass.ocr/2.1\","
                        + "\"request_id\":\"r1\",\"document_id\":\"1\",\"status\":\"success\",\"page_count\":1,"
                        + "\"pages\":[{\"page_number\":1,\"status\":\"ok\",\"method\":\"native\","
                        + "\"raw_text\":\"Synthetic\",\"links\":[{\"uri\":\"https://example.invalid/u\",\"text\":\"Profile\"}],"
                        + "\"warnings\":[],\"error\":null,\"timings_ms\":{\"native\":1,\"render\":null,\"preprocess\":null,\"ocr\":null,\"total\":1},\"confidence\":null}],"
                        + "\"warnings\":[],\"errors\":[],\"timings_ms\":{\"preflight\":1,\"cleanup\":1,\"total\":3},"
                        + "\"engines\":{\"python\":null,\"pdfplumber\":null,\"pdfminer_six\":null,\"pypdfium2\":null,\"pdfium\":null,"
                        + "\"tesseract\":null,\"leptonica\":null,\"models\":[],\"pillow\":null,\"worker_version\":null},"
                        + "\"config_fingerprint\":null}}";
        var stored = validator.parse(envelope).resultJson();
        var page = reader(stored).find(1).orElseThrow().pages().get(0);
        assertThat(page.links()).containsExactly(new Link("https://example.invalid/u", "Profile"));
    }

    @Test
    void canonicalFingerprintOfLinklessPageIsGolden() {
        var extraction =
                new com.cvcompass.backend.ingestion.api.OcrExtractionReader.Extraction(
                        1,
                        2,
                        "cv-compass.ocr/2.0",
                        "success",
                        false,
                        List.of(
                                new com.cvcompass.backend.ingestion.api.OcrExtractionReader.Page(
                                        1, "ok", "Synthetic")));
        String canonical =
                com.cvcompass.backend.mapping.service.MappingDigests.canonical(extraction);
        // Hand-written in record declaration order (records ignore alphabetical sorting).
        assertThat(canonical)
                .isEqualTo(
                        "{\"id\":1,\"documentId\":2,\"schemaVersion\":\"cv-compass.ocr/2.0\",\"status\":\"success\",\"legacy\":false,\"pages\":[{\"number\":1,\"status\":\"ok\",\"rawText\":\"Synthetic\",\"warnings\":[]}],\"profileRevision\":null,\"warnings\":[]}");
        assertThat(com.cvcompass.backend.mapping.service.MappingDigests.sha256(canonical))
                .isEqualTo("834ba7fa8d082f88303eccaf392f434fd962dae12d44170f30e3684996562b23");
    }
}
