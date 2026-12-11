package com.cvcompass.backend.candidate.mapping;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class RelationCodesTests {
    private static final Map<String, List<String>> SAMPLES =
            Map.of(
                    "DIRECT_MANAGER",
                            List.of(
                                    "Quản lý trực tiếp",
                                    "Sếp trực tiếp",
                                    "Cấp trên trực tiếp",
                                    "Direct Manager",
                                    "Line manager",
                                    "direct supervisor",
                                    "Reporting Manager"),
                    "MANAGER",
                            List.of(
                                    "Quản lý",
                                    "Cấp trên",
                                    "Sếp",
                                    "Manager",
                                    "Supervisor",
                                    "Boss",
                                    "Former manager"),
                    "SUBORDINATE",
                            List.of(
                                    "Cấp dưới",
                                    "Nhân viên cấp dưới",
                                    "Subordinate",
                                    "Direct report"),
                    "COLLEAGUE",
                            List.of(
                                    "Đồng nghiệp",
                                    "Colleague",
                                    "Co-worker",
                                    "Coworker",
                                    "Peer",
                                    "Teammate"),
                    "CLIENT", List.of("Khách hàng", "Client", "Customer"),
                    "PARTNER", List.of("Đối tác", "Partner"),
                    "TEACHER",
                            List.of(
                                    "Giảng viên",
                                    "Giáo viên",
                                    "Thầy giáo",
                                    "Cô giáo",
                                    "Giảng viên hướng dẫn",
                                    "Teacher",
                                    "Lecturer",
                                    "Professor",
                                    "Academic advisor"),
                    "FRIEND", List.of("Bạn bè", "Bạn", "Friend"));

    @Test
    void everyTableRowMapsToItsCode() {
        SAMPLES.forEach(
                (code, raws) ->
                        raws.forEach(
                                raw ->
                                        assertThat(RelationCodes.code(raw))
                                                .as(raw)
                                                .isEqualTo(code)));
    }

    @Test
    void matchingIgnoresCaseDiacriticsAndSurroundingWords() {
        assertThat(RelationCodes.code("  QUAN LY TRUC TIEP  ")).isEqualTo("DIRECT_MANAGER");
        assertThat(RelationCodes.code("Là quản lý trực tiếp của tôi tại Công ty Giả Lập"))
                .isEqualTo("DIRECT_MANAGER");
        assertThat(RelationCodes.code("My former manager")).isEqualTo("MANAGER");
        assertThat(RelationCodes.code("Nhân viên cấp dưới cũ")).isEqualTo("SUBORDINATE");
    }

    @Test
    void longerPhraseWinsOverNestedShorterOnes() {
        assertThat(RelationCodes.code("Giảng viên hướng dẫn")).isEqualTo("TEACHER");
        assertThat(RelationCodes.code("Quản lý trực tiếp")).isEqualTo("DIRECT_MANAGER");
        assertThat(RelationCodes.code("Sếp trực tiếp")).isEqualTo("DIRECT_MANAGER");
    }

    @Test
    void wholeWordsOnlyNoSubstringMatches() {
        assertThat(RelationCodes.code("Bandwidth consultant")).isEqualTo("OTHER");
        assertThat(RelationCodes.code("Sepcial advisor")).isEqualTo("OTHER");
        assertThat(RelationCodes.code("Clientele")).isEqualTo("OTHER");
    }

    @Test
    void blankIsNullUnmatchedAndAmbiguousAreOther() {
        assertThat(RelationCodes.code(null)).isNull();
        assertThat(RelationCodes.code("")).isNull();
        assertThat(RelationCodes.code("  \t")).isNull();
        assertThat(RelationCodes.code("Người quen cũ")).isEqualTo("OTHER");
        assertThat(RelationCodes.code("Đồng nghiệp và khách hàng")).isEqualTo("OTHER");
        assertThat(RelationCodes.code("Manager and friend")).isEqualTo("OTHER");
    }

    @Test
    void sameCodeMatchedTwiceStaysThatCode() {
        assertThat(RelationCodes.code("Đồng nghiệp, colleague")).isEqualTo("COLLEAGUE");
    }
}
