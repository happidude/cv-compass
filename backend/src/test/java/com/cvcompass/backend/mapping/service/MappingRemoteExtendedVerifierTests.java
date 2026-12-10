package com.cvcompass.backend.mapping.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.cvcompass.backend.ingestion.api.OcrExtractionReader.Extraction;
import com.cvcompass.backend.mapping.api.CompletedMappings;
import com.cvcompass.backend.mapping.config.MappingRemoteProperties;
import com.cvcompass.backend.mapping.dto.ExtendedMappingResult;
import com.cvcompass.backend.mapping.dto.LlmExtractionV2Definition;
import com.cvcompass.backend.mapping.dto.MappingVersions;
import com.cvcompass.backend.mapping.remote.MappingRemoteException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

class MappingRemoteExtendedVerifierTests {
    private final MappingRemoteVerifier verifier = new MappingRemoteVerifier();
    private final Extraction input = MappingRemoteFixtures.input();
    private final String hash = MappingDigests.sha256(MappingDigests.canonical(input));

    private ExtendedMappingResult verify(ObjectNode body) {
        return verify(body, MappingRemoteFixtures.definitionV2());
    }

    private ExtendedMappingResult verify(ObjectNode body, LlmExtractionV2Definition definition) {
        return (ExtendedMappingResult)
                verifier.verify(
                        MappingRemoteFixtures.claimV2(definition),
                        input,
                        hash,
                        body,
                        MappingRemoteFixtures.provenance());
    }

    private ObjectNode body() {
        return MappingRemoteFixtures.resultV2(hash);
    }

    private ObjectNode row(String field) {
        var row = MappingRemoteFixtures.JSON.createObjectNode();
        switch (field) {
            case "products" ->
                    row.put("experience", 0)
                            .put("name", "Engineer")
                            .put("client", "Meadow Labs")
                            .put("domain", "Ngân hàng");
            case "skills" -> row.put("name", "Engineer");
            case "education" ->
                    row.put("school", "Meadow Labs")
                            .put("degree", "Engineer")
                            .putNull("major")
                            .put("start", "2020-01")
                            .put("end", "2022-03");
            case "languages" -> row.put("language", "OTHER").put("level", "Engineer");
            case "certificates" ->
                    row.put("name", "Engineer").put("issuer", "Meadow Labs").put("year", "2020");
        }
        var evidence = row.putObject("evidence");
        for (String key : row.propertyNames()) {
            if (List.of("experience", "domain", "evidence").contains(key) || row.path(key).isNull())
                continue;
            evidence.set(key, MappingRemoteFixtures.evidence(row.path(key).asString()));
        }
        return row;
    }

    private ArrayNode rows(ObjectNode body, String field) {
        return (ArrayNode) body.path("extended").path(field);
    }

    private void issue(ExtendedMappingResult result, String field, String code) {
        assertThat(result.issues())
                .singleElement()
                .satisfies(
                        value -> {
                            assertThat(value.code()).isEqualTo(code);
                            assertThat(value.field()).isEqualTo(field);
                            assertThat(value.evidence()).isEmpty();
                        });
    }

