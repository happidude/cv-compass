package com.cvcompass.backend.mapping.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.cvcompass.backend.ingestion.api.OcrExtractionReader.Extraction;
import com.cvcompass.backend.ingestion.api.OcrExtractionReader.Link;
import com.cvcompass.backend.ingestion.api.OcrExtractionReader.Page;
import com.cvcompass.backend.mapping.api.CompletedMappings;
import com.cvcompass.backend.mapping.api.PublishableMapping;
import com.cvcompass.backend.mapping.dto.LlmExtractionDefinition;
import com.cvcompass.backend.mapping.dto.LlmExtractionV2Definition;
import com.cvcompass.backend.mapping.dto.LlmExtractionV3Definition;
import com.cvcompass.backend.mapping.dto.MappingVersions;
import com.cvcompass.backend.mapping.dto.TemplateMappingResult;
import com.cvcompass.backend.mapping.remote.MappingRemoteException;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/** Black-box checks of docs/contracts/llm-remote-template.md through the real verifier. */
class MappingRemoteTemplateContractTests {
    private static final String P1 =
            "Trần Văn Mẫu\ntranvanmau@example.invalid\n0900 111 222\nQuê quán:  Xã   Hư Cấu\n"
                    + "Mục tiêu: Xây dựng\nhệ thống\n\ttin cậy\n";
    // The reference line starts at offset 0 so its numeric range overlaps the page-1 header.
    private static final String REF = "Lê Thị Mẫu, Giám đốc, ref@example.invalid, 0900 333 444";
    private static final String P2 = REF + "\nTrần Văn Mẫu\n";
    private static final List<String> PUNCTUATION =
            List.of(")", ".", ",", ";", ":", "!", "?", "]", "}", ">", "'", "\"");
    private static final String P3 =
            "https://example.invalid/a)\nhttps://example.invalid/b.\nhttps://example.invalid/c,\n"
                    + "https://example.invalid/d;\nhttps://example.invalid/e:\nhttps://example.invalid/f!\n"
                    + "https://example.invalid/g?\nhttps://example.invalid/h]\nhttps://example.invalid/i}\n"
                    + "https://example.invalid/j>\nhttps://example.invalid/k'\nhttps://example.invalid/l\"\n"
                    + "ftp://example.invalid/x\nhttps://example.invalid/a b\n-example.invalid/x\n"
                    + "localhost:8080/x\nexample.invalid:123456/x\nhttp://\nexample.invalid/plain\n"
                    + "Lương: 20 triệu\nKỳ vọng: 30 triệu\nTên giải: Giải Mẫu 1950\nGiải Mẫu 2100\n";

    private final MappingRemoteVerifier verifier = new MappingRemoteVerifier();

    private record Ctx(Extraction input, String hash) {}

    private Ctx ctx(String... pages) {
        var list = new ArrayList<Page>();
        for (int i = 0; i < pages.length; i++)
            list.add(
                    new Page(
                            i + 1,
                            "ok",
                            pages[i],
                            List.of(),
                            i == 1
                                    ? List.of(
                                            new Link("https://example.invalid/p2", "Trang 2"),
                                            new Link("mailto:x@example.invalid", null))
                                    : List.of()));
        var input =
                new Extraction(
                        11,
                        12,
                        "cv-compass.ocr/2.1",
                        "success",
                        false,
                        list,
                        "synthetic-profile",
                        List.of());
        return new Ctx(input, MappingDigests.sha256(MappingDigests.canonical(input)));
    }

    private Ctx standard() {
        return ctx(P1, P2, P3);
    }

    private static ObjectNode ev(Ctx c, int page, String text) {
        String raw = c.input().pages().get(page - 1).rawText();
        int index = raw.indexOf(text);
        assertThat(index).as("fixture text " + text).isGreaterThanOrEqualTo(0);
        int start = raw.codePointCount(0, index);
        return MappingRemoteFixtures.JSON
                .createObjectNode()
                .put("page", page)
                .put("start", start)
                .put("end", start + text.codePointCount(0, text.length()))
                .put("text", text);
    }

    private static ObjectNode value(String value, JsonNode evidence) {
        var node = MappingRemoteFixtures.JSON.createObjectNode().put("value", value);
        node.set("evidence", evidence);
        return node;
    }

