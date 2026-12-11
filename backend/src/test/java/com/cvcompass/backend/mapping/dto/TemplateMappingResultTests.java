package com.cvcompass.backend.mapping.dto;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.cvcompass.backend.mapping.api.CompletedMappings;
import com.cvcompass.backend.mapping.api.PublishableMapping;
import com.cvcompass.backend.mapping.dto.MappingResult.Evidence;
import com.cvcompass.backend.mapping.dto.TemplateMappingResult.Achievement;
import com.cvcompass.backend.mapping.dto.TemplateMappingResult.Annotation;
import com.cvcompass.backend.mapping.dto.TemplateMappingResult.Link;
import com.cvcompass.backend.mapping.dto.TemplateMappingResult.Reference;
import com.cvcompass.backend.mapping.dto.TemplateMappingResult.Salary;
import com.cvcompass.backend.mapping.dto.TemplateMappingResult.Template;
import com.cvcompass.backend.mapping.dto.TemplateMappingResult.Text;
import com.cvcompass.backend.mapping.dto.TemplateMappingResult.TextSpans;
import com.cvcompass.backend.mapping.service.MappingDigests;
import com.cvcompass.backend.mapping.service.MappingRemoteFixtures;
import com.cvcompass.backend.mapping.service.MappingRemoteVerifier;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class TemplateMappingResultTests {
    private static final String ENGINE_2 = "llm-extraction/2.0";

    private static Evidence span(String text) {
        return new Evidence(11, 1, 0, 3, text);
    }

    private static TemplateMappingResult result(Template template) {
        var input = MappingRemoteFixtures.input();
        String hash = MappingDigests.sha256(MappingDigests.canonical(input));
        var base =
                (ExtendedMappingResult)
                        new MappingRemoteVerifier()
                                .verify(
                                        MappingRemoteFixtures.claimV2(
                                                MappingRemoteFixtures.definitionV2()),
                                        input,
                                        hash,
                                        MappingRemoteFixtures.resultV2(hash),
                                        MappingRemoteFixtures.provenance());
        assertThat(base.engineVersion()).isEqualTo(ENGINE_2);
        return new TemplateMappingResult(
                5,
                base.extractionId(),
                base.ocrSchemaVersion(),
                base.configId(),
                "synthetic-llm-v3",
                LlmExtractionV3Definition.ENGINE_VERSION,
                base.quality(),
                base.incompleteSource(),
                base.reason(),
                base.values(),
                base.inputSha256(),
                base.documentId(),
                base.profileRevision(),
                base.rulesRevision(),
                base.taxonomyRevision(),
                base.experiences(),
                base.issues(),
                base.personalInfo(),
                base.extended(),
                template);
    }

    private static Template full() {
        return new Template(
                new TextSpans("Mục tiêu mẫu", List.of(span("Mục"))),
                new Text("Xã Hư Cấu", span("Xã")),
                List.of(
                        new Reference(
                                "Trần Văn Mẫu",
                                "Trưởng phòng",
                                null,
                                null,
                                null,
                                "0900 000 000",
                                span("Trần Văn Mẫu"),
                                Map.of("name", span("Trần")))),
                span("References"),
                List.of(new Achievement("TRAINING", "Khóa mẫu", null, 2021, Map.of())),
                new Salary(new Text("15-18 triệu", span("15-")), null),
                List.of(
                        new Link("https://example.invalid/a", "TEXT", span("https"), null),
                        new Link(
                                "https://example.invalid/b",
                                "ANNOTATION",
                                null,
                                new Annotation(11, 1, 0, null))));
    }

    @Test
    void envelopeFiveRoundTripsWithStableDigest() {
        var result = result(full());
        String envelope = MappingDigests.canonical(result);
        var parsed = MappingVersions.result(envelope, MappingRemoteFixtures.JSON);
        assertThat(parsed).isEqualTo(result);
        assertThat(MappingDigests.canonical(parsed)).isEqualTo(envelope);
        assertThat(result.schemaVersion()).isEqualTo(5);
        assertThatThrownBy(() -> result.template().references().clear())
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void rejectsWrongVersionEngineAndMissingParts() {
        var ok = result(full());
        for (var bad :
                List.of(
                        new Object[] {4, LlmExtractionV3Definition.ENGINE_VERSION},
                        new Object[] {5, ENGINE_2})) {
            assertThatThrownBy(
                            () ->
                                    new TemplateMappingResult(
                                            (int) bad[0],
                                            ok.extractionId(),
                                            ok.ocrSchemaVersion(),
                                            ok.configId(),
                                            ok.configRevision(),
                                            (String) bad[1],
                                            ok.quality(),
                                            ok.incompleteSource(),
                                            ok.reason(),
                                            ok.values(),
                                            ok.inputSha256(),
                                            ok.documentId(),
                                            ok.profileRevision(),
                                            ok.rulesRevision(),
                                            ok.taxonomyRevision(),
                                            ok.experiences(),
                                            ok.issues(),
                                            ok.personalInfo(),
                                            ok.extended(),
                                            ok.template()))
                    .isInstanceOf(IllegalArgumentException.class);
        }
    }

    @Test
    void completedMappingsReadsSchemaFiveAndStillRejectsMismatches() {
        var api = new CompletedMappings(null, MappingRemoteFixtures.JSON);
        var result = result(full());
        String envelope = MappingDigests.canonical(result);
        var persisted = new CompletedMappings.Result(1, 5, result.quality(), envelope, 11, 13, 12);
        assertThat(api.supportsPublicationVersion(persisted)).isTrue();
        assertThat(api.publishable(persisted))
                .hasValue(new PublishableMapping(5, "llm-extraction/3.0", true, true));
        var wrongColumn =
                new CompletedMappings.Result(1, 4, result.quality(), envelope, 11, 13, 12);
        assertThat(api.supportsPublicationVersion(wrongColumn)).isFalse();
        var noTemplate = MappingRemoteFixtures.JSON.readTree(envelope).deepCopy();
        ((tools.jackson.databind.node.ObjectNode) noTemplate).remove("template");
        var broken =
                new CompletedMappings.Result(
                        1, 5, result.quality(), noTemplate.toString(), 11, 13, 12);
        assertThat(api.supportsPublicationVersion(broken)).isTrue();
        assertThat(api.publishable(broken)).isEmpty();
    }

    @Test
    void schemaFourEnvelopeStillParsesAsExtendedWithUnchangedDigest() {
        var base = result(full());
        var extended =
                new ExtendedMappingResult(
                        4,
                        base.extractionId(),
                        base.ocrSchemaVersion(),
                        base.configId(),
                        base.configRevision(),
                        ENGINE_2,
                        base.quality(),
                        base.incompleteSource(),
                        base.reason(),
                        base.values(),
                        base.inputSha256(),
                        base.documentId(),
                        base.profileRevision(),
                        base.rulesRevision(),
                        base.taxonomyRevision(),
                        base.experiences(),
                        base.issues(),
                        base.personalInfo(),
                        base.extended());
        String envelope = MappingDigests.canonical(extended);
        assertThat(envelope).doesNotContain("template");
        assertThat(MappingVersions.result(envelope, MappingRemoteFixtures.JSON))
                .isEqualTo(extended);
    }
}
