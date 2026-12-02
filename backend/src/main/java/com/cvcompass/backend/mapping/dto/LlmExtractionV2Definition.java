package com.cvcompass.backend.mapping.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.Collections;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

public record LlmExtractionV2Definition(
        int schemaVersion,
        String engineCompatibility,
        String revision,
        @JsonProperty("fields") Map<String, LlmExtractionDefinition.Field> fieldDefinitions,
        LlmExtractionDefinition.Other other,
        Map<String, ExtendedField> extended)
        implements MappingConfig {
    public static final String ENGINE_VERSION = "llm-extraction/2.0";
    public static final Set<String> EXTENDED_FIELDS =
            Set.of("products", "skills", "education", "languages", "certificates");

    public LlmExtractionV2Definition {
        fieldDefinitions =
                fieldDefinitions == null
                        ? Map.of()
                        : Collections.unmodifiableMap(new TreeMap<>(fieldDefinitions));
        extended =
                extended == null ? Map.of() : Collections.unmodifiableMap(new TreeMap<>(extended));
    }

    @Override
    public void validate() {
        if (schemaVersion != 5
                || !ENGINE_VERSION.equals(engineCompatibility)
                || !extended.keySet().equals(EXTENDED_FIELDS)) throw invalid();
        coreDefinition().validate();
        for (ExtendedField field : extended.values()) {
            if (field == null || field.maxItems() < 0 || field.maxItems() > 300) throw invalid();
        }
    }

    public LlmExtractionDefinition coreDefinition() {
        return new LlmExtractionDefinition(
                4, LlmExtractionDefinition.ENGINE_VERSION, revision, fieldDefinitions, other);
    }

    private static IllegalArgumentException invalid() {
        return new IllegalArgumentException("Invalid LLM mapping configuration");
    }

    public record ExtendedField(boolean enabled, int maxItems) {}
}