    /** Engine 3.0 body: candidate header on page 1, empty template. */
    private ObjectNode body(Ctx c) {
        var body = MappingRemoteFixtures.resultV3(c.hash());
        var personal = (ObjectNode) body.path("personal");
        if (c.input().pages().getFirst().rawText().startsWith("Trần Văn Mẫu")) {
            personal.set("fullName", value("Trần Văn Mẫu", ev(c, 1, "Trần Văn Mẫu")));
            personal.set(
                    "email",
                    value("tranvanmau@example.invalid", ev(c, 1, "tranvanmau@example.invalid")));
            personal.set("phone", value("0900 111 222", ev(c, 1, "0900 111 222")));
        } else personalOff(body);
        personal.putNull("gender");
        personal.putNull("dateOfBirth");
        ((ArrayNode) body.path("experiences")).removeAll();
        ((ArrayNode) body.path("other")).removeAll();
        return body;
    }

    private void personalOff(ObjectNode body) {
        var personal = (ObjectNode) body.path("personal");
        for (String f : List.of("fullName", "email", "phone")) personal.putNull(f);
    }

    private ObjectNode template(ObjectNode body) {
        return (ObjectNode) body.path("template");
    }

    private ObjectNode reference(Ctx c, ObjectNode body) {
        var row = ((ArrayNode) template(body).path("references")).addObject();
        row.put("name", "Lê Thị Mẫu").put("title", "Giám đốc").putNull("company");
        row.putNull("relation").put("email", "ref@example.invalid");
        row.put("phone", "0900 333 444");
        row.set("span", ev(c, 2, REF));
        var proof = row.putObject("evidence");
        for (String key : List.of("name", "title", "email", "phone"))
            proof.set(key, ev(c, 2, row.path(key).asString()));
        return row;
    }

    private TemplateMappingResult verify(Ctx c, ObjectNode body) {
        return verify(c, body, MappingRemoteFixtures.definitionV3());
    }