    @Test
    void coreIsIdenticalAcrossEnginesIncludingIncompleteAndDisabledFields() {
        for (boolean disabled : List.of(false, true)) {
            var old = MappingRemoteFixtures.definition();
            var config = config("skills", true, 300);
            if (disabled) {
                var fields = new java.util.TreeMap<>(old.fieldDefinitions());
                for (String name : List.of("summary", "gender", "experiences")) {
                    var field = fields.get(name);
                    fields.put(
                            name,
                            new com.cvcompass.backend.mapping.dto.LlmExtractionDefinition.Field(
                                    false, field.description(), field.type(), field.aliases()));
                }
                old =
                        new com.cvcompass.backend.mapping.dto.LlmExtractionDefinition(
                                4, old.engineCompatibility(), old.revision(), fields, old.other());
                config =
                        new LlmExtractionV2Definition(
                                5,
                                config.engineCompatibility(),
                                config.revision(),
                                fields,
                                config.other(),
                                config.extended());
            }
            var source =
                    new Extraction(
                            input.id(),
                            input.documentId(),
                            input.schemaVersion(),
                            disabled ? "partial" : "success",
                            input.legacy(),
                            input.pages(),
                            input.profileRevision(),
                            input.warnings());
            var claim = MappingRemoteFixtures.claim();
            var legacyClaim =
                    new com.cvcompass.backend.mapping.dto.MappingClaim(
                            claim.jobId(),
                            claim.extractionId(),
                            claim.configId(),
                            old.revision(),
                            old.engineCompatibility(),
                            claim.attempt(),
                            claim.token(),
                            claim.leaseExpiresAt(),
                            old);
            var first =
                    MappingRemoteFixtures.JSON.valueToTree(
                            verifier.verify(
                                    legacyClaim,
                                    source,
                                    hash,
                                    MappingRemoteFixtures.result(hash),
                                    MappingRemoteFixtures.provenance()));
            var second =
                    MappingRemoteFixtures.JSON.valueToTree(
                            verifier.verify(
                                    MappingRemoteFixtures.claimV2(config),
                                    source,
                                    hash,
                                    body(),
                                    MappingRemoteFixtures.provenance()));
            for (String name :
                    List.of(
                            "personalInfo",
                            "experiences",
                            "values",
                            "issues",
                            "quality",
                            "incompleteSource",
                            "reason"))
                assertThat(second.path(name)).as(name).isEqualTo(first.path(name));
        }
    }

    @Test
    void legacyEnvelopeDigestIsFrozen() {
        var result =
                verifier.verify(
                        MappingRemoteFixtures.claim(),
                        input,
                        hash,
                        MappingRemoteFixtures.result(hash),
                        MappingRemoteFixtures.provenance());
        assertThat(MappingDigests.sha256(MappingDigests.canonical(result)))
                .isEqualTo("2ce41393e8187ad0d33cbbb80af80a43b3ad1b47e18b7fd806d5db72d5040836");
    }

    @Test
    void extendedEnvelopeDigestIsFrozen() {
        assertThat(MappingDigests.sha256(MappingDigests.canonical(verify(body()))))
                .isEqualTo("30814b80a5cd55eae6b75fa62c9da3d0d4daa320e8ae622a589f12ae3ab262e1");
    }

