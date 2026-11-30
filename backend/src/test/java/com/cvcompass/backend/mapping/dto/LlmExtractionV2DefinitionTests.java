package com.cvcompass.backend.mapping.dto;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.cvcompass.backend.mapping.service.MappingDigests;
import com.cvcompass.backend.mapping.service.MappingRemoteFixtures;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.node.ObjectNode;

class LlmExtractionV2DefinitionTests {
    @Test
    void resourceCopiesV1CoreAndDefinesAllExtendedLimits() throws Exception {
        var json = MappingRemoteFixtures.JSON;
        try (var v1 = getClass().getResourceAsStream("/mapping/llm-extraction-config-v1.json");
                var v2 = getClass().getResourceAsStream("/mapping/llm-extraction-config-v2.json")) {
            var old =
                    (LlmExtractionDefinition)
                            MappingVersions.config(
                                    new String(v1.readAllBytes(), StandardCharsets.UTF_8), json);
            var config =
                    (LlmExtractionV2Definition)
                            MappingVersions.config(
                                    new String(v2.readAllBytes(), StandardCharsets.UTF_8), json);
            config.validate();
            assertThat(config.schemaVersion()).isEqualTo(5);
            assertThat(config.engineCompatibility()).isEqualTo("llm-extraction/2.0");
            assertThat(config.revision()).isEqualTo("llm-extraction-v2-r1");
            assertThat(config.fieldDefinitions()).isEqualTo(old.fieldDefinitions());
            assertThat(config.other()).isEqualTo(old.other());
            assertThat(config.extended())
                    .containsOnlyKeys(LlmExtractionV2Definition.EXTENDED_FIELDS);
            for (String field : LlmExtractionV2Definition.EXTENDED_FIELDS) {
                assertThat(config.extended().get(field).enabled()).isTrue();
                assertThat(config.extended().get(field).maxItems())
                        .isEqualTo(
                                field.equals("products") ? 200 : field.equals("skills") ? 100 : 30);
            }
            assertThat(MappingVersions.config(MappingDigests.canonical(config), json))
                    .isEqualTo(config);
            assertThat(MappingVersions.personalResultEngine(config.engineCompatibility()))
                    .isFalse();
        }
    }

    @Test
    void rejectsMissingExtraCoercedAndOutOfRangeV5Fields() {
        for (String mode :
                List.of(
                        "missing", "extra", "field", "boolean", "integer", "low", "high", "engine",
                        "core")) {
            var node =
                    (ObjectNode)
                            MappingRemoteFixtures.JSON.readTree(
                                    MappingDigests.canonical(MappingRemoteFixtures.definitionV2()));
            var extended = (ObjectNode) node.path("extended");
            var skill = (ObjectNode) extended.path("skills");
            switch (mode) {
                case "missing" -> extended.remove("skills");
                case "extra" -> extended.put("extra", 1);
                case "field" -> skill.put("description", "synthetic");
                case "boolean" -> skill.put("enabled", "true");
                case "integer" -> skill.put("maxItems", 1.5);
                case "low" -> skill.put("maxItems", -1);
                case "high" -> skill.put("maxItems", 301);
                case "engine" -> node.put("engineCompatibility", "llm-extraction/1.0");
                case "core" ->
                        ((ObjectNode) node.path("fields").path("gender")).put("type", "STRING");
            }
            assertThatThrownBy(
                            () ->
                                    MappingVersions.config(
                                            node.toString(), MappingRemoteFixtures.JSON))
                    .isInstanceOf(IllegalArgumentException.class);
        }
        String config = MappingDigests.canonical(MappingRemoteFixtures.definitionV2());
        for (String malformed :
                List.of(
                        config + " {}",
                        config.replace(
                                "\"schemaVersion\":5", "\"schemaVersion\":5,\"schemaVersion\":5")))
            assertThatThrownBy(() -> MappingVersions.config(malformed, MappingRemoteFixtures.JSON))
                    .isInstanceOf(RuntimeException.class);
    }
}
