package com.cvcompass.backend.search.dto;

import com.cvcompass.backend.search.exception.SearchFailure;
import java.util.ArrayList;
import java.util.List;
import tools.jackson.databind.JsonNode;

public record SuggestionRequest(String text, List<String> kinds) {
    public static SuggestionRequest from(JsonNode body) {
        if (body == null || !body.isObject() || !body.path("text").isString()) {
            throw new SearchFailure("text", "must be a string");
        }
        List<String> kinds = null;
        if (body.hasNonNull("kinds")) {
            if (!body.path("kinds").isArray()) {
                throw new SearchFailure("kinds", "must be an array of kinds");
            }
            kinds = new ArrayList<>();
            for (JsonNode kind : body.path("kinds")) {
                if (!kind.isString()) throw new SearchFailure("kinds", "must contain strings");
                kinds.add(kind.asString());
            }
        }
        return new SuggestionRequest(body.path("text").asString(), kinds);
    }
}