    @Test
    void validCollectionsRoundTripAndPublishCoreAsSchema4() {
        var body = body();
        for (String field : LlmExtractionV2Definition.EXTENDED_FIELDS)
            rows(body, field).add(row(field));
        var result = verify(body);
        assertThat(result.schemaVersion()).isEqualTo(4);
        assertThat(result.engineVersion()).isEqualTo("llm-extraction/2.0");
        assertThat(result.issues()).isEmpty();
        var extended = result.extended();
        assertThat(extended.products())
                .singleElement()
                .satisfies(
                        product -> {
                            assertThat(product.experienceLocalId()).isEqualTo("llm-1");
                            assertThat(product.domainCode()).isEqualTo("BANKING");
                            assertThat(product.domainRaw()).isEqualTo("Ngân hàng");
                            assertThat(product.domainOtherLabel()).isNull();
                            assertThat(product.evidence().keySet())
                                    .containsExactly("client", "name");
                        });
        assertThat(extended.skills()).hasSize(1);
        assertThat(extended.education().getFirst().start().precision()).isEqualTo("MONTH");
        assertThat(extended.languages().getFirst().language()).isEqualTo("OTHER");
        assertThat(extended.certificates().getFirst().year()).isEqualTo(2020);
        assertThatThrownBy(() -> extended.skills().clear())
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> extended.skills().getFirst().evidence().clear())
                .isInstanceOf(UnsupportedOperationException.class);
        String envelope = MappingDigests.canonical(result);
        assertThat(MappingVersions.result(envelope, MappingRemoteFixtures.JSON)).isEqualTo(result);
        assertThat(
                        MappingDigests.canonical(
                                MappingVersions.result(envelope, MappingRemoteFixtures.JSON)))
                .isEqualTo(envelope);
        assertThat(
                        MappingDigests.sha256(
                                MappingDigests.canonical(
                                        MappingVersions.result(
                                                envelope, MappingRemoteFixtures.JSON))))
                .isEqualTo(MappingDigests.sha256(envelope));
        var api = new CompletedMappings(null, MappingRemoteFixtures.JSON);
        var persisted = new CompletedMappings.Result(1, 4, result.quality(), envelope, 11, 13, 12);
        assertThat(api.supportsPublicationVersion(persisted)).isTrue();
        assertThat(api.publishable(persisted))
                .hasValue(
                        new com.cvcompass.backend.mapping.api.PublishableMapping(
                                4, "llm-extraction/2.0", true, true));
    }

    @Test
    void fullDefaultCollectionsWithShortValuesFitTheUnchangedResultByteLimit() throws Exception {
        LlmExtractionV2Definition definition;
        try (var resource =
                getClass().getResourceAsStream("/mapping/llm-extraction-config-v2.json")) {
            assertThat(resource).isNotNull();
            definition =
                    (LlmExtractionV2Definition)
                            MappingVersions.config(
                                    new String(resource.readAllBytes(), StandardCharsets.UTF_8),
                                    MappingRemoteFixtures.JSON);
        }
        var body = body();
        for (String field : LlmExtractionV2Definition.EXTENDED_FIELDS) {
            for (int i = 0; i < definition.extended().get(field).maxItems(); i++)
                rows(body, field).add(row(field));
        }
        var result = verify(body, definition);
        assertThat(result.issues()).isEmpty();
        for (String field : LlmExtractionV2Definition.EXTENDED_FIELDS)
            assertThat(MappingRemoteFixtures.JSON.valueToTree(result.extended()).path(field))
                    .hasSize(definition.extended().get(field).maxItems());
        int limit = new MappingRemoteProperties().getMaxResultBytes();
        assertThat(limit).isEqualTo(1_048_576);
        assertThat(body.toString().getBytes(StandardCharsets.UTF_8).length).isLessThan(limit);
        assertThat(MappingDigests.canonical(result).getBytes(StandardCharsets.UTF_8).length)
                .isGreaterThan(64 * 1024)
                .isLessThan(limit);
    }

    @Test
    void nullableFieldsAndDegreeOnlyEducationRemainValid() {
        var body = body();
        rows(body, "products").add(row("products").putNull("client").putNull("domain"));
        ((ObjectNode) rows(body, "products").get(0).path("evidence")).remove("client");
        rows(body, "education")
                .add(row("education").putNull("school").putNull("start").putNull("end"));
        var evidence = (ObjectNode) rows(body, "education").get(0).path("evidence");
        for (String key : List.of("school", "start", "end")) evidence.remove(key);
        rows(body, "languages").add(row("languages").putNull("level"));
        ((ObjectNode) rows(body, "languages").get(0).path("evidence")).remove("level");
        rows(body, "certificates").add(row("certificates").putNull("issuer").putNull("year"));
        evidence = (ObjectNode) rows(body, "certificates").get(0).path("evidence");
        evidence.remove("issuer");
        evidence.remove("year");
        var result = verify(body);
        assertThat(result.issues()).isEmpty();
        assertThat(result.extended().education().getFirst().school()).isNull();
        assertThat(result.extended().education().getFirst().degree()).isEqualTo("Engineer");
        assertThat(result.extended().certificates().getFirst().year()).isNull();
    }

    @Test
    void truncationKeepsTheFirstValidItemInWorkerOrder() {
        var body = body();
        var first = row("skills").put("name", "e\u0301");
        ((ObjectNode) first.path("evidence"))
                .set("name", MappingRemoteFixtures.evidence("e\u0301"));
        rows(body, "skills").add(first).add(row("skills"));
        var result = verify(body, config("skills", true, 1));
        assertThat(result.extended().skills()).extracting("name").containsExactly("e\u0301");
        issue(result, "skills", "EXTENDED_TRUNCATED");
    }

    @Test
    void truncatedProductWithInvalidDomainDoesNotProduceDomainIssues() {
        var body = body();
        rows(body, "products").add(row("products"));
        rows(body, "products").add(row("products").put("domain", "synthetic-invalid-domain"));
        var result = verify(body, config("products", true, 1));
        assertThat(result.extended().products()).hasSize(1);
        assertThat(result.extended().products().getFirst().domainCode()).isEqualTo("BANKING");
        issue(result, "products", "EXTENDED_TRUNCATED");
    }

    @Test
    void truncatedValuesDoNotProduceEvidenceDateOrValueIssues() {
        for (String field : LlmExtractionV2Definition.EXTENDED_FIELDS) {
            var body = body();
            var badEvidence = row(field);
            var key = badEvidence.path("evidence").propertyNames().iterator().next();
            ((ObjectNode) badEvidence.path("evidence").path(key)).put("start", -1);
            rows(body, field).add(row(field)).add(badEvidence);
            if (field.equals("education")) rows(body, field).add(row(field).put("start", "1949"));
            if (field.equals("certificates")) rows(body, field).add(row(field).put("year", "1949"));
            String required =
                    switch (field) {
                        case "education" -> "school";
                        case "languages" -> "language";
                        default -> "name";
                    };
            rows(body, field).add(row(field).put(required, " "));
            var result = verify(body, config(field, true, 1));
            assertThat(MappingRemoteFixtures.JSON.valueToTree(result.extended()).path(field))
                    .hasSize(1);
            issue(result, field, "EXTENDED_TRUNCATED");
        }
    }

    @Test
    void truncatedTailStillRequiresEveryItemToHaveTheExactShape() {
        for (String field : LlmExtractionV2Definition.EXTENDED_FIELDS) {
            var body = body();
            var malformed = row(field);
            malformed.put("unexpected", true);
            rows(body, field).add(row(field)).add(malformed);
            assertThatThrownBy(() -> verify(body, config(field, true, 1)))
                    .isInstanceOfSatisfying(
                            MappingRemoteException.class,
                            error -> assertThat(error.status()).isEqualTo(422))
                    .hasMessage("INVALID_RESULT");
        }
    }

    @Test
    void evidenceFailureDropsOnlyThatItemForEveryCollection() {
        for (String field : LlmExtractionV2Definition.EXTENDED_FIELDS) {
            var body = body();
            var bad = row(field);
            var key = bad.path("evidence").propertyNames().iterator().next();
            ((ObjectNode) bad.path("evidence").path(key)).put("text", "fabricated");
            rows(body, field).add(bad).add(row(field));
            var result = verify(body);
            assertThat(MappingRemoteFixtures.JSON.valueToTree(result.extended()).path(field))
                    .hasSize(1);
            issue(result, field, "EXTENDED_EVIDENCE_INVALID");
        }
    }

    @Test
    void integralEvidenceOffsetsOutsideIntRangeAreValueFailures() {
        for (String key : List.of("page", "start", "end")) {
            var body = body();
            var bad = row("skills");
            ((ObjectNode) bad.path("evidence").path("name")).put(key, Long.MAX_VALUE);
            rows(body, "skills").add(bad);
            issue(verify(body), "skills", "EXTENDED_EVIDENCE_INVALID");
        }
    }

    @Test
    void blankAndMissingEducationIdentityAreValueIssues() {
        for (String field : LlmExtractionV2Definition.EXTENDED_FIELDS) {
            var body = body();
            var bad = row(field);
            String key =
                    switch (field) {
                        case "education" -> "school";
                        case "languages" -> "language";
                        default -> "name";
                    };
            bad.put(key, " ");
            rows(body, field).add(bad);
            var result = verify(body);
            assertThat(MappingRemoteFixtures.JSON.valueToTree(result.extended()).path(field))
                    .isEmpty();
            issue(result, field, "EXTENDED_VALUE_INVALID");
        }
        var body = body();
        var bad = row("education").putNull("school").putNull("degree");
        ((ObjectNode) bad.path("evidence")).remove("school");
        ((ObjectNode) bad.path("evidence")).remove("degree");
        rows(body, "education").add(bad);
        issue(verify(body), "education", "EXTENDED_VALUE_INVALID");
    }

    @Test
    void educationWithNullSchoolAndDegreeIsDroppedWithoutRejectingTheOtherRows() {
        var body = body();
        var missingIdentity = row("education").putNull("school").putNull("degree");
        ((ObjectNode) missingIdentity.path("evidence")).remove("school");
        ((ObjectNode) missingIdentity.path("evidence")).remove("degree");
        rows(body, "education").add(missingIdentity).add(row("education"));
        var result = verify(body);
        assertThat(result.extended().education())
                .singleElement()
                .satisfies(education -> assertThat(education.school()).isEqualTo("Meadow Labs"));
        issue(result, "education", "EXTENDED_VALUE_INVALID");
    }

    @Test
    void malformedShapesRejectTheWholeResultEvenForDisabledCollections() {
        for (String field : LlmExtractionV2Definition.EXTENDED_FIELDS) {
            for (String mode :
                    List.of(
                            "array",
                            "row",
                            "missing",
                            "extra",
                            "type",
                            "spanKeys",
                            "spanType",
                            "evidenceKeys",
                            "limit")) {
                var body = body();
                var bad = row(field);
                rows(body, field).add(bad);
                var key = bad.path("evidence").propertyNames().iterator().next();
                switch (mode) {
                    case "array" -> ((ObjectNode) body.path("extended")).putNull(field);
                    case "row" -> {
                        rows(body, field).removeAll();
                        rows(body, field).addNull();
                    }
                    case "missing" -> bad.remove("evidence");
                    case "extra" -> bad.put("extra", true);
                    case "type" -> bad.put(key, 123);
                    case "spanKeys" ->
                            ((ObjectNode) bad.path("evidence").path(key)).put("extra", 1);
                    case "spanType" ->
                            ((ObjectNode) bad.path("evidence").path(key)).put("page", "1");
                    case "evidenceKeys" -> ((ObjectNode) bad.path("evidence")).remove(key);
                    case "limit" -> {
                        for (int i = 0; i < 300; i++) rows(body, field).add(row(field));
                    }
                }
                assertThatThrownBy(() -> verify(body, config(field, false, 0)))
                        .isInstanceOfSatisfying(
                                MappingRemoteException.class,
                                e -> assertThat(e.status()).isEqualTo(422))
                        .hasMessage("INVALID_RESULT");
            }
        }
        var body = body();
        rows(body, "products").add(row("products").put("experience", 0.5));
        assertThatThrownBy(() -> verify(body)).hasMessage("INVALID_RESULT");
    }

    private LlmExtractionV2Definition config(String field, boolean enabled, int maxItems) {
        var node =
                (ObjectNode)
                        MappingRemoteFixtures.JSON.readTree(
                                MappingDigests.canonical(MappingRemoteFixtures.definitionV2()));
        ((ObjectNode) node.path("extended").path(field))
                .put("enabled", enabled)
                .put("maxItems", maxItems);
        return (LlmExtractionV2Definition)
                MappingVersions.config(node.toString(), MappingRemoteFixtures.JSON);
    }

    @Test
    void disabledCollectionsAndFirstValidItemsRespectLimits() {
        for (String field : LlmExtractionV2Definition.EXTENDED_FIELDS) {
            var body = body();
            var bad = row(field);
            var key = bad.path("evidence").propertyNames().iterator().next();
            ((ObjectNode) bad.path("evidence").path(key)).put("start", -1);
            rows(body, field).add(bad).add(row(field)).add(row(field));
            var disabled = verify(body, config(field, false, 0));
            issue(disabled, field, "FIELD_DISABLED");
            assertThat(MappingRemoteFixtures.JSON.valueToTree(disabled.extended()).path(field))
                    .isEmpty();
            var limited = verify(body, config(field, true, 1));
            assertThat(MappingRemoteFixtures.JSON.valueToTree(limited.extended()).path(field))
                    .hasSize(1);
            assertThat(limited.issues())
                    .extracting("code")
                    .containsExactly("EXTENDED_EVIDENCE_INVALID", "EXTENDED_TRUNCATED");
            assertThat(verify(body, config(field, true, 0)).issues())
                    .extracting("code")
                    .containsExactly("EXTENDED_TRUNCATED");
        }
    }

    @Test
    void domainsAcceptKnownOtherAndNullAndKeepProductWhenInvalid() {
        for (String domain : List.of("Ngân hàng", "Khác: Mây hư cấu", "unknown", "Khác: ")) {
            var body = body();
            rows(body, "products").add(row("products").put("domain", domain));
            var result = verify(body);
            var product = result.extended().products().getFirst();
            if (domain.equals("Ngân hàng")) assertThat(product.domainCode()).isEqualTo("BANKING");
            else if (domain.equals("Khác: Mây hư cấu")) {
                assertThat(product.domainCode()).isEqualTo("OTHER");
                assertThat(product.domainOtherLabel()).isEqualTo("Mây hư cấu");
            } else {
                assertThat(product.domainRaw()).isNull();
                assertThat(product.domainCode()).isNull();
                assertThat(product.domainOtherLabel()).isNull();
                issue(result, "products", "PRODUCT_DOMAIN_INVALID");
            }
        }
        var body = body();
        rows(body, "products").add(row("products").putNull("domain"));
        assertThat(verify(body).extended().products().getFirst().domainRaw()).isNull();
        assertThat(verify(body).issues()).isEmpty();
    }

    @Test
    void outOfRangeProductLinksAndDisabledExperiencesCannotAttachProducts() {
        for (long index : List.of(-1L, 1L, Long.MAX_VALUE)) {
            var body = body();
            rows(body, "products").add(row("products").put("experience", index));
            var result = verify(body);
            assertThat(result.extended().products()).isEmpty();
            issue(result, "products", "PRODUCT_EXPERIENCE_UNLINKED");
        }
        var node =
                (ObjectNode)
                        MappingRemoteFixtures.JSON.readTree(
                                MappingDigests.canonical(MappingRemoteFixtures.definitionV2()));
        ((ObjectNode) node.path("fields").path("experiences")).put("enabled", false);
        var definition =
                (LlmExtractionV2Definition)
                        MappingVersions.config(node.toString(), MappingRemoteFixtures.JSON);
        var body = body();
        rows(body, "products").add(row("products"));
        var result = verify(body, definition);
        assertThat(result.experiences()).isEmpty();
        assertThat(result.extended().products()).isEmpty();
        assertThat(result.issues())
                .extracting("code")
                .containsExactly("FIELD_DISABLED", "PRODUCT_EXPERIENCE_UNLINKED");
    }

    @Test
    void educationDatesAndCertificateYearsAreValidatedPerItem() {
        for (String date : List.of("1949", "2101", "2020-13", "2020-01-01", "2025", "")) {
            var body = body();
            rows(body, "education").add(row("education").put("start", date));
            issue(verify(body), "education", "EXTENDED_DATE_INVALID");
        }
        for (String year : List.of("1949", "2101", "20", "2020-01", "", "OTHER")) {
            var body = body();
            rows(body, "certificates").add(row("certificates").put("year", year));
            issue(verify(body), "certificates", "EXTENDED_DATE_INVALID");
        }
        var body = body();
        var school = row("education").put("start", "2020").put("end", "2020-01");
        ((ObjectNode) school.path("evidence"))
                .set("end", MappingRemoteFixtures.evidence("2020-01"));
        rows(body, "education").add(school);
        assertThat(verify(body).extended().education()).hasSize(1);
    }

    @Test
    void workerExtendedFieldsAreV2OnlyAndNewServerCodesCannotBeSpoofed() {
        for (String field : LlmExtractionV2Definition.EXTENDED_FIELDS) {
            var body = body();
            body.withArray("issues")
                    .addObject()
                    .put("code", "PRODUCT_UNLINKED")
                    .put("field", field);
            issue(verify(body), field, "PRODUCT_UNLINKED");
            body.remove("extended");
            assertThatThrownBy(
                            () ->
                                    verifier.verify(
                                            MappingRemoteFixtures.claim(),
                                            input,
                                            hash,
                                            body,
                                            MappingRemoteFixtures.provenance()))
                    .hasMessage("INVALID_RESULT");
        }
        for (String code :
                List.of(
                        "EXTENDED_EVIDENCE_INVALID",
                        "EXTENDED_DATE_INVALID",
                        "EXTENDED_VALUE_INVALID",
                        "EXTENDED_TRUNCATED",
                        "PRODUCT_DOMAIN_INVALID",
                        "PRODUCT_EXPERIENCE_UNLINKED")) {
            var body = body();
            body.withArray("issues").addObject().put("code", code).put("field", "products");
            assertThatThrownBy(() -> verify(body)).hasMessage("INVALID_RESULT");
        }
    }

    @Test
    void enginesKeepExactBodyKeysAndExtendedContainerKeys() {
        for (String mode : List.of("missing", "extra", "null", "fieldMissing", "fieldExtra")) {
            var body = body();
            switch (mode) {
                case "missing" -> body.remove("extended");
                case "extra" -> body.put("extra", true);
                case "null" -> body.putNull("extended");
                case "fieldMissing" -> ((ObjectNode) body.path("extended")).remove("skills");
                case "fieldExtra" -> ((ObjectNode) body.path("extended")).putArray("unknown");
            }
            assertThatThrownBy(() -> verify(body)).hasMessage("INVALID_RESULT");
        }
        assertThatThrownBy(
                        () ->
                                verifier.verify(
                                        MappingRemoteFixtures.claim(),
                                        input,
                                        hash,
                                        body(),
                                        MappingRemoteFixtures.provenance()))
                .hasMessage("INVALID_RESULT");
    }

    @Test
    void schema4KeepsV3PersonalAndGenderInvariantsAndOwnEngineGate() {
        var result = verify(body());
        for (String mode : List.of("engine", "schema", "fields", "gender", "extended")) {
            var envelope =
                    (ObjectNode)
                            MappingRemoteFixtures.JSON.readTree(MappingDigests.canonical(result));
            switch (mode) {
                case "engine" -> envelope.put("engineVersion", "llm-extraction/1.0");
                case "schema" -> envelope.put("schemaVersion", 3);
                case "fields" -> ((ObjectNode) envelope.path("personalInfo")).remove("dateOfBirth");
                case "gender" ->
                        ((ObjectNode) envelope.path("personalInfo").path("gender"))
                                .put("normalized", "OTHER");
                case "extended" -> envelope.putNull("extended");
            }
            assertThatThrownBy(
                            () ->
                                    MappingVersions.result(
                                            envelope.toString(), MappingRemoteFixtures.JSON))
                    .isInstanceOf(RuntimeException.class);
            var api = new CompletedMappings(null, MappingRemoteFixtures.JSON);
            assertThat(
                            api.publishable(
                                    new CompletedMappings.Result(
                                            1,
                                            4,
                                            result.quality(),
                                            envelope.toString(),
                                            11,
                                            13,
                                            12)))
                    .isEmpty();
        }
    }

    @Test
    void extendedAndPersonalEnvelopesRejectTheSameInvalidPersonalFields() {
        var valid = verify(body());
        // Reusing the v3 constructor keeps personal invariants aligned across both envelopes.
        for (String mode :
                List.of(
                        "gender",
                        "alternative",
                        "unexplainedGender",
                        "missingGender",
                        "missingField")) {
            var extended =
                    (ObjectNode)
                            MappingRemoteFixtures.JSON.readTree(MappingDigests.canonical(valid));
            var personal = (ObjectNode) extended.path("personalInfo");
            var gender = (ObjectNode) personal.path("gender");
            switch (mode) {
                case "gender" -> gender.put("normalized", "OTHER");
                case "alternative" ->
                        gender.withArray("alternatives")
                                .addObject()
                                .put("raw", "OTHER")
                                .put("normalized", "OTHER")
                                .putArray("evidence");
                case "unexplainedGender" -> gender.withArray("issues").removeAll();
                case "missingGender" -> personal.remove("gender");
                case "missingField" -> personal.remove("fullName");
            }
            var legacy = extended.deepCopy();
            legacy.remove("extended");
            legacy.put("schemaVersion", 3).put("engineVersion", "llm-extraction/1.0");
            for (ObjectNode envelope : List.of(legacy, extended))
                assertThatThrownBy(
                                () ->
                                        MappingVersions.result(
                                                envelope.toString(), MappingRemoteFixtures.JSON))
                        .as(mode + " schema " + envelope.path("schemaVersion").asInt())
                        .isInstanceOf(RuntimeException.class);
        }
    }
}
