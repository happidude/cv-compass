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
}
