package com.cvcompass.backend.search.dto;

import com.cvcompass.backend.search.exception.SearchFailure;
import tools.jackson.databind.JsonNode;

public final class SearchTextRequest {
    private SearchTextRequest() {}

    public static String text(JsonNode body, int maxLength) {
        if (body == null || !body.isObject() || !body.path("text").isString()) {
            throw new SearchFailure("text", "must be a string");
        }
        String text = body.path("text").asString().strip();
        int length = text.codePointCount(0, text.length());
        if (length < 1 || length > maxLength) {
            throw new SearchFailure("text", "outside the configured length range");
        }
        return text;
    }
}
