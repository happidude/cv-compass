package com.cvcompass.backend.candidate.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.cvcompass.backend.candidate.dto.History.FieldChange;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

class HistoryDiffTests {
    private final ObjectMapper json = new ObjectMapper();

    private JsonNode node(String text) {
        return json.readTree(text);
    }

    @Test
    void actionLabelsAreVietnameseAndUnknownCodesPassThrough() {
        assertThat(HistoryDiff.actionLabel("PUBLISH_MAPPING")).isEqualTo("Nhập từ CV");
        assertThat(HistoryDiff.actionLabel("SAVE_SKILL")).isEqualTo("Sửa kỹ năng");
        assertThat(HistoryDiff.actionLabel("CONFIRM_EXPERIENCE")).isEqualTo("Xác nhận kinh nghiệm");
        assertThat(HistoryDiff.actionLabel("SOMETHING_ELSE")).isEqualTo("SOMETHING_ELSE");
    }

    @Test
    void everyWrittenActionCodeHasALabel() {
        for (var code :
                java.util.List.of(
                        "PUBLISH_MAPPING",
                        "LINK_DOCUMENT",
                        "EDIT_BASIC",
                        "CONFIRM_BASIC",
                        "SAVE_EXPERIENCE",
                        "DELETE_EXPERIENCE",
                        "CONFIRM_EXPERIENCE",
                        "ACCEPT_PROPOSAL",
                        "REJECT_PROPOSAL",
                        "EDIT_PROPOSAL",
                        "SAVE_SALARY",
                        "DELETE_LINK",
                        "CONFIRM_PRODUCT"))
            assertThat(HistoryDiff.actionLabel(code)).isNotEqualTo(code);
        assertThat(HistoryDiff.actionLabel("EDIT_PROPOSAL")).isEqualTo("Sửa đề xuất");
    }

    @Test
    void longValuesAreCutOnCodePointsWithoutSplittingSurrogates() {
        var emoji = "\uD83D\uDE00".repeat(HistoryDiff.MAX_VALUE + 5);
        var changes =
                HistoryDiff.changes(
                        node("{\"basic\":{\"fullName\":\"A\"}}"),
                        node("{\"basic\":{\"fullName\":\"" + emoji + "\"}}"));
        var shown = changes.getFirst().after();
        assertThat(shown).endsWith("…");
        assertThat(shown.codePointCount(0, shown.length())).isEqualTo(HistoryDiff.MAX_VALUE + 1);
        assertThat(shown.chars().filter(c -> Character.isHighSurrogate((char) c)).count())
                .isEqualTo(shown.chars().filter(c -> Character.isLowSurrogate((char) c)).count());
    }

    @Test
    void basicFieldAndStateChangesAreListedByField() {
        var before =
                node(
                        "{\"basic\":{\"fullName\":\"A\",\"email\":\"a@x.test\"},\"basicState\":\"UNVERIFIED\"}");
        var after =
                node(
                        "{\"basic\":{\"fullName\":\"B\",\"email\":\"a@x.test\"},\"basicState\":\"EDITED\"}");
        var changes = HistoryDiff.changes(before, after);
        assertThat(changes)
                .containsExactly(
                        new FieldChange("basic", "fullName", "Họ tên", "A", "B"),
                        new FieldChange("basic", "state", "Trạng thái", "UNVERIFIED", "EDITED"));
    }

    @Test
    void itemsAreMatchedByIdAndAddedOrRemovedItemsListTheirFields() {
        var before =
                node(
                        "{\"extended\":{\"skills\":[{\"id\":1,\"state\":\"UNVERIFIED\",\"nameRaw\":\"Java\",\"documentId\":9}]}}");
        var after =
                node(
                        "{\"extended\":{\"skills\":[{\"id\":1,\"state\":\"CONFIRMED\",\"nameRaw\":\"Java\",\"documentId\":9},"
                                + "{\"id\":2,\"state\":\"EDITED\",\"nameRaw\":\"Go\"}]}}");
        var changes = HistoryDiff.changes(before, after);
        assertThat(changes)
                .containsExactly(
                        new FieldChange("skills", "state", "Trạng thái", "UNVERIFIED", "CONFIRMED"),
                        new FieldChange("skills", "state", "Trạng thái", null, "EDITED"),
                        new FieldChange("skills", "nameRaw", "Tên", null, "Go"));
    }

    @Test
    void experienceDataFieldsAreLiftedAndUnknownFieldsKeepTheirName() {
        var before =
                node(
                        "{\"experiences\":[{\"id\":\"e1\",\"state\":\"UNVERIFIED\",\"data\":{\"companyRaw\":\"X\",\"weird\":{\"a\":1}}}]}");
        var after =
                node(
                        "{\"experiences\":[{\"id\":\"e1\",\"state\":\"UNVERIFIED\",\"data\":{\"companyRaw\":\"Y\",\"weird\":{\"a\":2}}}]}");
        assertThat(HistoryDiff.changes(before, after))
                .containsExactly(
                        new FieldChange("experiences", "companyRaw", "Công ty", "X", "Y"),
                        new FieldChange("experiences", "weird", "weird", "{\"a\":1}", "{\"a\":2}"));
    }

