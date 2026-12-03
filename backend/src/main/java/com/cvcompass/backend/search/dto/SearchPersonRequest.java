package com.cvcompass.backend.search.dto;

import com.cvcompass.backend.search.exception.SearchFailure;
import tools.jackson.databind.JsonNode;

public record SearchPersonRequest(String text, Mode mode) {
    public enum Mode {
        EMAIL,
        PHONE,
        NAME
    }

    public static SearchPersonRequest from(JsonNode body, int maxLength) {
        String text = SearchTextRequest.text(body, maxLength);
        Mode mode = null;
        if (body.hasNonNull("mode")) {
            if (!body.path("mode").isString()) {
                throw new SearchFailure("mode", "must be EMAIL, PHONE or NAME");
            }
            try {
                mode = Mode.valueOf(body.path("mode").asString());
            } catch (IllegalArgumentException error) {
                throw new SearchFailure("mode", "must be EMAIL, PHONE or NAME");
            }
        }
        return new SearchPersonRequest(text, mode);
    }
}
