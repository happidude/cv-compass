package com.cvcompass.backend.search.dto;

import com.cvcompass.backend.search.exception.SearchFailure;
import java.util.ArrayList;
import java.util.List;
import tools.jackson.databind.JsonNode;

public record CandidateSearchV2Request(
        Position position, Filters filters, Integer limit, String cursor) {
    public CandidateSearchV2Request(Position position, Filters filters, Integer limit) {
        this(position, filters, limit, null);
    }

    public record Titles(List<Long> ids, boolean equivalent) {}

    public record Companies(List<Long> ids, boolean includeGroup) {}

    public record Products(List<String> text, List<String> domains) {}

    public record Position(
            Titles titles, Companies companies, Products products, List<String> freeText) {
        public int chips() {
            return titles.ids().size()
                    + companies.ids().size()
                    + products.text().size()
                    + products.domains().size()
                    + freeText.size();
        }

        public boolean anchored() {
            return !titles.ids().isEmpty() || !companies.ids().isEmpty() || !freeText.isEmpty();
        }
    }

    public record BirthYear(Integer from, Integer to) {}

    public record Filters(
            List<String> provinces, BirthYear birthYear, String gender, List<String> languages) {
        public boolean present() {
            return !provinces.isEmpty()
                    || birthYear != null
                    || gender != null
                    || !languages.isEmpty();
        }
    }

    public static CandidateSearchV2Request from(JsonNode body) {
        object(body, "", "position", "filters", "limit", "cursor");
        var p = body.path("position");
        object(p, "position", "titles", "companies", "products", "freeText");
        var t = p.path("titles");
        object(t, "position.titles", "ids", "equivalent");
        var c = p.path("companies");
        object(c, "position.companies", "ids", "includeGroup");
        var r = p.path("products");
        object(r, "position.products", "text", "domains");
        var f = body.path("filters");
        object(f, "filters", "provinces", "birthYear", "gender", "languages");
        var y = f.path("birthYear");
        object(y, "filters.birthYear", "from", "to");
        return new CandidateSearchV2Request(
                new Position(
                        new Titles(
                                ids(t.path("ids"), "position.titles.ids"),
                                bool(t, "equivalent", "position.titles.equivalent")),
                        new Companies(
                                ids(c.path("ids"), "position.companies.ids"),
                                bool(c, "includeGroup", "position.companies.includeGroup")),
                        new Products(
                                strings(r.path("text"), "position.products.text", true),
                                strings(r.path("domains"), "position.products.domains", false)),
                        strings(p.path("freeText"), "position.freeText", true)),
                new Filters(
                        strings(f.path("provinces"), "filters.provinces", false),
                        absent(y)
                                ? null
                                : new BirthYear(
                                        integer(y.path("from"), "filters.birthYear.from"),
                                        integer(y.path("to"), "filters.birthYear.to")),
                        string(f.path("gender"), "filters.gender"),
                        strings(f.path("languages"), "filters.languages", false)),
                integer(body.path("limit"), "limit"),
                string(body.path("cursor"), "cursor"));
    }

    private static boolean absent(JsonNode node) {
        return node == null || node.isMissingNode() || node.isNull();
    }

    private static void object(JsonNode node, String path, String... fields) {
        if (absent(node) && !path.isEmpty()) return;
        if (node == null || !node.isObject())
            throw new SearchFailure(path.isEmpty() ? "body" : path, "must be an object");
        for (String key : node.propertyNames()) {
            if (!List.of(fields).contains(key))
                throw new SearchFailure(path.isEmpty() ? key : path + "." + key, "unknown field");
        }
    }

    private static Integer integer(JsonNode node, String path) {
        if (absent(node)) return null;
        if (!node.isIntegralNumber() || !node.canConvertToInt())
            throw new SearchFailure(path, "must be an integer");
        return node.asInt();
    }

    private static String string(JsonNode node, String path) {
        if (absent(node)) return null;
        if (!node.isString()) throw new SearchFailure(path, "must be a string");
        return node.asString();
    }

    private static boolean bool(JsonNode node, String key, String path) {
        if (absent(node.path(key))) return true;
        if (!node.path(key).isBoolean()) throw new SearchFailure(path, "must be a boolean");
        return node.path(key).asBoolean();
    }

    private static List<Long> ids(JsonNode node, String path) {
        if (absent(node)) return List.of();
        if (!node.isArray()) throw new SearchFailure(path, "must be an array");
        var result = new ArrayList<Long>();
        for (var id : node) {
            String field = path + "[" + result.size() + "]";
            if (!id.isIntegralNumber() || !id.canConvertToLong() || id.asLong() <= 0)
                throw new SearchFailure(field, "must be a positive ID");
            result.add(id.asLong());
        }
        return List.copyOf(result);
    }

    private static List<String> strings(JsonNode node, String path, boolean text) {
        if (absent(node)) return List.of();
        if (!node.isArray()) throw new SearchFailure(path, "must be an array");
        var result = new ArrayList<String>();
        for (var item : node) {
            String field = path + "[" + result.size() + "]";
            if (!item.isString()) throw new SearchFailure(field, "must be a string");
            String value = text ? item.asString().trim() : item.asString();
            if (text && (value.isEmpty() || value.codePointCount(0, value.length()) > 100))
                throw new SearchFailure(field, "must contain 1 to 100 characters after trimming");
            result.add(value);
        }
        return List.copyOf(result);
    }
}
