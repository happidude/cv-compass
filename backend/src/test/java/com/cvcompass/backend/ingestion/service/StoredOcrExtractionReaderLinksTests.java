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
}
