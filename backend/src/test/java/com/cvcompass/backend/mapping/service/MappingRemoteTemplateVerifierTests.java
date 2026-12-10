package com.cvcompass.backend.mapping.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.cvcompass.backend.ingestion.api.OcrExtractionReader.Extraction;
import com.cvcompass.backend.ingestion.api.OcrExtractionReader.Link;
import com.cvcompass.backend.ingestion.api.OcrExtractionReader.Page;
import com.cvcompass.backend.mapping.dto.ExtendedMappingResult;
import com.cvcompass.backend.mapping.dto.LlmExtractionV3Definition;
import com.cvcompass.backend.mapping.dto.MappingVersions;
import com.cvcompass.backend.mapping.dto.TemplateMappingResult;
import com.cvcompass.backend.mapping.remote.MappingRemoteException;
import java.util.List;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

class MappingRemoteTemplateVerifierTests {
    private static final String EXTRA =
            "\nMục tiêu: Phát triển hệ thống\nQuê quán: Xã Hư Cấu\nNguyễn Mẫu, Trưởng phòng,"
                    + " ref@example.invalid, 0900 000 000\nKhóa học Mẫu 2021\nLương: 15-18 triệu\n"
                    + "https://example.invalid/u/an.\njavascript:void0\n";
    private static final String RAW = MappingRemoteFixtures.RAW + EXTRA;
    private final MappingRemoteVerifier verifier = new MappingRemoteVerifier();
    private final Extraction input =
            new Extraction(
                    11,
                    12,
                    "cv-compass.ocr/2.1",
                    "success",
                    false,
                    List.of(
                            new Page(
                                    1,
                                    "ok",
                                    RAW,
                                    List.of(),
                                    List.of(
                                            new Link("https://example.invalid/p/demo", "Hồ sơ"),
                                            new Link("mailto:x@example.invalid", null)))),
                    "synthetic-profile",
                    List.of());
    private final String hash = MappingDigests.sha256(MappingDigests.canonical(input));

    private ObjectNode ev(String text) {
        int start = RAW.codePointCount(0, RAW.indexOf(text));
        return MappingRemoteFixtures.JSON
                .createObjectNode()
                .put("page", 1)
                .put("start", start)
                .put("end", start + text.codePointCount(0, text.length()))
                .put("text", text);
    }

    private ObjectNode body() {
        var body = MappingRemoteFixtures.resultV3(hash);
        var template = (ObjectNode) body.path("template");
        template.putObject("hometown").put("value", "Xã Hư Cấu").set("evidence", ev("Xã Hư Cấu"));
        var objective = template.putObject("objective").put("value", "Phát triển hệ thống");
        objective.putArray("evidence").add(ev("Phát triển hệ thống"));
        var current = ((ObjectNode) template.path("salary")).putObject("current");
        current.put("value", "15-18 triệu").set("evidence", ev("15-18 triệu"));
        var reference = ((ArrayNode) template.path("references")).addObject();
        reference.put("name", "Nguyễn Mẫu").put("title", "Trưởng phòng").putNull("company");
        reference.putNull("relation").put("email", "ref@example.invalid");
        reference.put("phone", "0900 000 000");
        reference.set("span", ev("Nguyễn Mẫu, Trưởng phòng, ref@example.invalid, 0900 000 000"));
        var proof = reference.putObject("evidence");
        for (String key : List.of("name", "title", "email", "phone"))
            proof.set(key, ev(reference.path(key).asString()));
        var achievement = ((ArrayNode) template.path("achievements")).addObject();
        achievement.put("kind", "TRAINING").put("name", "Khóa học Mẫu").putNull("organization");
        achievement.put("year", "2021");
        achievement.putObject("evidence").set("name", ev("Khóa học Mẫu"));
        ((ObjectNode) achievement.path("evidence")).set("year", ev("2021"));
        var links = (ArrayNode) template.path("links");
        links.addObject()
                .put("url", "https://example.invalid/u/an")
                .put("source", "TEXT")
                .set("evidence", ev("https://example.invalid/u/an."));
        var annotation =
                links.addObject()
                        .put("url", "https://example.invalid/p/demo")
                        .put("source", "ANNOTATION")
                        .putObject("evidence");
        annotation.put("page", 1).put("index", 0);
        return body;
    }

