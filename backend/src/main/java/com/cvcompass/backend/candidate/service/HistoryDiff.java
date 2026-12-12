package com.cvcompass.backend.candidate.service;

import com.cvcompass.backend.candidate.dto.History.FieldChange;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import tools.jackson.databind.JsonNode;

/** Pure before/after snapshot comparison for history display; never logs or throws on odd input. */
public final class HistoryDiff {
    static final int MAX_PER_SECTION = 200;
    static final int MAX_VALUE = 300;

    private static final Set<String> SKIP =
            Set.of(
                    "id",
                    "version",
                    "documentId",
                    "resultId",
                    "evidence",
                    "sources",
                    "origin",
                    "documentSource",
                    "autoApproved",
                    "data");
    private static final List<String> EXTENDED =
            List.of("products", "skills", "educations", "languages", "certificates");
    private static final List<String> TEMPLATE = List.of("references", "achievements", "links");

    private static final Map<String, String> ACTIONS =
            Map.ofEntries(
                    Map.entry("PUBLISH_MAPPING", "Nhập từ CV"),
                    Map.entry("LINK_DOCUMENT", "Liên kết tài liệu"),
                    Map.entry("EDIT_BASIC", "Sửa thông tin cá nhân"),
                    Map.entry("CONFIRM_BASIC", "Xác nhận thông tin cá nhân"),
                    Map.entry("SAVE_EXPERIENCE", "Sửa kinh nghiệm"),
                    Map.entry("DELETE_EXPERIENCE", "Xóa kinh nghiệm"),
                    Map.entry("CONFIRM_EXPERIENCE", "Xác nhận kinh nghiệm"),
                    Map.entry("ACCEPT_PROPOSAL", "Chấp nhận đề xuất"),
                    Map.entry("REJECT_PROPOSAL", "Từ chối đề xuất"),
                    Map.entry("EDIT_PROPOSAL", "Sửa đề xuất"));
    private static final Map<String, String> VERBS =
            Map.of(
                    "SAVE", "Sửa",
                    "DELETE", "Xóa",
                    "CONFIRM", "Xác nhận");
    private static final Map<String, String> SECTION_NOUNS =
            Map.ofEntries(
                    Map.entry("PRODUCT", "sản phẩm"),
                    Map.entry("SKILL", "kỹ năng"),
                    Map.entry("EDUCATION", "học vấn"),
                    Map.entry("LANGUAGE", "ngoại ngữ"),
                    Map.entry("CERTIFICATE", "chứng chỉ"),
                    Map.entry("REFERENCE", "người tham chiếu"),
                    Map.entry("ACHIEVEMENT", "thành tích"),
                    Map.entry("SALARY", "mức lương"),
                    Map.entry("LINK", "liên kết"));
    private static final Map<String, String> FIELD_LABELS =
            Map.ofEntries(
                    Map.entry("state", "Trạng thái"),
                    Map.entry("fullName", "Họ tên"),
                    Map.entry("email", "Email"),
                    Map.entry("phone", "Điện thoại"),
                    Map.entry("location", "Nơi ở"),
                    Map.entry("summary", "Giới thiệu"),
                    Map.entry("hometown", "Quê quán"),
                    Map.entry("hometownProvince", "Tỉnh quê quán"),
                    Map.entry("locationProvince", "Tỉnh nơi ở"),
                    Map.entry("companyRaw", "Công ty"),
                    Map.entry("company", "Công ty"),
                    Map.entry("titleRaw", "Chức danh"),
                    Map.entry("title", "Chức danh"),
                    Map.entry("startDate", "Bắt đầu"),
                    Map.entry("endDate", "Kết thúc"),
                    Map.entry("descriptionRaw", "Mô tả"),
                    Map.entry("nameRaw", "Tên"),
                    Map.entry("clientRaw", "Khách hàng"),
                    Map.entry("domainCode", "Lĩnh vực"),
                    Map.entry("schoolRaw", "Trường"),
                    Map.entry("degreeRaw", "Bằng cấp"),
                    Map.entry("degreeLevel", "Trình độ"),
                    Map.entry("majorRaw", "Chuyên ngành"),
                    Map.entry("languageRaw", "Ngoại ngữ"),
                    Map.entry("levelRaw", "Mức độ"),
                    Map.entry("issuerRaw", "Nơi cấp"),
                    Map.entry("year", "Năm"),
                    Map.entry("relationRaw", "Quan hệ"),
                    Map.entry("kind", "Loại"),
                    Map.entry("organizationRaw", "Tổ chức"),
                    Map.entry("raw", "Nguyên văn"),
                    Map.entry("minAmount", "Mức thấp nhất"),
                    Map.entry("maxAmount", "Mức cao nhất"),
                    Map.entry("currency", "Tiền tệ"),
                    Map.entry("period", "Kỳ lương"),
                    Map.entry("taxBasis", "Gross/Net"),
                    Map.entry("negotiable", "Thương lượng"),
                    Map.entry("urlRaw", "Đường dẫn"),
                    Map.entry("urlNormalized", "Đường dẫn chuẩn hóa"),
                    Map.entry("experienceId", "Kinh nghiệm liên quan"),
                    Map.entry("referencesOnRequest", "Cung cấp người tham chiếu khi được yêu cầu"));

    private HistoryDiff() {}

