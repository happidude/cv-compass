package com.cvcompass.backend.mapping.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.Collections;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

public record LlmExtractionV3Definition(
        int schemaVersion,
        String engineCompatibility,
        String revision,
        @JsonProperty("fields") Map<String, LlmExtractionDefinition.Field> fieldDefinitions,
        LlmExtractionDefinition.Other other,
        Map<String, LlmExtractionV2Definition.ExtendedField> extended,
        Map<String, TemplateField> template)
        implements MappingConfig {
    public static final String ENGINE_VERSION = "llm-extraction/3.0";
    public static final Set<String> TEMPLATE_FIELDS =
            Set.of("objective", "hometown", "references", "achievements", "salary", "links");

    public LlmExtractionV3Definition {
        fieldDefinitions =
                fieldDefinitions == null
                        ? Map.of()
                        : Collections.unmodifiableMap(new TreeMap<>(fieldDefinitions));
        extended =
                extended == null ? Map.of() : Collections.unmodifiableMap(new TreeMap<>(extended));
        template =
                template == null ? Map.of() : Collections.unmodifiableMap(new TreeMap<>(template));
    }

    @Override
    public void validate() {
        if (schemaVersion != 6
                || !ENGINE_VERSION.equals(engineCompatibility)
                || !template.keySet().equals(TEMPLATE_FIELDS)) throw invalid();
        v2Definition().validate();
        for (TemplateField field : template.values()) {
            if (field == null || field.maxItems() < 0 || field.maxItems() > 300) throw invalid();
        }
    }

    /** Core and extended parts reuse the engine 2.0 definition unchanged. */
    public LlmExtractionV2Definition v2Definition() {
        return new LlmExtractionV2Definition(
                5,
                LlmExtractionV2Definition.ENGINE_VERSION,
                revision,
                fieldDefinitions,
                other,
                extended);
    }

    private static IllegalArgumentException invalid() {
        return new IllegalArgumentException("Invalid LLM mapping configuration");
    }

    public record TemplateField(boolean enabled, int maxItems) {}
}
