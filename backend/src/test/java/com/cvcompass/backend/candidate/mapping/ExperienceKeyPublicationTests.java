package com.cvcompass.backend.candidate.mapping;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

class ExperienceKeyPublicationTests {
    private final ObjectMapper json = new ObjectMapper();

    private ObjectNode experience() {
        return (ObjectNode)
                json.readTree(
                        """
                {"company":{"raw":"  Công ty Đỏ  "},"title":{"raw":"Kỹ sư"},
                 "period":{"state":"PROPOSED","start":{"year":2020,"precision":"YEAR"},
                 "end":{"year":2021,"month":2,"precision":"MONTH"},"ongoingAsStated":false}}
                """);
    }

    @Test
    void foldsRawValuesAndUsesMappedDatesAndPrecisions() {
        var first = experience();
        var second = experience();
        ((ObjectNode) second.path("company"))
                .put("raw", "CONG  TY DO")
                .put("normalized", "ignored");
        ((ObjectNode) second.path("title")).put("raw", "Ky su");
        second.put("descriptionRaw", "ignored description");
        assertThat(ExperienceKey.of(first)).isEqualTo(ExperienceKey.of(second));
        assertThat(ExperienceKey.of(first))
                .isEqualTo(
                        ExperienceKey.of(
                                first,
                                LocalDate.of(2020, 1, 1),
                                "YEAR",
                                LocalDate.of(2021, 2, 1),
                                "MONTH",
                                false));
    }

    @Test
    void distinguishesPrecisionEndpointsAndOngoingAndUsesPersistedColumns() {
        var first = experience();
        var different = experience();
        ((ObjectNode) different.path("period").path("start"))
                .put("month", 1)
                .put("precision", "MONTH");
        assertThat(ExperienceKey.of(first)).isNotEqualTo(ExperienceKey.of(different));
        assertThat(ExperienceKey.of(first))
                .isNotEqualTo(
                        ExperienceKey.of(
                                first,
                                LocalDate.of(2020, 1, 1),
                                "YEAR",
                                LocalDate.of(2021, 2, 1),
                                "MONTH",
                                true));
        assertThat(ExperienceKey.of(first))
                .isNotEqualTo(
                        ExperienceKey.of(
                                first, null, null, LocalDate.of(2021, 2, 1), "MONTH", false));
        ((ObjectNode) different.path("period")).put("state", "NOT_FOUND");
        assertThat(ExperienceKey.of(different).start()).isNull();
        assertThat(ExperienceKey.of(different).end()).isNull();
    }
}