    /** Vietnamese label from the action code and, for per-section actions, the section noun. */
    public static String actionLabel(String action) {
        if (action == null) return "";
        var known = ACTIONS.get(action);
        if (known != null) return known;
        int cut = action.indexOf('_');
        if (cut > 0) {
            var verb = VERBS.get(action.substring(0, cut));
            var noun = SECTION_NOUNS.get(action.substring(cut + 1));
            if (verb != null && noun != null) return verb + " " + noun;
        }
        return action;
    }

    public static List<FieldChange> changes(JsonNode before, JsonNode after) {
        var out = new ArrayList<FieldChange>();
        var b = profile(before);
        var a = profile(after);
        basic(out, b, a);
        items(out, "experiences", b.path("experiences"), a.path("experiences"));
        for (var name : EXTENDED)
            items(out, name, b.path("extended").path(name), a.path("extended").path(name));
        for (var name : TEMPLATE)
            items(out, name, b.path("template").path(name), a.path("template").path(name));
        items(out, "salaries", salaries(b), salaries(a));
        flag(out, b, a);
        return out;
    }

    private static JsonNode profile(JsonNode snapshot) {
        if (snapshot == null) return tools.jackson.databind.node.MissingNode.getInstance();
        return snapshot.path("profile").isObject() ? snapshot.path("profile") : snapshot;
    }

    private static JsonNode salaries(JsonNode profile) {
        var salaries = profile.path("template").path("salaries");
        var list = tools.jackson.databind.node.JsonNodeFactory.instance.arrayNode();
        for (var key : List.of("current", "expected"))
            if (salaries.path(key).isObject()) list.add(salaries.path(key));
        return list;
    }

    private static void basic(List<FieldChange> out, JsonNode before, JsonNode after) {
        var section = new ArrayList<FieldChange>();
        compare(section, "basic", before.path("basic"), after.path("basic"));
        out.addAll(cap(section));
        if (!text(before.path("basicState")).equals(text(after.path("basicState"))))
            out.add(change("basic", "state", before.path("basicState"), after.path("basicState")));
    }

    private static void flag(List<FieldChange> out, JsonNode before, JsonNode after) {
        var b = before.path("template").path("referencesOnRequest");
        var a = after.path("template").path("referencesOnRequest");
        if (!b.isMissingNode() && !a.isMissingNode() && !text(b).equals(text(a)))
            out.add(change("references", "referencesOnRequest", b, a));
    }

    private static void items(
            List<FieldChange> out, String section, JsonNode before, JsonNode after) {
        var oldItems = byId(before);
        var newItems = byId(after);
        var ids = new LinkedHashSet<String>(oldItems.keySet());
        ids.addAll(newItems.keySet());
        var found = new ArrayList<FieldChange>();
        for (var id : ids)
            compare(found, section, flatten(oldItems.get(id)), flatten(newItems.get(id)));
        out.addAll(cap(found));
    }

    private static List<FieldChange> cap(List<FieldChange> found) {
        return found.size() > MAX_PER_SECTION ? found.subList(0, MAX_PER_SECTION) : found;
    }

    private static Map<String, JsonNode> byId(JsonNode list) {
        var map = new LinkedHashMap<String, JsonNode>();
        if (list != null && list.isArray()) {
            int index = 0;
            for (var item : list) {
                var id = item.path("id");
                map.put(id.isMissingNode() || id.isNull() ? "#" + index : id.asString(), item);
                index++;
            }
        }
        return map;
    }

    /** Item fields without ids/provenance; Experience.data fields are lifted next to state. */
    private static JsonNode flatten(JsonNode item) {
        if (item == null) return null;
        var flat = tools.jackson.databind.node.JsonNodeFactory.instance.objectNode();
        if (item.has("state")) flat.set("state", item.get("state"));
        var data = item.path("data");
        if (data.isObject()) data.properties().forEach(e -> flat.set(e.getKey(), e.getValue()));
        item.properties().stream()
                .filter(e -> !SKIP.contains(e.getKey()) && !"state".equals(e.getKey()))
                .forEach(e -> flat.set(e.getKey(), e.getValue()));
        return flat;
    }

    private static void compare(
            List<FieldChange> out, String section, JsonNode before, JsonNode after) {
        var names = new LinkedHashSet<String>();
        if (before != null && before.isObject()) before.propertyNames().forEach(names::add);
        if (after != null && after.isObject()) after.propertyNames().forEach(names::add);
        for (var name : names) {
            if (SKIP.contains(name) && !"state".equals(name)) continue;
            var b = before == null ? missing() : before.path(name);
            var a = after == null ? missing() : after.path(name);
            if (!text(b).equals(text(a))) out.add(change(section, name, b, a));
        }
    }

    private static JsonNode missing() {
        return tools.jackson.databind.node.MissingNode.getInstance();
    }

    private static FieldChange change(
            String section, String field, JsonNode before, JsonNode after) {
        return new FieldChange(
                section,
                field,
                FIELD_LABELS.getOrDefault(field, field),
                display(before),
                display(after));
    }

    private static String text(JsonNode node) {
        var shown = display(node);
        return shown == null ? "" : shown;
    }

    private static String display(JsonNode node) {
        if (node == null || node.isMissingNode() || node.isNull()) return null;
        var shown = node.isString() ? node.asString() : node.toString();
        return shown.codePointCount(0, shown.length()) > MAX_VALUE
                ? shown.substring(0, shown.offsetByCodePoints(0, MAX_VALUE)) + "…"
                : shown;
    }
}