    private TemplateMappingResult verify(Ctx c, ObjectNode body, LlmExtractionV3Definition d) {
        return (TemplateMappingResult)
                verifier.verify(
                        MappingRemoteFixtures.claimV3(d),
                        c.input(),
                        c.hash(),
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

    private void rejected(Ctx c, ObjectNode body, LlmExtractionV3Definition d) {
        assertThatThrownBy(() -> verify(c, body, d))
                .isInstanceOfSatisfying(
                        MappingRemoteException.class, e -> assertThat(e.status()).isEqualTo(422));
    }

    private static List<String> codes(TemplateMappingResult result) {
        return result.issues().stream().map(i -> i.code() + "@" + i.field()).toList();
    }

    private ObjectNode textLink(Ctx c, ObjectNode body, String url, String evidenceText) {
        var row = ((ArrayNode) template(body).path("links")).addObject();
        row.put("url", url).put("source", "TEXT").set("evidence", ev(c, 3, evidenceText));
        return row;
    }

    // ---- (1) engine 3.0 without template == engine 2.0 ----

    @Test
    void populatedBodyWithoutTemplateYieldsEngineTwoCoreAndExtended() {
        var c = standard();
        var body = body(c);
        reference(c, body);
        template(body).set("hometown", value("Xã Hư Cấu", ev(c, 1, "Xã   Hư Cấu")));
        var v3 = verify(c, body);
        assertThat(v3.issues()).isEmpty();
        var stripped = body.deepCopy();
        stripped.remove("template");
        var v2 =
                verifier.verify(
                        MappingRemoteFixtures.claimV2(MappingRemoteFixtures.definitionV2()),
                        c.input(),
                        c.hash(),
                        stripped,
                        MappingRemoteFixtures.provenance());
        var a = MappingRemoteFixtures.JSON.valueToTree(v3);
        var b = MappingRemoteFixtures.JSON.valueToTree(v2);
        for (String name :
                List.of(
                        "personalInfo",
                        "experiences",
                        "values",
                        "issues",
                        "extended",
                        "quality",
                        "incompleteSource",
                        "reason",
                        "inputSha256")) assertThat(a.path(name)).as(name).isEqualTo(b.path(name));
        assertThat(b.has("template")).isFalse();
        assertThat(a.path("template").path("references")).hasSize(1);
    }

    // ---- (2) per-rule positive and negative cases ----

    @Test
    void objectiveMultiSpanJoinsWithWhitespaceAndRequiresOrder() {
        var c = standard();
        var ok = body(c);
        var spans = MappingRemoteFixtures.JSON.createArrayNode();
        spans.add(ev(c, 1, "Xây dựng"));
        spans.add(ev(c, 1, "hệ thống"));
        spans.add(ev(c, 1, "tin cậy"));
        template(ok).set("objective", value("Xây dựng hệ thống tin cậy", spans));
        var result = verify(c, ok);
        assertThat(result.issues()).isEmpty();
        assertThat(result.template().objective().evidence()).hasSize(3);

        var reversed = body(c);
        var rev = MappingRemoteFixtures.JSON.createArrayNode();
        rev.add(ev(c, 1, "hệ thống"));
        rev.add(ev(c, 1, "Xây dựng"));
        template(reversed).set("objective", value("hệ thống Xây dựng", rev));
        result = verify(c, reversed);
        assertThat(result.template().objective()).isNull();
        assertThat(codes(result)).containsExactly("TEMPLATE_EVIDENCE_INVALID@objective");

        var empty = body(c);
        template(empty).set("objective", value("x", MappingRemoteFixtures.JSON.createArrayNode()));
        result = verify(c, empty);
        assertThat(result.template().objective()).isNull();
        assertThat(codes(result)).containsExactly("TEMPLATE_EVIDENCE_INVALID@objective");
    }

    @Test
    void objectiveValueCapIsSixThousandCodePoints() {
        for (int length : List.of(6000, 6001)) {
            String run = "ạ".repeat(length);
            var c = ctx("Mục tiêu " + run);
            var body = body(c);
            personalOff(body);
            var spans = MappingRemoteFixtures.JSON.createArrayNode().add(ev(c, 1, run));
            template(body).set("objective", value(run, spans));
            var result = verify(c, body);
            assertThat(result.template().objective() != null)
                    .as("" + length)
                    .isEqualTo(length == 6000);
            if (length == 6001)
                assertThat(codes(result)).containsExactly("TEMPLATE_VALUE_INVALID@objective");
        }
    }

    @Test
    void hometownValueMustEqualEvidenceAfterWhitespaceCollapse() {
        var c = standard();
        var ok = body(c);
        template(ok).set("hometown", value("Xã Hư Cấu", ev(c, 1, "Xã   Hư Cấu")));
        var result = verify(c, ok);
        assertThat(result.issues()).isEmpty();
        assertThat(result.template().hometown().evidence().text()).isEqualTo("Xã   Hư Cấu");
        var bad = body(c);
        template(bad).set("hometown", value("Xã Hư", ev(c, 1, "Xã   Hư Cấu")));
        result = verify(c, bad);
        assertThat(result.template().hometown()).isNull();
        assertThat(codes(result)).containsExactly("TEMPLATE_EVIDENCE_INVALID@hometown");
    }

    @Test
    void referenceContactsMustBeValidFormatAndInsideSpan() {
        var c = standard();
        var badEmail = body(c);
        var row = reference(c, badEmail);
        row.put("email", "not-an-email");
        ((ObjectNode) row.path("evidence")).set("email", ev(c, 2, "ref@example.invalid"));
        var result = verify(c, badEmail);
        // The row's evidence text no longer equals the claimed value, so only the email is lost.
        assertThat(result.template().references()).hasSize(1);
        assertThat(result.template().references().getFirst().email()).isNull();
        assertThat(codes(result)).contains("TEMPLATE_EVIDENCE_INVALID@references");

        var outside = body(c);
        row = reference(c, outside);
        row.put("email", "tranvanmau@example.invalid");
        ((ObjectNode) row.path("evidence")).set("email", ev(c, 1, "tranvanmau@example.invalid"));
        result = verify(c, outside);
        assertThat(result.template().references().getFirst().email()).isNull();
        assertThat(result.template().references().getFirst().phone()).isEqualTo("0900 333 444");

        var ok = body(c);
        reference(c, ok);
        result = verify(c, ok);
        assertThat(result.template().references().getFirst().email())
                .isEqualTo("ref@example.invalid");
        assertThat(result.issues()).isEmpty();
    }

    @Test
    void referencesOnRequestIsKeptWhenEnabledAndDisabledWithReferences() {
        var c = standard();
        var body = body(c);
        template(body).putObject("referencesOnRequest").set("evidence", ev(c, 2, "Giám đốc"));
        var result = verify(c, body);
        assertThat(result.issues()).isEmpty();
        assertThat(result.template().referencesOnRequest().text()).isEqualTo("Giám đốc");
        result = verify(c, body, config("references", false, 0));
        assertThat(result.template().referencesOnRequest()).isNull();
        assertThat(codes(result)).containsExactly("FIELD_DISABLED@references");
        var wrong = body.deepCopy();
        ((ObjectNode) template(wrong).path("referencesOnRequest").path("evidence")).put("start", 3);
        result = verify(c, wrong);
        assertThat(result.template().referencesOnRequest()).isNull();
        assertThat(codes(result)).containsExactly("TEMPLATE_EVIDENCE_INVALID@references");
    }

    @Test
    void achievementYearBoundariesAndNullYear() {
        var c = standard();
        for (String year : List.of("1950", "2100")) {
            var body = body(c);
            var row = ((ArrayNode) template(body).path("achievements")).addObject();
            row.put("kind", "ACHIEVEMENT").put("name", "Giải Mẫu").putNull("organization");
            row.put("year", year);
            row.putObject("evidence").set("name", ev(c, 3, "Giải Mẫu"));
            ((ObjectNode) row.path("evidence")).set("year", ev(c, 3, year));
            var result = verify(c, body);
            assertThat(result.issues()).as(year).isEmpty();
            assertThat(result.template().achievements().getFirst().year())
                    .isEqualTo(Integer.valueOf(year));
        }
        var none = body(c);
        var row = ((ArrayNode) template(none).path("achievements")).addObject();
        row.put("kind", "TRAINING").put("name", "Giải Mẫu").putNull("organization").putNull("year");
        row.putObject("evidence").set("name", ev(c, 3, "Giải Mẫu"));
        var result = verify(c, none);
        assertThat(result.issues()).isEmpty();
        assertThat(result.template().achievements().getFirst().year()).isNull();
    }

    @Test
    void salaryKeepsTheValidHalfAndDropsTheInvalidHalf() {
        var c = standard();
        var body = body(c);
        var salary = (ObjectNode) template(body).path("salary");
        salary.set("expected", value("30 triệu", ev(c, 3, "30 triệu")));
        var result = verify(c, body);
        assertThat(result.issues()).isEmpty();
        assertThat(result.template().salary().current()).isNull();
        assertThat(result.template().salary().expected().value()).isEqualTo("30 triệu");
        salary.set("current", value("99 triệu", ev(c, 3, "20 triệu")));
        result = verify(c, body);
        assertThat(result.template().salary().current()).isNull();
        assertThat(result.template().salary().expected()).isNotNull();
        assertThat(codes(result)).containsExactly("TEMPLATE_EVIDENCE_INVALID@salary");
    }

    @Test
    void trailingPunctuationSetIsStrippedForTextLinksOnly() {
        var c = standard();
        for (int i = 0; i < PUNCTUATION.size(); i++) {
            String suffix = PUNCTUATION.get(i);
            String bare = "https://example.invalid/" + "abcdefghijkl".charAt(i);
            var body = body(c);
            textLink(c, body, bare, bare + suffix);
            var result = verify(c, body);
            assertThat(result.issues()).as(suffix).isEmpty();
            assertThat(result.template().links().getFirst().url()).isEqualTo(bare);
            // Keeping the punctuation in the url must not match the stripped evidence rule.
            var kept = body(c);
            textLink(c, kept, bare + suffix, bare + suffix);
            result = verify(c, kept);
            assertThat(result.template().links()).as(suffix).isEmpty();
            assertThat(codes(result)).as(suffix).containsExactly("TEMPLATE_VALUE_INVALID@links");
        }
    }

    @Test
    void linkUrlGrammarRejectsNonHttpSpacesAndBadPorts() {
        var c = standard();
        for (String bad :
                List.of(
                        "ftp://example.invalid/x",
                        "https://example.invalid/a b",
                        "-example.invalid/x",
                        "localhost:8080/x",
                        "example.invalid:123456/x",
                        "http://")) {
            var body = body(c);
            textLink(c, body, bad, bad);
            var result = verify(c, body);
            assertThat(result.template().links()).as(bad).isEmpty();
            assertThat(codes(result)).as(bad).containsExactly("LINK_INVALID@links");
        }
        var bare = body(c);
        textLink(c, bare, "example.invalid/plain", "example.invalid/plain");
        var result = verify(c, bare);
        assertThat(result.issues()).isEmpty();
        assertThat(result.template().links().getFirst().url()).isEqualTo("example.invalid/plain");
    }

    @Test
    void linkLongerThanTwoThousandFortyEightIsInvalid() {
        for (int length : List.of(2048, 2049)) {
            String url = "https://example.invalid/" + "a".repeat(length - 24);
            var c = ctx("x", "y", url);
            var body = body(c);
            personalOff(body);
            textLink(c, body, url, url);
            var result = verify(c, body);
            assertThat(result.template().links().size())
                    .as("" + length)
                    .isEqualTo(length == 2048 ? 1 : 0);
            if (length == 2049) assertThat(codes(result)).containsExactly("LINK_INVALID@links");
        }
    }

    @Test
    void annotationLinksResolveOnTheirOwnPageAndRejectBadIndexOrUrl() {
        var c = standard();
        var ok = body(c);
        var row = ((ArrayNode) template(ok).path("links")).addObject();
        row.put("url", "https://example.invalid/p2").put("source", "ANNOTATION");
        row.putObject("evidence").put("page", 2).put("index", 0);
        var result = verify(c, ok);
        assertThat(result.issues()).isEmpty();
        assertThat(result.template().links().getFirst().annotation().page()).isEqualTo(2);
        assertThat(result.template().links().getFirst().annotation().text()).isEqualTo("Trang 2");

        for (int index : List.of(-1, 2)) {
            var bad = ok.deepCopy();
            ((ObjectNode) template(bad).path("links").get(0).path("evidence")).put("index", index);
            assertThat(codes(verify(c, bad)))
                    .as("" + index)
                    .containsExactly("TEMPLATE_EVIDENCE_INVALID@links");
        }
        var wrongPage = ok.deepCopy();
        ((ObjectNode) template(wrongPage).path("links").get(0).path("evidence")).put("page", 1);
        assertThat(codes(verify(c, wrongPage))).containsExactly("TEMPLATE_EVIDENCE_INVALID@links");
        var wrongUrl = ok.deepCopy();
        ((ObjectNode) template(wrongUrl).path("links").get(0))
                .put("url", "https://example.invalid/zz");
        assertThat(codes(verify(c, wrongUrl))).containsExactly("TEMPLATE_VALUE_INVALID@links");
    }

    @Test
    void maxItemsBoundaryAndTruncationOfOtherSections() {
        var c = standard();
        var body = body(c);
        textLink(c, body, "https://example.invalid/a", "https://example.invalid/a)");
        textLink(c, body, "https://example.invalid/b", "https://example.invalid/b.");
        var result = verify(c, body, config("links", true, 2));
        assertThat(result.template().links()).hasSize(2);
        assertThat(result.issues()).isEmpty();
        result = verify(c, body, config("links", true, 1));
        assertThat(result.template().links()).hasSize(1);
        assertThat(result.template().links().getFirst().url())
                .isEqualTo("https://example.invalid/a");
        assertThat(codes(result)).containsExactly("TEMPLATE_TRUNCATED@links");

        var achievements = body(c);
        var rows = (ArrayNode) template(achievements).path("achievements");
        for (int i = 0; i < 2; i++) {
            var row = rows.addObject();
            row.put("kind", "TRAINING")
                    .put("name", "Giải Mẫu")
                    .putNull("organization")
                    .putNull("year");
            row.putObject("evidence").set("name", ev(c, 3, "Giải Mẫu"));
        }
        result = verify(c, achievements, config("achievements", true, 1));
        assertThat(result.template().achievements()).hasSize(1);
        assertThat(codes(result)).containsExactly("TEMPLATE_TRUNCATED@achievements");
    }

    @Test
    void structuralErrorsInDisabledOrTruncatedItemsStillFailTheResult() {
        var c = standard();
        var body = body(c);
        textLink(c, body, "https://example.invalid/a", "https://example.invalid/a)");
        textLink(c, body, "https://example.invalid/b", "https://example.invalid/b.")
                .put("extra", 1);
        rejected(c, body, config("links", true, 1));
        rejected(c, body, config("links", false, 0));
        // A merely disabled but well-formed section is an issue, not a failure.
        var fine = body(c);
        textLink(c, fine, "https://example.invalid/a", "https://example.invalid/a)");
        assertThat(codes(verify(c, fine, config("links", false, 0))))
                .containsExactly("FIELD_DISABLED@links");
    }

    @Test
    void exactlyThreeHundredRowsAreAcceptedAndWorkerCannotReportFieldDisabled() {
        var c = standard();
        var body = body(c);
        for (int i = 0; i < 300; i++)
            textLink(c, body, "https://example.invalid/a", "https://example.invalid/a)");
        assertThat(verify(c, body).template().links()).hasSize(300);
        var issue = body(c);
        ((ArrayNode) issue.path("issues"))
                .addObject()
                .put("code", "FIELD_DISABLED")
                .putNull("field");
        rejected(c, issue, MappingRemoteFixtures.definitionV3());
    }

    // ---- (3) CONTACT_IN_REFERENCE with the reference on page 2 ----

    @Test
    void headerContactsSurviveAReferenceOnPageTwoAndReferenceEmailNeverLeaks() {
        var c = standard();
        var body = body(c);
        reference(c, body);
        var result = verify(c, body);
        assertThat(result.issues()).isEmpty();
        assertThat(result.personalInfo().get("email").raw())
                .isEqualTo("tranvanmau@example.invalid");
        assertThat(result.personalInfo().get("phone").raw()).isEqualTo("0900 111 222");
        assertThat(result.template().references().getFirst().email())
                .isEqualTo("ref@example.invalid");
        var candidateSide =
                MappingRemoteFixtures.JSON.valueToTree(result.personalInfo()).toString()
                        + MappingRemoteFixtures.JSON.valueToTree(result.values());
        assertThat(candidateSide).doesNotContain("ref@example.invalid", "0900 333 444");
    }

    @Test
    void candidateContactClaimedFromTheReferenceSpanOnPageTwoIsExcluded() {
        var c = standard();
        var body = body(c);
        reference(c, body);
        var personal = (ObjectNode) body.path("personal");
        personal.set("email", value("ref@example.invalid", ev(c, 2, "ref@example.invalid")));
        personal.set("phone", value("0900 333 444", ev(c, 2, "0900 333 444")));
        ((ArrayNode) body.path("other"))
                .addObject()
                .put("label", "email")
                .put("value", "ref@example.invalid")
                .set("evidence", ev(c, 2, "ref@example.invalid"));
        // Header-located other:email stays.
        ((ArrayNode) body.path("other"))
                .addObject()
                .put("label", "email")
                .put("value", "tranvanmau@example.invalid")
                .set("evidence", ev(c, 1, "tranvanmau@example.invalid"));
        var result = verify(c, body);
        assertThat(result.personalInfo().get("email").raw()).isNull();
        assertThat(result.personalInfo().get("phone").raw()).isNull();
        assertThat(codes(result))
                .containsExactlyInAnyOrder(
                        "CONTACT_IN_REFERENCE@references",
                        "CONTACT_IN_REFERENCE@references",
                        "CONTACT_IN_REFERENCE@references");
        assertThat(result.values()).hasSize(1);
        assertThat(result.values().getFirst().value()).isEqualTo("tranvanmau@example.invalid");
    }

    @Test
    void referenceSpanOnPageTwoNumericallyOverlappingHeaderDoesNotTouchPageOne() {
        var c = standard();
        var body = body(c);
        reference(c, body);
        var header = ev(c, 1, "tranvanmau@example.invalid");
        var span = (ObjectNode) template(body).path("references").get(0).path("span");
        assertThat(span.path("start").asInt()).isLessThanOrEqualTo(header.path("start").asInt());
        assertThat(span.path("end").asInt()).isGreaterThanOrEqualTo(header.path("end").asInt());
        var result = verify(c, body);
        assertThat(result.personalInfo().get("email").raw())
                .isEqualTo("tranvanmau@example.invalid");
        assertThat(codes(result)).doesNotContain("CONTACT_IN_REFERENCE@references");
    }

    // ---- (4) envelope 5 persistence ----

    @Test
    void envelopeFiveStoresTemplateVerbatimWithEvidenceAndIsReadBack() {
        var c = standard();
        var body = body(c);
        reference(c, body);
        template(body).set("hometown", value("Xã Hư Cấu", ev(c, 1, "Xã   Hư Cấu")));
        var row = ((ArrayNode) template(body).path("links")).addObject();
        row.put("url", "https://example.invalid/p2").put("source", "ANNOTATION");
        row.putObject("evidence").put("page", 2).put("index", 0);
        var result = verify(c, body);
        assertThat(result.issues()).isEmpty();

        String envelope = MappingDigests.canonical(result);
        var stored = MappingRemoteFixtures.JSON.readTree(envelope);
        assertThat(stored.path("schemaVersion").asInt()).isEqualTo(5);
        assertThat(stored.path("engineVersion").asString()).isEqualTo("llm-extraction/3.0");
        var template = stored.path("template");
        assertThat(template.path("hometown").path("value").asString()).isEqualTo("Xã Hư Cấu");
        assertThat(template.path("hometown").path("evidence").path("text").asString())
                .isEqualTo("Xã   Hư Cấu");
        var ref = template.path("references").get(0);
        assertThat(ref.path("email").asString()).isEqualTo("ref@example.invalid");
        assertThat(ref.path("evidence").path("email").path("page").asInt()).isEqualTo(2);
        assertThat(ref.path("span").path("text").asString()).isEqualTo(REF);
        var annotation = template.path("links").get(0).path("annotation");
        assertThat(annotation.path("extractionId").asLong()).isEqualTo(11);
        assertThat(annotation.path("page").asInt()).isEqualTo(2);
        assertThat(annotation.path("index").asInt()).isZero();
        assertThat(annotation.path("text").asString()).isEqualTo("Trang 2");

        var read = new CompletedMappings(null, MappingRemoteFixtures.JSON);
        var persisted = new CompletedMappings.Result(1, 5, result.quality(), envelope, 11, 13, 12);
        assertThat(read.publishable(persisted))
                .hasValue(new PublishableMapping(5, "llm-extraction/3.0", true, true));
        assertThat(MappingVersions.result(envelope, MappingRemoteFixtures.JSON)).isEqualTo(result);
    }

    @Test
    void engineTwoEnvelopeStaysSchemaFourWithoutTemplate() {
        var c = standard();
        var stripped = body(c);
        stripped.remove("template");
        var v2 =
                verifier.verify(
                        MappingRemoteFixtures.claimV2(MappingRemoteFixtures.definitionV2()),
                        c.input(),
                        c.hash(),
                        stripped,
                        MappingRemoteFixtures.provenance());
        var stored = MappingRemoteFixtures.JSON.readTree(MappingDigests.canonical(v2));
        assertThat(stored.path("schemaVersion").asInt()).isEqualTo(4);
        assertThat(stored.has("template")).isFalse();
    }

    // ---- (5) claim input links only for engine 3.0 ----

    @Test
    void onlyEngineThreeInputCarriesLinksAndRemoteEnginesAreTheThreeKnownOnes() {
        var c = standard();
        for (String engine :
                List.of(
                        LlmExtractionDefinition.ENGINE_VERSION,
                        LlmExtractionV2Definition.ENGINE_VERSION)) {
            var json = MappingDigests.canonical(MappingRemoteService.inputBody(engine, c.input()));
            assertThat(json).as(engine).doesNotContain("links", "uri", "mailto:");
        }
        var v3 =
                MappingRemoteFixtures.JSON.readTree(
                        MappingDigests.canonical(
                                MappingRemoteService.inputBody("llm-extraction/3.0", c.input())));
        assertThat(v3.path("pages").get(0).path("links")).isEmpty();
        assertThat(v3.path("pages").get(1).path("links")).hasSize(2);
        assertThat(v3.path("pages").get(1).path("links").get(1).path("index").asInt()).isEqualTo(1);
        assertThat(MappingVersions.REMOTE_ENGINES)
                .containsExactly("llm-extraction/1.0", "llm-extraction/2.0", "llm-extraction/3.0");
    }
}
