package com.cvcompass.backend;

import static org.assertj.core.api.Assertions.assertThat;

import com.cvcompass.backend.catalog.api.CatalogText;
import com.cvcompass.backend.search.config.SearchV2Properties;
import java.math.BigDecimal;
import java.net.URI;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.text.Collator;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.JsonNode;

@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
            "cv.candidate.publication.enabled=false",
            "cv.search.nightly-cron=-",
            "cv.search.v2.enabled=true",
            "cv.search.v2.suggestions-refresh-cron=-"
        })
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@ExtendWith(OutputCaptureExtension.class)
class SearchInputV2IntegrationTests extends CandidateSearchTestSupport {
    private static final IsolatedPostgresSchema DATABASE = new IsolatedPostgresSchema();
    @Autowired SearchV2Properties properties;

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) throws Exception {
        DATABASE.configure(registry);
    }

    @AfterAll
    static void cleanup() throws Exception {
        new org.springframework.test.context.TestContextManager(SearchInputV2IntegrationTests.class)
                .getTestContext()
                .markApplicationContextDirty(DirtiesContext.HierarchyMode.EXHAUSTIVE);
        DATABASE.close();
    }

    @BeforeEach
    void setup() throws Exception {
        login();
        jdbc.update("DELETE FROM \"SEARCH\".\"SUGGESTIONS\"");
        for (String[] code : new String[][] {{"FUNCTION", "IT"}, {"SENIORITY", "MANAGER"}}) {
            jdbc.update(
                    """
                    INSERT INTO "CATALOG"."TAXONOMY_CODES" ("KIND","CODE","LABEL_VI","TAXONOMY_VERSION")
                    VALUES (?,?,'Synthetic','cv-taxonomy/0') ON CONFLICT DO NOTHING
                    """,
                    code[0],
                    code[1]);
        }
    }

    @Test
    void parsesLongestPhrasesInOriginalOrderIncludingAliasesAndAmbiguity() throws Exception {
        long role = title(unique("S4 role"));
        long company = company(unique("S4 company"), null, "USER");
        suggestion("TITLE", role, "Giám đốc Kinh doanh", "Giám đốc Kinh doanh");
        suggestion("TITLE", title(unique("S4 short")), "Kinh doanh", "Kinh doanh");
        suggestion("COMPANY", company, "Masan", "Masan");
        suggestion("COMPANY", company, "Masan", "MSN");
        suggestion("PRODUCT", null, "Omachi", "Omachi");
        jdbc.update(
                """
                INSERT INTO "SEARCH"."SUGGESTIONS" ("KIND","CODE","LABEL","TEXT_FOLDED","CANDIDATE_COUNT","UPDATED_AT")
                VALUES ('DOMAIN','FMCG','Synthetic domain','synthetic domain',0,now())
                """);
        var chips = ok("parse", "  Giám đốc Kinh doanh - Masan - Omachi  ").path("chips");
        assertThat(types(chips)).containsExactly("TITLE", "COMPANY", "PRODUCT");
        assertThat(chips.get(0).path("id").asLong()).isEqualTo(role);
        assertThat(ok("parse", "Synthetic domain").path("chips").get(0).path("code").asString())
                .isEqualTo("FMCG");
        assertThat(ok("parse", "MSN").path("chips").get(0).path("id").asLong()).isEqualTo(company);
        suggestion("PRODUCT", null, "Masan", "Masan");
        var ambiguous = ok("parse", "Masan").path("chips").get(0);
        assertThat(ambiguous.path("type").asString()).isEqualTo("AMBIGUOUS");
        assertThat(ambiguous.path("options").size()).isEqualTo(2);
        assertThat(types(ok("parse", "từng làm tại Masan").path("chips")))
                .containsExactly("COMPANY");
        assertThat(types(ok("parse", "ở Masan | Omachi, Giám đốc Kinh doanh").path("chips")))
                .containsExactly("COMPANY", "PRODUCT", "TITLE");
        suggestion("COMPANY", company(unique("S4 second"), null, "USER"), "Another", "MSN");
        assertThat(ok("parse", "MSN").path("chips").get(0).path("options").size()).isEqualTo(2);
    }

    @Test
    void parsePreservesMeaningfulTokensPunctuationAndUnspacedHyphens() throws Exception {
        long finance = title(unique("S4 synthetic finance"));
        long director = title(unique("S4 synthetic director"));
        long auto = company(unique("Ô tô X synthetic"), null, "USER");
        long masan = company(unique("S4 synthetic Masan"), null, "USER");
        long cola = company(unique("S4 synthetic Coca-Cola"), null, "USER");
        suggestion("TITLE", finance, "Giám đốc Tài chính", "Giám đốc Tài chính");
        suggestion("TITLE", director, "Giám đốc", "Giám đốc");
        suggestion("COMPANY", auto, "Ô tô X synthetic", "Ô tô X");
        suggestion("COMPANY", masan, "Masan", "Masan");
        suggestion("PRODUCT", null, "Masan", "Masan");
        suggestion("PRODUCT", null, "Omachi", "Omachi");
        suggestion("COMPANY", cola, "Coca-Cola", "Coca-Cola");

        var chips = ok("parse", "Giám đốc Tài chính").path("chips");
        assertThat(types(chips)).containsExactly("TITLE");
        assertThat(chips.get(0).path("id").asLong()).isEqualTo(finance);
        chips = ok("parse", "Ô tô X").path("chips");
        assertThat(types(chips)).containsExactly("COMPANY");
        assertThat(chips.get(0).path("id").asLong()).isEqualTo(auto);
        chips = ok("parse", "Giám đốc tại Masan").path("chips");
        assertThat(types(chips)).containsExactly("TITLE", "COMPANY");
        assertThat(chips.get(0).path("id").asLong()).isEqualTo(director);
        assertThat(chips.get(1).path("id").asLong()).isEqualTo(masan);
        chips.forEach(c -> assertThat(c.path("text").asString()).doesNotContain("tại"));

        chips = ok("parse", "Masan. (Omachi)").path("chips");
        assertThat(types(chips)).containsExactly("AMBIGUOUS", "PRODUCT");
        assertThat(chips.get(0).path("text").asString()).isEqualTo("Masan.");
        chips = ok("parse", "Coca-Cola").path("chips");
        assertThat(types(chips)).containsExactly("COMPANY");
        assertThat(chips.get(0).path("id").asLong()).isEqualTo(cola);
        chips = ok("parse", "A - B").path("chips");
        assertThat(chips.size()).isEqualTo(2);
        assertThat(chips.get(0).path("text").asString()).isEqualTo("A");
        assertThat(chips.get(1).path("text").asString()).isEqualTo("B");
    }

    @Test
    void parseMatchesCatalogPunctuationAndSuggestsAfterRemovingEdgePunctuation() throws Exception {
        for (String label : List.of("C#", ".NET", "R & D")) {
            suggestion("TITLE", title(unique("S4 synthetic " + label)), label, label);
        }
        suggestion("TITLE", title(unique("S4 synthetic NET")), "NET", "NET");
        long auto = company(unique("Ô tô X delta synthetic"), null, "USER");
        suggestion("COMPANY", auto, "Ô tô X synthetic", "Ô tô X");
        suggestion("COMPANY", company(unique("S4 delta Masan"), null, "USER"), "Masan", "Masan");
        for (String label : List.of("C#", ".NET", "R & D")) {
            var chips = ok("parse", label).path("chips");
            assertThat(types(chips)).containsExactly("TITLE");
            assertThat(chips.get(0).path("label").asString()).isEqualTo(label);
        }
        var autoChips = ok("parse", "Ô tô X").path("chips");
        assertThat(types(autoChips)).containsExactly("COMPANY");
        assertThat(autoChips.get(0).path("id").asLong()).isEqualTo(auto);
        var typo = ok("parse", "Massan.").path("chips").get(0);
        assertThat(typo.path("type").asString()).isEqualTo("SUGGEST");
        assertThat(typo.path("text").asString()).isEqualTo("Massan.");
        assertThat(typo.path("candidates").get(0).path("label").asString()).isEqualTo("Masan");
    }

    @Test
    void parseUnmatchedRangesStopAtDroppedConnectorsAndPreserveOriginalText() throws Exception {
        var chips = ok("parse", "ZữQXv  KỳLạ tại Wqzx in [Rqzx!]").path("chips");
        assertThat(types(chips)).containsExactly("FREE_TEXT", "FREE_TEXT", "FREE_TEXT");
        assertThat(chips.get(0).path("text").asString()).isEqualTo("ZữQXv  KỳLạ");
        assertThat(chips.get(1).path("text").asString()).isEqualTo("Wqzx");
        assertThat(chips.get(2).path("text").asString()).isEqualTo("[Rqzx!]");
    }

    @Test
    void typoIsSuggestedAndUnmatchedTextKeepsItsOriginalSpelling(CapturedOutput output)
            throws Exception {
        suggestion("COMPANY", company(unique("S4 fuzzy"), null, "USER"), "Masan", "Masan");
        var typo = ok("parse", "massan").path("chips").get(0);
        assertThat(typo.path("type").asString()).isEqualTo("SUGGEST");
        assertThat(typo.path("candidates").get(0).path("label").asString()).isEqualTo("Masan");
        var unknown = ok("parse", "ZữQXv KỳLạ").path("chips").get(0);
        assertThat(unknown.path("type").asString()).isEqualTo("FREE_TEXT");
        assertThat(unknown.path("text").asString()).isEqualTo("ZữQXv KỳLạ");
        var mixed = ok("parse", "ZữQXv Masan KỳLạ").path("chips");
        assertThat(types(mixed)).containsExactly("FREE_TEXT", "COMPANY", "FREE_TEXT");
        var threshold = properties.getSuggestSimilarity();
        try {
            properties.setSuggestSimilarity(new BigDecimal("0.99"));
            assertThat(types(ok("parse", "massan").path("chips"))).containsExactly("FREE_TEXT");
        } finally {
            properties.setSuggestSimilarity(threshold);
        }
        assertThat(output.getAll()).doesNotContain("massan", "ZữQXv", "KỳLạ");
    }

    @Test
    void validatesTextAndBoundsPhrasesAndChips() throws Exception {
        for (Object text : List.of("", "   ", "a".repeat(301), 12, List.of("x"))) {
            var response = post("parse", json.writeValueAsString(Map.of("text", text)));
            assertThat(response.statusCode()).isEqualTo(400);
            assertThat(
                            json.readTree(response.body())
                                    .path("details")
                                    .get(0)
                                    .path("field")
                                    .asString())
                    .isEqualTo("text");
        }
        assertThat(post("parse", "{}").statusCode()).isEqualTo(400);
        int chips = properties.getMaxChips();
        int phrases = properties.getParseMaxPhrases();
        try {
            properties.setMaxChips(2);
            var response = ok("parse", "Qzx - Wzx | Yzx");
            assertThat(response.path("chips").size()).isEqualTo(2);
            assertThat(response.path("truncated").asBoolean()).isTrue();
            assertThat(ok("parse", "Qzx - Wzx").path("truncated").asBoolean()).isFalse();
            properties.setParseMaxPhrases(2);
            assertThat(post("parse", "{\"text\":\"one two\"}").statusCode()).isEqualTo(400);
        } finally {
            properties.setMaxChips(chips);
            properties.setParseMaxPhrases(phrases);
        }
    }

    @Test
    void optionsExposeActiveProvincesAliasesLanguagesAndDomains() throws Exception {
        long candidate = candidate("S4 languages", null, null, null, null, null, null, 0);
        jdbc.update(
                "UPDATE \"SEARCH\".\"CANDIDATE_INDEX\" SET \"LANGUAGE_CODES\"='{en,en,vi}' WHERE \"CANDIDATE_ID\"=?",
                candidate);
        var response = get("/api/candidates/search/v2/options");
        assertThat(response.statusCode()).isEqualTo(200);
        var body = json.readTree(response.body());
        assertThat(body.path("provinces").size()).isEqualTo(63);
        var collator = Collator.getInstance(Locale.forLanguageTag("vi"));
        List<String> current = new ArrayList<>();
        List<String> former = new ArrayList<>();
        boolean seenFormer = false;
        for (var p : body.path("provinces")) {
            boolean isFormer = "FORMER".equals(p.path("status").asString());
            seenFormer |= isFormer;
            // CURRENT entries come first; the code is the folded-name key.
            assertThat(isFormer || !seenFormer).isTrue();
            assertThat(p.path("code").asString())
                    .isEqualTo(CatalogText.fold(p.path("name").asString()));
            (isFormer ? former : current).add(p.path("name").asString());
            if (p.path("code").asString().equals("ha giang"))
                assertThat(p.path("currentName").asString()).isEqualTo("Tuyên Quang");
            if (p.path("code").asString().equals("ha noi"))
                assertThat(p.path("currentName").isNull()).isTrue();
        }
        assertThat(current).hasSize(34).isSortedAccordingTo(collator);
        assertThat(former).hasSize(29).isSortedAccordingTo(collator).contains("Bình Dương");
        List<String> aliases = new ArrayList<>();
        body.path("provinceAliases")
                .forEach(
                        a ->
                                aliases.add(
                                        a.path("alias").asString()
                                                + ":"
                                                + a.path("code").asString()));
        assertThat(aliases)
                .contains(
                        "TPHCM:ho chi minh",
                        "Thừa Thiên Huế:hue",
                        "Vũng Tàu:ba ria - vung tau",
                        "BRVT:ba ria - vung tau")
                .doesNotContain("Bình Dương:ho chi minh", "Vũng Tàu:ho chi minh");
        List<String> domains = new ArrayList<>();
        body.path("domains").forEach(d -> domains.add(d.path("code").asString()));
        assertThat(domains).contains("FMCG").doesNotContain("OTHER");
        List<String> languages = new ArrayList<>();
        body.path("languages").forEach(l -> languages.add(l.path("code").asString()));
        assertThat(languages).contains("en", "vi").doesNotHaveDuplicates();
        jdbc.update("UPDATE \"CATALOG\".\"PROVINCES\" SET \"ACTIVE\"=false WHERE \"CODE\"='79'");
        jdbc.update(
                "UPDATE \"CATALOG\".\"TAXONOMY_CODES\" SET \"ACTIVE\"=false WHERE \"KIND\"='DOMAIN' AND \"CODE\"='FMCG'");
        try {
            var active = json.readTree(get("/api/candidates/search/v2/options").body());
            assertThat(active.path("provinces").size()).isEqualTo(60);
            active.path("provinces")
                    .forEach(
                            p -> assertThat(p.path("code").asString()).isNotEqualTo("ho chi minh"));
            active.path("provinceAliases")
                    .forEach(
                            a -> assertThat(a.path("code").asString()).isNotEqualTo("ho chi minh"));
            active.path("domains")
                    .forEach(d -> assertThat(d.path("code").asString()).isNotEqualTo("FMCG"));
        } finally {
            jdbc.update("UPDATE \"CATALOG\".\"PROVINCES\" SET \"ACTIVE\"=true WHERE \"CODE\"='79'");
            jdbc.update(
                    "UPDATE \"CATALOG\".\"TAXONOMY_CODES\" SET \"ACTIVE\"=true WHERE \"KIND\"='DOMAIN' AND \"CODE\"='FMCG'");
        }
    }

    @Test
    void personMatchesNormalizedPhoneEmailAndNameWithoutReturningOtherPeople(CapturedOutput output)
            throws Exception {
        String name = unique("Nguyễn Minh Tổng Hợp");
        String email = unique("s4person").replace(" ", "") + "@example.invalid";
        String companyName = unique("S4 current company");
        String titleName = unique("S4 current title");
        long company = company(companyName, null, "USER");
        long title = title(titleName);
        long expected = personFixture(name, email, "0909123456", company, title);
        long other = personFixture(name + " Khác", "other-" + email, "0909123457", null, null);
        long numericName = personFixture("0909123456", null, null, null, null);
        for (String phone : List.of("0909.123.456", "+84 909 123 456", "(0909)-123-456")) {
            var response = ok("person", phone);
            assertThat(response.path("mode").asString()).isEqualTo("PHONE");
            assertThat(resultIds(response))
                    .containsExactly(expected)
                    .doesNotContain(other, numericName);
            var row = response.path("content").get(0);
            assertThat(row.path("fullName").asString()).isEqualTo(name);
            assertThat(row.path("bestTitle").asString()).isEqualTo(titleName);
            assertThat(row.path("bestCompany").asString()).isEqualTo(companyName);
        }
        for (String value : List.of(email, email.toUpperCase(Locale.ROOT))) {
            var response = ok("person", "  " + value + "  ");
            assertThat(response.path("mode").asString()).isEqualTo("EMAIL");
            assertThat(resultIds(response)).containsExactly(expected);
        }
        for (String value : List.of(name, CatalogText.fold(name))) {
            var response = ok("person", value);
            assertThat(response.path("mode").asString()).isEqualTo("NAME");
            assertThat(resultIds(response)).containsExactly(expected);
        }
        assertThat(resultIds(ok("person", email.substring(1)))).isEmpty();
        assertThat(resultIds(ok("person", name + " Không Khớp"))).isEmpty();
        assertThat(resultIds(person("0909123456", "NAME"))).containsExactly(numericName);
        assertThat(resultIds(person("0909.123.456", "PHONE"))).containsExactly(expected);
        assertThat(resultIds(person(email.toUpperCase(Locale.ROOT), "EMAIL")))
                .containsExactly(expected);
        assertThat(output.getAll())
                .doesNotContain(
                        name,
                        CatalogText.fold(name),
                        email,
                        email.toUpperCase(Locale.ROOT),
                        "0909.123.456",
                        "+84 909 123 456",
                        "0909123456");
    }

    @Test
    void personDoesNotMergeSharedIdentitiesAndLimitsResultsByDescendingCandidateId()
            throws Exception {
        String name = unique("S4 Shared Person");
        String email = unique("s4shared").replace(" ", "") + "@example.invalid";
        long first = personFixture(name, email, null, null, null);
        long second = personFixture(name, email, null, null, null);
        long third = personFixture(name, email, null, null, null);
        assertThat(resultIds(ok("person", email))).containsExactly(third, second, first);
        int maxLimit = properties.getMaxLimit();
        try {
            properties.setMaxLimit(2);
            var response = ok("person", name);
            assertThat(resultIds(response)).containsExactly(third, second);
            response.path("content")
                    .forEach(
                            row -> {
                                assertThat(row.path("bestTitle").isNull()).isTrue();
                                assertThat(row.path("bestCompany").isNull()).isTrue();
                                assertThat(row.has("score")).isFalse();
                            });
        } finally {
            properties.setMaxLimit(maxLimit);
        }
    }

    @Test
    void personValidatesTextModeAndConfiguredLengthWithoutLoggingValues(CapturedOutput output)
            throws Exception {
        for (String body :
                List.of(
                        "{}",
                        "[]",
                        "null",
                        "{\"text\":null}",
                        "{\"text\":123}",
                        "{\"text\":\"  \"}",
                        json.writeValueAsString(Map.of("text", "z".repeat(101))),
                        "{\"text\":\"invalid-s4-phone\",\"mode\":\"PHONE\"}")) {
            var response = post("person", body);
            assertThat(response.statusCode()).isEqualTo(400);
            assertThat(
                            json.readTree(response.body())
                                    .path("details")
                                    .get(0)
                                    .path("field")
                                    .asString())
                    .isEqualTo("text");
        }
        for (Object mode : List.of("phone", "INVALID-S4-MODE", 1, List.of("NAME"))) {
            var response =
                    post(
                            "person",
                            json.writeValueAsString(
                                    Map.of("text", "private-s4-input", "mode", mode)));
            assertThat(response.statusCode()).isEqualTo(400);
            assertThat(
                            json.readTree(response.body())
                                    .path("details")
                                    .get(0)
                                    .path("field")
                                    .asString())
                    .isEqualTo("mode");
        }
        int maxLength = properties.getPersonMaxLength();
        try {
            properties.setPersonMaxLength(5);
            assertThat(post("person", "{\"text\":\"123456\"}").statusCode()).isEqualTo(400);
            assertThat(post("person", "{\"text\":\"  abcde  \"}").statusCode()).isEqualTo(200);
        } finally {
            properties.setPersonMaxLength(maxLength);
        }
        assertThat(output.getAll())
                .doesNotContain(
                        "private-s4-input", "invalid-s4-phone", "INVALID-S4-MODE", "z".repeat(101));
    }

    @Test
    void anonymousRequestsAreRejected() throws Exception {
        for (String endpoint : List.of("parse", "person", "options")) {
            var builder =
                    HttpRequest.newBuilder(
                            URI.create(
                                    "http://localhost:"
                                            + port
                                            + "/api/candidates/search/v2/"
                                            + endpoint));
            if (!endpoint.equals("options"))
                builder.header("Content-Type", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofString("{\"text\":\"synthetic\"}"));
            assertThat(
                            client.send(builder.build(), HttpResponse.BodyHandlers.ofString())
                                    .statusCode())
                    .isIn(401, 403);
        }
    }

    private void suggestion(String kind, Long id, String label, String text) {
        jdbc.update(
                """
                INSERT INTO "SEARCH"."SUGGESTIONS" ("KIND","ENTRY_ID","LABEL","TEXT_FOLDED","CANDIDATE_COUNT","UPDATED_AT")
                VALUES (?,?,?,?,0,now())
                """,
                kind,
                id,
                label,
                CatalogText.fold(text));
    }

    private long personFixture(String name, String email, String phone, Long company, Long title) {
        long candidate = candidate("S4 person fixture", null, null, null, company, title, null, 0);
        jdbc.update(
                "UPDATE \"CANDIDATE\".\"PROFILES\" SET \"FULL_NAME\"=? WHERE \"CANDIDATE_ID\"=?",
                name,
                candidate);
        jdbc.update(
                """
                UPDATE "SEARCH"."CANDIDATE_INDEX"
                SET "NAME_FOLDED"=?,"EMAIL_NORMALIZED"=?,"PHONE_NORMALIZED"=? WHERE "CANDIDATE_ID"=?
                """,
                CatalogText.fold(name),
                email,
                phone,
                candidate);
        return candidate;
    }

    private JsonNode person(String text, String mode) throws Exception {
        var response = post("person", json.writeValueAsString(Map.of("text", text, "mode", mode)));
        assertThat(response.statusCode()).isEqualTo(200);
        return json.readTree(response.body());
    }

    private List<String> types(JsonNode chips) {
        var types = new ArrayList<String>();
        chips.forEach(c -> types.add(c.path("type").asString()));
        return types;
    }

    private JsonNode ok(String endpoint, String text) throws Exception {
        var response = post(endpoint, json.writeValueAsString(Map.of("text", text)));
        assertThat(response.statusCode()).isEqualTo(200);
        return json.readTree(response.body());
    }

    private HttpResponse<String> post(String endpoint, String body) throws Exception {
        return client.send(
                session.request(
                                URI.create(
                                        "http://localhost:"
                                                + port
                                                + "/api/candidates/search/v2/"
                                                + endpoint))
                        .header("Content-Type", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofString(body))
                        .build(),
                HttpResponse.BodyHandlers.ofString());
    }
}
