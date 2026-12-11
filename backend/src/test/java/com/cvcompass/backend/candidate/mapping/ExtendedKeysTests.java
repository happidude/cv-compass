package com.cvcompass.backend.candidate.mapping;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class ExtendedKeysTests {
    @Test
    void namedReferenceKeyIgnoresContact() {
        assertThat(ExtendedKeys.reference("an", "", "acme", "a@x.test", "0901"))
                .isEqualTo("an||acme")
                .isEqualTo(ExtendedKeys.reference("an", null, "acme", null, null));
    }

    @Test
    void contactOnlyReferencesAreDistinguishedByEmailAndPhone() {
        var a = ExtendedKeys.reference(null, null, null, " A@X.test ", null);
        assertThat(a).isEqualTo(ExtendedKeys.reference("", "", "", "a@x.test", ""));
        assertThat(a).isNotEqualTo(ExtendedKeys.reference(null, null, null, "b@x.test", null));
        assertThat(ExtendedKeys.reference(null, null, null, null, "+84 90-123 4567"))
                .isEqualTo(ExtendedKeys.reference(null, null, null, null, "+84901234567"))
                .isNotEqualTo(ExtendedKeys.reference(null, null, null, null, "84901234567"));
        assertThat(a).startsWith("contact|").isNotEqualTo("||");
    }

    @Test
    void emptyReferenceKeepsLegacyKey() {
        assertThat(ExtendedKeys.reference(null, null, null, null, null)).isEqualTo("||");
    }
}