    private ObjectNode template(ObjectNode body) {
        return (ObjectNode) body.path("template");
    }

    private TemplateMappingResult verify(ObjectNode body) {
        return verify(body, MappingRemoteFixtures.definitionV3());
    }

    private TemplateMappingResult verify(ObjectNode body, LlmExtractionV3Definition definition) {
        return (TemplateMappingResult)
                verifier.verify(
                        MappingRemoteFixtures.claimV3(definition),
                        input,
                        hash,
                        body,
                        MappingRemoteFixtures.provenance());
    }

    private LlmExtractionV3Definition config(String field, boolean enabled, int max) {
        var node =
                (ObjectNode)
                        MappingRemoteFixtures.JSON.readTree(
                                MappingDigests.canonical(MappingRemoteFixtures.definitionV3()));
        ((ObjectNode) node.path("template"))
                .putObject(field)
                .put("enabled", enabled)
                .put("maxItems", max);
        return (LlmExtractionV3Definition)
                MappingVersions.config(node.toString(), MappingRemoteFixtures.JSON);
    }

    private void onlyIssue(TemplateMappingResult result, String field, String code) {
        assertThat(result.issues())
                .singleElement()
                .satisfies(
                        issue -> {
                            assertThat(issue.code()).isEqualTo(code);
                            assertThat(issue.field()).isEqualTo(field);
                        });
    }

    private void rejected(ObjectNode body) {
        assertThatThrownBy(() -> verify(body))
                .isInstanceOfSatisfying(
                        MappingRemoteException.class, e -> assertThat(e.status()).isEqualTo(422));
    }

    @Test
    void validTemplateRoundTripsAsEnvelopeFive() {
        var result = verify(body());
        assertThat(result.issues()).isEmpty();
        var template = result.template();
        assertThat(template.objective().value()).isEqualTo("Phát triển hệ thống");
        assertThat(template.hometown().value()).isEqualTo("Xã Hư Cấu");
        assertThat(template.salary().current().value()).isEqualTo("15-18 triệu");
        assertThat(template.salary().expected()).isNull();
        assertThat(template.references())
                .singleElement()
                .satisfies(
                        ref -> {
                            assertThat(ref.phone()).isEqualTo("0900 000 000");
                            assertThat(ref.evidence())
                                    .containsKeys("name", "title", "email", "phone");
                        });
        assertThat(template.achievements().getFirst().year()).isEqualTo(2021);
        assertThat(template.links()).extracting("source").containsExactly("TEXT", "ANNOTATION");
        assertThat(template.links().get(1).annotation().text()).isEqualTo("Hồ sơ");
        // Reference contacts are not the candidate's contacts.
        assertThat(result.personalInfo().get("email").raw()).isNull();
        String envelope = MappingDigests.canonical(result);
        assertThat(MappingVersions.result(envelope, MappingRemoteFixtures.JSON)).isEqualTo(result);
    }

    @Test
    void coreAndExtendedMatchEngineTwoWhenTemplateIsIgnored() {
        var v3 = verify(MappingRemoteFixtures.resultV3(hash));
        var v2 =
                (ExtendedMappingResult)
                        verifier.verify(
                                MappingRemoteFixtures.claimV2(MappingRemoteFixtures.definitionV2()),
                                input,
                                hash,
                                MappingRemoteFixtures.resultV2(hash),
                                MappingRemoteFixtures.provenance());
        for (String name :
                List.of(
                        "personalInfo",
                        "experiences",
                        "values",
                        "issues",
                        "extended",
                        "quality",
                        "incompleteSource",
                        "reason")) {
            assertThat(MappingRemoteFixtures.JSON.valueToTree(v3).path(name))
                    .as(name)
                    .isEqualTo(MappingRemoteFixtures.JSON.valueToTree(v2).path(name));
        }
        assertThat(v3.template().references()).isEmpty();
        assertThat(v3.template().salary()).isNull();
    }

