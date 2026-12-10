package com.cvcompass.backend.candidate.mapping;

import com.cvcompass.backend.candidate.mapper.CandidateValueMapper;
import com.cvcompass.backend.mapping.api.DomainLabels;
import com.cvcompass.backend.text.Fold;
import java.text.Normalizer;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Optional;
import tools.jackson.databind.JsonNode;

/**
 * Pure conversion of one envelope-4 {@code extended} item into column values and its normalized
 * key. The same code path serves direct insert, proposal comparison and proposal acceptance.
 */
public final class ExtendedItems {
    /** Body section name, table, and the value columns (after the common ones) in parse order. */
    public enum Section {
        PRODUCTS(
                "products",
                "EXPERIENCE_PRODUCTS",
                "NAME_RAW,NAME_FOLDED,CLIENT_RAW,CLIENT_FOLDED,DOMAIN_CODE,DOMAIN_OTHER_LABEL"),
        SKILLS("skills", "SKILLS", "NAME_RAW,NAME_FOLDED"),
        EDUCATION(
                "education",
                "EDUCATIONS",
                "SCHOOL_RAW,SCHOOL_FOLDED,DEGREE_RAW,DEGREE_LEVEL,MAJOR_RAW,MAJOR_FOLDED,"
                        + "START_DATE,START_PRECISION,END_DATE,END_PRECISION"),
        LANGUAGES("languages", "LANGUAGES", "LANGUAGE_RAW,LANGUAGE_FOLDED,LANGUAGE_CODE,LEVEL_RAW"),
        CERTIFICATES("certificates", "CERTIFICATES", "NAME_RAW,NAME_FOLDED,ISSUER_RAW,YEAR");

        public final String body;
        public final String table;
        public final List<String> columns;

        Section(String body, String table, String columns) {
            this.body = body;
            this.table = table;
            this.columns = Arrays.asList(columns.split(","));
        }

        public static Optional<Section> of(String body) {
            return Arrays.stream(values()).filter(s -> s.body.equals(body)).findFirst();
        }
    }

    /** {@code values} follow {@code Section.columns}; {@code node} is the original body item. */
    public record Item(String key, List<Object> values, JsonNode evidence, JsonNode node) {}

    private ExtendedItems() {}

    /** Valid items of a section in body order, first occurrence per key; invalid ones dropped. */
    public static List<Item> parse(Section section, JsonNode items) {
        var unique = new LinkedHashMap<String, Item>();
        if (items.isArray())
            for (var node : items) {
                var item = parseOne(section, node);
                if (item != null) unique.putIfAbsent(item.key(), item);
            }
        return new ArrayList<>(unique.values());
    }

    public static Item parseOne(Section section, JsonNode node) {
        if (!node.isObject()) return null;
        var evidence = node.path("evidence").isObject() ? node.path("evidence") : null;
        var values = new ArrayList<Object>();
        String key;
        switch (section) {
            case PRODUCTS -> {
                var name = text(node, "name");
                if (name == null) return null;
                var client = text(node, "client");
                var code = text(node, "domainCode");
                var label = text(node, "domainOtherLabel");
                // DOMAIN_OTHER_LABEL must be present exactly when the code is OTHER.
                if (code == null || DomainLabels.labelOf(code).isEmpty()) code = label = null;
                else if (DomainLabels.OTHER.equals(code) != (label != null)) code = label = null;
                values.addAll(
                        Arrays.asList(
                                name, Fold.fold(name), client, Fold.fold(client), code, label));
                key = ExtendedKeys.name(Fold.fold(name));
            }
            case SKILLS, CERTIFICATES -> {
                var name = text(node, "name");
                if (name == null) return null;
                values.addAll(Arrays.asList(name, Fold.fold(name)));
                if (section == Section.CERTIFICATES) {
                    values.add(text(node, "issuer"));
                    values.add(
                            node.path("year").isIntegralNumber()
                                    ? node.path("year").asInt()
                                    : null);
                }
                key = ExtendedKeys.name(Fold.fold(name));
            }
            case EDUCATION -> {
                var school = text(node, "school");
                var degree = text(node, "degree");
                var major = text(node, "major");
                if (school == null && degree == null) return null;
                var level = DegreeLevels.level(degree);
                var start = date(node.path("start"));
                var end = date(node.path("end"));
                values.addAll(
                        Arrays.asList(
                                school,
                                Fold.fold(school),
                                degree,
                                level,
                                major,
                                Fold.fold(major),
                                start,
                                start == null
                                        ? null
                                        : node.path("start").path("precision").asString(),
                                end,
                                end == null
                                        ? null
                                        : node.path("end").path("precision").asString()));
                key =
                        ExtendedKeys.education(
                                Fold.fold(school),
                                level,
                                Fold.fold(major),
                                start == null ? null : start.toString(),
                                end == null ? null : end.toString());
            }
            case LANGUAGES -> {
                var language = text(node, "language");
                if (language == null) return null;
                var code = LanguageCodes.code(language);
                values.addAll(
                        Arrays.asList(language, Fold.fold(language), code, text(node, "level")));
                key = ExtendedKeys.language(code, Fold.fold(language));
            }
            default -> throw new IllegalStateException();
        }
        return new Item(key, values, evidence, node);
    }

    private static String text(JsonNode node, String field) {
        var value = node.path(field);
        if (!value.isString()) return null;
        var nfc = Normalizer.normalize(value.asString(), Normalizer.Form.NFC);
        return nfc.isBlank() ? null : nfc;
    }

    private static LocalDate date(JsonNode node) {
        return node.path("year").isIntegralNumber() && node.path("precision").isString()
                ? CandidateValueMapper.date(node)
                : null;
    }
}
