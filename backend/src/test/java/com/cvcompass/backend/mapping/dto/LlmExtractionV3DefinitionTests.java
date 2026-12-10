package com.cvcompass.backend.mapping.dto;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.cvcompass.backend.mapping.service.MappingDigests;
import com.cvcompass.backend.mapping.service.MappingRemoteFixtures;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.node.ObjectNode;

class LlmExtractionV3DefinitionTests {
    @Test
    void resourceExtendsV2WithTemplateLimits() throws Exception {
        var json = MappingRemoteFixtures.JSON;
        try (var v2 = getClass().getResourceAsStream("/mapping/llm-extraction-config-v2.json");
                var v3 = getClass().getResourceAsStream("/mapping/llm-extraction-config-v3.json")) {
            var old =
                    (LlmExtractionV2Definition)
                            MappingVersions.config(
                                    new String(v2.readAllBytes(), StandardCharsets.UTF_8), json);
            var config =
                    (LlmExtractionV3Definition)
                            MappingVersions.config(
                                    new String(v3.readAllBytes(), StandardCharsets.UTF_8), json);
            config.validate();
            assertThat(config.schemaVersion()).isEqualTo(6);
            assertThat(config.engineCompatibility()).isEqualTo("llm-extraction/3.0");
            assertThat(config.revision()).isEqualTo("llm-extraction-v3-r1");
            assertThat(config.fieldDefinitions()).isEqualTo(old.fieldDefinitions());
            assertThat(config.other()).isEqualTo(old.other());
            assertThat(config.extended()).isEqualTo(old.extended());
            assertThat(config.v2Definition().extended()).isEqualTo(old.extended());
            assertThat(config.template())
                    .containsOnlyKeys(LlmExtractionV3Definition.TEMPLATE_FIELDS);
            assertThat(config.template().get("references").maxItems()).isEqualTo(10);
            assertThat(config.template().get("achievements").maxItems()).isEqualTo(50);
            assertThat(config.template().get("links").maxItems()).isEqualTo(30);
            assertThat(config.template().values()).allMatch(f -> f.enabled());
            assertThat(MappingVersions.config(MappingDigests.canonical(config), json))
                    .isEqualTo(config);
            assertThat(MappingVersions.personalResultEngine(config.engineCompatibility()))
                    .isFalse();
        }
    }

    @Test
    void rejectsMissingExtraCoercedAndOutOfRangeTemplateFields() {
        for (String mode :
                List.of(
                        "missing",
                        "extra",
                        "field",
                        "boolean",
                        "integer",
                        "low",
                        "high",
                        "engine",
                        "schema",
                        "extended")) {
            var node =
                    (ObjectNode)
                            MappingRemoteFixtures.JSON.readTree(
                                    MappingDigests.canonical(MappingRemoteFixtures.definitionV3()));
            var template = (ObjectNode) node.path("template");
            var links = (ObjectNode) template.path("links");
            switch (mode) {
                case "missing" -> template.remove("links");
                case "extra" -> template.put("extra", 1);
                case "field" -> links.put("description", "synthetic");
                case "boolean" -> links.put("enabled", "true");
                case "integer" -> links.put("maxItems", 1.5);
                case "low" -> links.put("maxItems", -1);
                case "high" -> links.put("maxItems", 301);
                case "engine" -> node.put("engineCompatibility", "llm-extraction/2.0");
                case "schema" -> node.put("schemaVersion", 7);
                case "extended" -> ((ObjectNode) node.path("extended")).remove("skills");
            }
            assertThatThrownBy(
                            () ->
                                    MappingVersions.config(
                                            node.toString(), MappingRemoteFixtures.JSON))
                    .as(mode)
                    .isInstanceOf(IllegalArgumentException.class);
        }
        String config = MappingDigests.canonical(MappingRemoteFixtures.definitionV3());
        assertThatThrownBy(
                        () ->
                                MappingVersions.config(
                                        config.replace(
                                                "\"schemaVersion\":6",
                                                "\"schemaVersion\":6,\"schemaVersion\":6"),
                                        MappingRemoteFixtures.JSON))
                .isInstanceOf(RuntimeException.class);
    }
}