    @Test
    void templateKeyIsRequiredOnlyForEngineThree() {
        var missing = body();
        missing.remove("template");
        rejected(missing);
        var extra = body();
        extra.putObject("template2");
        rejected(extra);
        assertThatThrownBy(
                        () ->
                                verifier.verify(
                                        MappingRemoteFixtures.claimV2(
                                                MappingRemoteFixtures.definitionV2()),
                                        input,
                                        hash,
                                        body(),
                                        MappingRemoteFixtures.provenance()))
                .isInstanceOf(MappingRemoteException.class);
    }

    @Test
    void structuralErrorsFailTheWholeResult() {
        var tooMany = body();
        var links = (ArrayNode) template(tooMany).path("links");
        for (int i = 0; i < 301; i++) links.add(links.get(0));
        rejected(tooMany);
        var unknownKey = body();
        ((ObjectNode) template(unknownKey).path("links").get(0)).put("extra", 1);
        rejected(unknownKey);
        var wrongType = body();
        template(wrongType).put("achievements", "x");
        rejected(wrongType);
        var wrongRow = body();
        ((ObjectNode) template(wrongRow).path("references").get(0)).put("name", 5);
        rejected(wrongRow);
        var wrongEvidenceKeys = body();
        ((ObjectNode) template(wrongEvidenceKeys).path("references").get(0).path("evidence"))
                .remove("phone");
        rejected(wrongEvidenceKeys);
    }

    @Test
    void valueErrorsDropTheItemWithAnIssue() {
        var offset = body();
        ((ObjectNode) template(offset).path("links").get(0).path("evidence")).put("start", 0);
        var result = verify(offset);
        assertThat(result.template().links()).hasSize(1);
        onlyIssue(result, "links", "TEMPLATE_EVIDENCE_INVALID");

        var hometown = body();
        ((ObjectNode) template(hometown).path("hometown")).put("value", "Nơi khác");
        result = verify(hometown);
        assertThat(result.template().hometown()).isNull();
        onlyIssue(result, "hometown", "TEMPLATE_EVIDENCE_INVALID");

        var index = body();
        ((ObjectNode) template(index).path("links").get(1).path("evidence")).put("index", 5);
        result = verify(index);
        assertThat(result.template().links()).hasSize(1);
        onlyIssue(result, "links", "TEMPLATE_EVIDENCE_INVALID");

        var mailto = body();
        ((ObjectNode) template(mailto).path("links").get(1).path("evidence")).put("index", 1);
        ((ObjectNode) template(mailto).path("links").get(1)).put("url", "mailto:x@example.invalid");
        result = verify(mailto);
        onlyIssue(result, "links", "LINK_INVALID");

        var objective = body();
        ((ObjectNode) template(objective).path("objective")).put("value", "Khác hẳn");
        result = verify(objective);
        assertThat(result.template().objective()).isNull();
        onlyIssue(result, "objective", "TEMPLATE_EVIDENCE_INVALID");
    }

    @Test
    void schemeOutsideHttpIsRejectedAsLinkInvalid() {
        var body = body();
        var row = (ObjectNode) template(body).path("links").get(0);
        row.put("url", "javascript:void0");
        row.set("evidence", ev("javascript:void0"));
        var result = verify(body);
        assertThat(result.template().links()).hasSize(1);
        onlyIssue(result, "links", "LINK_INVALID");
    }

    @Test
    void invalidYearsKindsAndUrlMismatchDropTheItem() {
        for (String year : List.of("1949", "2101", "22")) {
            var body = body();
            ((ObjectNode) template(body).path("achievements").get(0)).put("year", year);
            var result = verify(body);
            assertThat(result.template().achievements()).as(year).isEmpty();
            onlyIssue(result, "achievements", "TEMPLATE_VALUE_INVALID");
        }
        var kind = body();
        ((ObjectNode) template(kind).path("achievements").get(0)).put("kind", "OTHER");
        var result = verify(kind);
        assertThat(result.template().achievements()).isEmpty();
        onlyIssue(result, "achievements", "TEMPLATE_VALUE_INVALID");
        var url = body();
        ((ObjectNode) template(url).path("links").get(0)).put("url", "https://example.invalid/x");
        result = verify(url);
        onlyIssue(result, "links", "TEMPLATE_VALUE_INVALID");
    }