    @Test
    void proposalSnapshotsUseTheProfileAndNullInputYieldsNothing() {
        var before = node("{\"profile\":{\"basic\":{\"phone\":\"1\"}},\"proposal\":{}}");
        var after = node("{\"profile\":{\"basic\":{\"phone\":\"2\"}},\"decision\":\"ACCEPT\"}");
        assertThat(HistoryDiff.changes(before, after))
                .containsExactly(new FieldChange("basic", "phone", "Điện thoại", "1", "2"));
        assertThat(HistoryDiff.changes(null, null)).isEmpty();
    }

    @Test
    void changesPerSectionAndValueLengthAreBounded() {
        var items = new StringBuilder("{\"extended\":{\"skills\":[");
        for (int i = 0; i < 300; i++)
            items.append(i > 0 ? "," : "")
                    .append("{\"id\":")
                    .append(i)
                    .append(",\"nameRaw\":\"n\"}");
        items.append("]}}");
        assertThat(HistoryDiff.changes(null, node(items.toString())))
                .hasSize(HistoryDiff.MAX_PER_SECTION);
        var longValue = "x".repeat(1000);
        var change =
                HistoryDiff.changes(
                        node("{\"basic\":{\"summary\":\"a\"}}"),
                        node("{\"basic\":{\"summary\":\"" + longValue + "\"}}"));
        assertThat(change.getFirst().after()).hasSize(HistoryDiff.MAX_VALUE + 1);
    }

    @Test
    void changeOrderIgnoresJsonKeyOrderAndFollowsAfterItemOrder() {
        var before =
                node(
                        "{\"basic\":{\"dateOfBirth\":\"1\",\"fullName\":\"A\"},"
                                + "\"experiences\":[{\"id\":1,\"data\":{\"title\":\"x\",\"company\":\"y\"}},"
                                + "{\"id\":2,\"data\":{\"title\":\"x\"}}]}");
        var after =
                node(
                        "{\"basic\":{\"fullName\":\"B\",\"dateOfBirth\":\"2\"},"
                                + "\"experiences\":[{\"id\":2,\"data\":{\"title\":\"z\"}},"
                                + "{\"id\":1,\"data\":{\"title\":\"w\",\"company\":\"v\"}}]}");
        var swappedAfter =
                node(
                        "{\"experiences\":[{\"id\":2,\"data\":{\"title\":\"z\"}},"
                                + "{\"id\":1,\"data\":{\"company\":\"v\",\"title\":\"w\"}}],"
                                + "\"basic\":{\"dateOfBirth\":\"2\",\"fullName\":\"B\"}}");
        var changes = HistoryDiff.changes(before, after);
        assertThat(HistoryDiff.changes(before, swappedAfter)).isEqualTo(changes);
        assertThat(changes)
                .extracting(c -> c.section() + "." + c.field() + "=" + c.after())
                .containsExactly(
                        "basic.fullName=B",
                        "basic.dateOfBirth=2",
                        "experiences.title=z",
                        "experiences.company=v",
                        "experiences.title=w");
    }

    @Test
    void objectValuesRenderTheSameTextRegardlessOfKeyOrder() {
        var empty = node("{\"basic\":{}}");
        var one = node("{\"basic\":{\"x\":{\"b\":1,\"a\":[{\"d\":2,\"c\":3}]}}}");
        var two = node("{\"basic\":{\"x\":{\"a\":[{\"c\":3,\"d\":2}],\"b\":1}}}");
        assertThat(HistoryDiff.changes(empty, one).getFirst().after())
                .isEqualTo(HistoryDiff.changes(empty, two).getFirst().after())
                .isEqualTo("{\"a\":[{\"c\":3,\"d\":2}],\"b\":1}");
    }

    @Test
    void changesPastTheDisplayLimitStillCount() {
        var same = "x".repeat(HistoryDiff.MAX_VALUE);
        var before = node("{\"basic\":{\"summary\":\"" + same + "a\"}}");
        var after = node("{\"basic\":{\"summary\":\"" + same + "b\"}}");
        assertThat(HistoryDiff.changes(before, after)).hasSize(1);
        assertThat(HistoryDiff.changes(before, before)).isEmpty();
    }

    @Test
    void objectFieldWithLongPrefixChangingOnlyLastKeyIsOneChange() {
        var evidence = "e".repeat(HistoryDiff.MAX_VALUE);
        var before =
                node(
                        "{\"experiences\":[{\"id\":\"1\",\"data\":{\"company\":{\"evidence\":[\""
                                + evidence
                                + "\"],\"raw\":\"A\"}}}]}");
        var after =
                node(
                        "{\"experiences\":[{\"id\":\"1\",\"data\":{\"company\":{\"evidence\":[\""
                                + evidence
                                + "\"],\"raw\":\"B\"}}}]}");
        assertThat(HistoryDiff.changes(before, after)).hasSize(1);
    }
}
