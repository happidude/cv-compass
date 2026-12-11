package com.cvcompass.backend.mapping.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.cvcompass.backend.ingestion.api.OcrExtractionReader.Extraction;
import com.cvcompass.backend.ingestion.api.OcrExtractionReader.Link;
import com.cvcompass.backend.ingestion.api.OcrExtractionReader.Page;
import com.cvcompass.backend.mapping.dto.LlmExtractionV2Definition;
import com.cvcompass.backend.mapping.dto.LlmExtractionV3Definition;
import java.util.List;
import org.junit.jupiter.api.Test;

class MappingRemoteInputLinksTests {
    private static Extraction extraction(List<Link> links) {
        return new Extraction(
                1,
                2,
                "cv-compass.ocr/2.1",
                "success",
                false,
                List.of(new Page(1, "ok", "Synthetic", List.of(), links)));
    }

    private static tools.jackson.databind.JsonNode tree(String json) {
        return tools.jackson.databind.json.JsonMapper.builder().build().readTree(json);
    }

    @Test
    void engine2InputHasNoLinksKeyEvenWhenLinksExist() {
        var body =
                MappingRemoteService.inputBody(
                        LlmExtractionV2Definition.ENGINE_VERSION,
                        extraction(List.of(new Link("https://example.invalid/a", "A"))));
        assertThat(MappingDigests.canonical(body))
                .isEqualTo("{\"pages\":[{\"page\":1,\"raw_text\":\"Synthetic\"}]}");
    }

    @Test
    void engine3InputCarriesIndexedLinks() {
        var body =
                MappingRemoteService.inputBody(
                        LlmExtractionV3Definition.ENGINE_VERSION,
                        extraction(
                                List.of(
                                        new Link("https://example.invalid/a", "A"),
                                        new Link("mailto:x@example.invalid", null))));
        assertThat(tree(MappingDigests.canonical(body)))
                .isEqualTo(
                        tree(
                                "{\"pages\":[{\"links\":[{\"index\":0,\"text\":\"A\",\"uri\":\"https://example.invalid/a\"},"
                                        + "{\"index\":1,\"text\":null,\"uri\":\"mailto:x@example.invalid\"}],"
                                        + "\"page\":1,\"raw_text\":\"Synthetic\"}]}"));
        var empty =
                MappingRemoteService.inputBody(
                        LlmExtractionV3Definition.ENGINE_VERSION, extraction(List.of()));
        assertThat(MappingDigests.canonical(empty)).contains("\"links\":[]");
    }

    @Test
    void fingerprintOfPagesWithoutLinksIsUnchanged() {
        assertThat(MappingDigests.canonical(extraction(List.of()))).doesNotContain("links");
    }
}
