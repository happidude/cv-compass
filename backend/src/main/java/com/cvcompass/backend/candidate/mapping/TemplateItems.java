package com.cvcompass.backend.candidate.mapping;

import java.util.ArrayList;
import java.util.List;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * Pure reshaping of the envelope-5 {@code template} block into the shapes the existing publication
 * code consumes: extended-style item arrays, personal-field entries and publication issues.
 */
public final class TemplateItems {
    private static final ObjectMapper JSON = new ObjectMapper();

    private TemplateItems() {}

    /** {@code references}, {@code achievements}, {@code salaries} and {@code links} item arrays. */
    public static ObjectNode sections(JsonNode template) {
        var out = JSON.createObjectNode();
        var references = out.putArray("references");
        for (var row : template.path("references")) {
            var item = row.deepCopy();
            if (item instanceof ObjectNode object && object.path("evidence").isObject())
                ((ObjectNode) object.path("evidence")).set("span", row.path("span"));
            references.add(item);
        }
        var achievements = out.putArray("achievements");
        template.path("achievements").forEach(achievements::add);
        var salaries = out.putArray("salaries");
        for (var kind : List.of("current", "expected")) {
            var value = template.path("salary").path(kind);
            if (!value.isObject()) continue;
            var item = salaries.addObject();
            item.put("kind", kind.toUpperCase(java.util.Locale.ROOT));
            item.set("raw", value.path("value"));
            item.putObject("evidence").set("raw", value.path("evidence"));
        }
        var links = out.putArray("links");
        for (var row : template.path("links")) {
            var item = links.addObject();
            item.set("url", row.path("url"));
            item.set("source", row.path("source"));
            var proof = item.putObject("evidence");
            if (row.path("annotation").isObject()) {
                var anchor = (ObjectNode) row.path("annotation").deepCopy();
                var annotation = proof.putObject("url");
                annotation.set("extractionId", anchor.path("extractionId"));
                annotation.set("page", anchor.path("page"));
                annotation.put("source", "ANNOTATION");
                annotation.set("index", anchor.path("index"));
                annotation.set("text", anchor.path("text"));
            } else proof.set("url", row.path("evidence"));
        }
        return out;
    }

    /** Personal-field entries (same shape as envelope-3 ones) for objective and hometown. */
    public static ObjectNode personal(JsonNode template) {
        var out = JSON.createObjectNode();
        var objective = template.path("objective");
        if (objective.path("value").isString())
            field(out, "objective", objective.path("value").asString(), objective.path("evidence"));
        var hometown = template.path("hometown");
        if (hometown.path("value").isString())
            field(
                    out,
                    "hometown",
                    hometown.path("value").asString(),
                    JSON.createArrayNode().add(hometown.path("evidence")));
        if (referencesOnRequest(template))
            field(
                    out,
                    "referencesOnRequest",
                    "true",
                    JSON.createArrayNode().add(template.path("referencesOnRequest")));
        return out;
    }

    /** The body with objective/hometown/referencesOnRequest added; a missing block counts as empty. */
    public static JsonNode withPersonal(JsonNode body, JsonNode template) {
        var copy = (ObjectNode) body.deepCopy();
        if (!copy.path("personalInfo").isObject()) copy.putObject("personalInfo");
        ((ObjectNode) copy.path("personalInfo")).setAll(personal(template));
        return copy;
    }

    public static boolean referencesOnRequest(JsonNode template) {
        return template != null && template.path("referencesOnRequest").isObject();
    }

    /** Issue nodes for values that were dropped or only partly normalized; codes and fields only. */
    public static List<ObjectNode> issues(JsonNode template) {
        var out = new ArrayList<ObjectNode>();
        for (var kind : List.of("current", "expected")) {
            var raw = template.path("salary").path(kind).path("value");
            if (raw.isString() && !SalaryParser.parse(raw.asString()).complete())
                out.add(issue("SALARY_UNPARSED", "salary"));
        }
        for (var row : template.path("links"))
            if (!row.path("url").isString()
                    || UrlNormalizer.normalize(row.path("url").asString()).isEmpty())
                out.add(issue("LINK_INVALID", "links"));
        return out;
    }

    private static void field(ObjectNode out, String name, String value, JsonNode evidence) {
        var field = out.putObject(name);
        field.put("enabled", true).put("state", "PROPOSED").put("raw", value);
        field.put("normalized", value);
        field.set("evidence", evidence);
        field.putArray("issues");
        field.putArray("alternatives");
    }

    private static ObjectNode issue(String code, String field) {
        var issue = JSON.createObjectNode().put("code", code).put("field", field);
        issue.putArray("evidence");
        return issue;
    }
}