    @Test
    void contactOutsideReferenceSpanIsDroppedFromTheReferenceOnly() {
        var body = body();
        var row = (ObjectNode) template(body).path("references").get(0);
        ((ObjectNode) row.path("evidence")).set("phone", ev("2021"));
        row.put("phone", "2021");
        var result = verify(body);
        var reference = result.template().references().getFirst();
        assertThat(reference.phone()).isNull();
        assertThat(reference.email()).isEqualTo("ref@example.invalid");
        assertThat(result.issues()).extracting("code").contains("TEMPLATE_EVIDENCE_INVALID");
    }

    @Test
    void truncatesAndDisablesSections() {
        var body = body();
        var rows = (ArrayNode) template(body).path("references");
        rows.add(rows.get(0));
        var result = verify(body, config("references", true, 1));
        assertThat(result.template().references()).hasSize(1);
        onlyIssue(result, "references", "TEMPLATE_TRUNCATED");
        for (String field :
                List.of("references", "achievements", "links", "hometown", "objective", "salary")) {
            result = verify(body(), config(field, false, 0));
            assertThat(result.issues())
                    .as(field)
                    .anyMatch(i -> i.code().equals("FIELD_DISABLED") && i.field().equals(field));
            JsonNode kept = MappingRemoteFixtures.JSON.valueToTree(result.template()).path(field);
            assertThat(kept.isNull() || kept.isEmpty()).as(field).isTrue();
        }
    }

    @Test
    void referenceContactsAreRemovedFromCandidateContacts() {
        var body = body();
        var personal = (ObjectNode) body.path("personal");
        personal.putObject("email")
                .put("value", "ref@example.invalid")
                .set("evidence", ev("ref@example.invalid"));
        personal.putObject("phone")
                .put("value", "0900 000 000")
                .set("evidence", ev("0900 000 000"));
        ((ArrayNode) body.path("other"))
                .addObject()
                .put("label", "email")
                .put("value", "ref@example.invalid")
                .set("evidence", ev("ref@example.invalid"));
        ((ArrayNode) body.path("other"))
                .addObject()
                .put("label", "url")
                .put("value", "https://example.invalid/u/an")
                .set("evidence", ev("https://example.invalid/u/an"));
        var result = verify(body);
        assertThat(result.personalInfo().get("email").raw()).isNull();
        assertThat(result.personalInfo().get("email").state()).isEqualTo("NOT_FOUND");
        assertThat(result.personalInfo().get("phone").raw()).isNull();
        assertThat(result.values()).extracting("field").containsExactly("other:synthetic");
        assertThat(result.issues())
                .extracting("code")
                .containsExactlyInAnyOrder(
                        "CONTACT_IN_REFERENCE",
                        "CONTACT_IN_REFERENCE",
                        "CONTACT_IN_REFERENCE",
                        "LINK_INVALID");
        // Engine 2.0 keeps legacy behavior: no reference awareness.
        assertThat(
                        ((ExtendedMappingResult)
                                        verifier.verify(
                                                MappingRemoteFixtures.claimV2(
                                                        MappingRemoteFixtures.definitionV2()),
                                                input,
                                                hash,
                                                MappingRemoteFixtures.resultV2(hash),
                                                MappingRemoteFixtures.provenance()))
                                .values())
                .hasSize(1);
    }

    @Test
    void workerCannotReportServerOwnedTemplateIssueCodes() {
        for (String code :
                List.of(
                        "TEMPLATE_EVIDENCE_INVALID",
                        "TEMPLATE_VALUE_INVALID",
                        "TEMPLATE_TRUNCATED",
                        "LINK_INVALID",
                        "CONTACT_IN_REFERENCE")) {
            var body = body();
            ((ArrayNode) body.path("issues")).addObject().put("code", code).putNull("field");
            rejected(body);
        }
    }
}
