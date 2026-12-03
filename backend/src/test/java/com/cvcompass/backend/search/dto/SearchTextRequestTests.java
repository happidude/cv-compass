package com.cvcompass.backend.search.dto;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.cvcompass.backend.search.exception.SearchFailure;
import java.util.Map;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

class SearchTextRequestTests {
    private final ObjectMapper json = new ObjectMapper();

    @Test
    void trimsBeforeValidatingAndCountsUnicodeCodePoints() {
        String text = "\uD83D\uDE00".repeat(300);
        assertThat(
                        SearchTextRequest.text(
                                json.readTree(
                                        json.writeValueAsString(
                                                Map.of("text", "  " + text + "  "))),
                                300))
                .isEqualTo(text);
        assertThatThrownBy(
                        () ->
                                SearchTextRequest.text(
                                        json.readTree(
                                                json.writeValueAsString(
                                                        Map.of("text", text + "x"))),
                                        300))
                .isInstanceOf(SearchFailure.class);
    }

    @Test
    void rejectsNonStringMissingNullAndBlankText() {
        for (String body :
                new String[] {
                    "{}", "[]", "null", "{\"text\":null}", "{\"text\":1}", "{\"text\":\"  \"}"
                }) {
            assertThatThrownBy(() -> SearchTextRequest.text(json.readTree(body), 300))
                    .isInstanceOf(SearchFailure.class);
        }
    }
}
