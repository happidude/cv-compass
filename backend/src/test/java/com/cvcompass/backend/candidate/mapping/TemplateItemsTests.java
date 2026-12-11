package com.cvcompass.backend.candidate.mapping;

import static org.assertj.core.api.Assertions.assertThat;

import com.cvcompass.backend.candidate.service.ExtendedPublication;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

class TemplateItemsTests {
    private final ObjectMapper json = new ObjectMapper();

    @Test
    void missingExtendedAndPersonalInfoCountAsEmptyObjects() {
        var template =
                json.readTree(
                        """
                        {"objective":{"value":"Muc tieu","evidence":[{"page":1,"start":0,"end":3,"text":"Muc"}]},
                         "links":[{"url":"github.com/x","source":"TEXT","evidence":{"page":1}}],
                         "references":[],"achievements":[]}
                        """);
        var body = json.readTree("{\"schemaVersion\":5}");
        var personal = TemplateItems.withPersonal(body, template);
        assertThat(personal.path("personalInfo").path("objective").path("raw").asString())
                .isEqualTo("Muc tieu");
        var extended = ExtendedPublication.withTemplate(null, template);
        assertThat(extended.path("links")).hasSize(1);
        assertThat(ExtendedPublication.hasItems(extended)).isTrue();
        assertThat(ExtendedPublication.withTemplate(json.readTree("[]"), template).path("links"))
                .hasSize(1);
    }
}
