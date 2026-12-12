package com.cvcompass.backend.candidate.dto;

import static org.assertj.core.api.Assertions.assertThat;

import com.cvcompass.backend.candidate.dto.ExtendedItem.Source;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class ExtendedItemAutoApprovedTests {
    private static ExtendedItem item(
            String state, String origin, Long document, Source... sources) {
        return new ExtendedItem(1, state, origin, document, null, null, Map.of(), List.of(sources));
    }

    @Test
    void everyLinkedDocumentMustBeAnUntouchedImport() {
        var imports = Map.of(1L, "IMPORT", 2L, "IMPORT", 3L, "UPLOAD");
        var s1 = new Source(1, 1L, "UNVERIFIED", "MAPPING");
        var s2 = new Source(2, 2L, "UNVERIFIED", "MAPPING");
        var s3 = new Source(3, 3L, "UNVERIFIED", "MAPPING");
        assertThat(
                        item("UNVERIFIED", "MAPPING", 2L, s1, s2)
                                .withDocumentSources(imports)
                                .autoApproved())
                .isTrue();
        assertThat(
                        item("UNVERIFIED", "MAPPING", 3L, s1, s3)
                                .withDocumentSources(imports)
                                .autoApproved())
                .isFalse();
        assertThat(item("UNVERIFIED", "MAPPING", 1L).withDocumentSources(imports).autoApproved())
                .isTrue();
        assertThat(item("EDITED", "USER", 1L, s1).withDocumentSources(imports).autoApproved())
                .isFalse();
        assertThat(item("UNVERIFIED", "USER", 1L, s1).withDocumentSources(imports).autoApproved())
                .isFalse();
        assertThat(item("UNVERIFIED", "MAPPING", null).withDocumentSources(imports).autoApproved())
                .isFalse();
    }
}
