package com.cvcompass.backend.candidate.service;

import com.cvcompass.backend.candidate.dto.ExtendedPeriod;
import com.cvcompass.backend.candidate.dto.ExtendedSection;
import com.cvcompass.backend.candidate.dto.ExtendedValues;
import com.cvcompass.backend.candidate.exception.CandidateFailure;
import com.cvcompass.backend.candidate.mapping.DegreeLevels;
import com.cvcompass.backend.candidate.mapping.LanguageCodes;
import com.cvcompass.backend.mapping.api.DomainLabels;
import com.cvcompass.backend.text.Fold;
import java.text.Normalizer;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;
import tools.jackson.databind.JsonNode;

/** Strict validation of HR input for the extended sections; derived columns are recomputed. */
final class ExtendedEditValidator {
    private static final Pattern PERIOD = Pattern.compile("(\\d{4})(?:-(\\d{2}))?");
    private static final Pattern LINE_BREAK = Pattern.compile("\\R");

    /** Data key to the columns it determines, used to decide which evidence survives an edit. */
    private static final Map<ExtendedSection, Map<String, List<String>>> FIELDS =
            Map.of(
                    ExtendedSection.PRODUCTS,
                    Map.of(
                            "name", List.of("NAME_RAW"),
                            "client", List.of("CLIENT_RAW"),
                            "domainCode", List.of("DOMAIN_CODE"),
                            "domainOtherLabel", List.of("DOMAIN_OTHER_LABEL")),
                    ExtendedSection.SKILLS,
                    Map.of("name", List.of("NAME_RAW")),
                    ExtendedSection.EDUCATION,
                    Map.of(
                            "school", List.of("SCHOOL_RAW"),
                            "degree", List.of("DEGREE_RAW"),
                            "major", List.of("MAJOR_RAW"),
                            "start", List.of("START_DATE", "START_PRECISION"),
                            "end", List.of("END_DATE", "END_PRECISION")),
                    ExtendedSection.LANGUAGES,
                    Map.of("language", List.of("LANGUAGE_RAW"), "level", List.of("LEVEL_RAW")),
                    ExtendedSection.CERTIFICATES,
                    Map.of(
                            "name", List.of("NAME_RAW"),
                            "issuer", List.of("ISSUER_RAW"),
                            "year", List.of("YEAR")));

    private ExtendedEditValidator() {}

    static Map<String, List<String>> fields(ExtendedSection section) {
        return FIELDS.get(section);
    }

    static ExtendedValues validate(ExtendedSection section, JsonNode data) {
        if (data == null || !data.isObject()) throw invalid();
        for (String key : data.propertyNames())
            if (!FIELDS.get(section).containsKey(key)
                    && !(section == ExtendedSection.PRODUCTS && key.equals("experienceId")))
                throw invalid();
        UUID experience = null;
        List<Object> values;
        switch (section) {
            case PRODUCTS -> {
                experience = uuid(data.path("experienceId"));
                var name = text(data, "name", true);
                var client = text(data, "client", false);
                var code = text(data, "domainCode", false);
                var label = label(data.path("domainOtherLabel"));
                if (code != null && DomainLabels.labelOf(code).isEmpty()) throw invalid();
                if (DomainLabels.OTHER.equals(code) != (label != null)) throw invalid();
                values =
                        Arrays.asList(
                                name, Fold.fold(name), client, Fold.fold(client), code, label);
            }
            case SKILLS -> {
                var name = text(data, "name", true);
                values = Arrays.asList(name, Fold.fold(name));
            }
            case CERTIFICATES -> {
                var name = text(data, "name", true);
                var year = data.path("year");
                if (!year.isNull()
                        && !year.isMissingNode()
                        && !(year.isIntegralNumber() && year.canConvertToInt())) throw invalid();
                Integer number = year.isIntegralNumber() ? year.asInt() : null;
                if (number != null && (number < 1950 || number > 2100)) throw invalid();
                values = Arrays.asList(name, Fold.fold(name), text(data, "issuer", false), number);
            }
            case EDUCATION -> {
                var school = text(data, "school", false);
                var degree = text(data, "degree", false);
                var major = text(data, "major", false);
                if (school == null && degree == null) throw invalid();
                var start = period(data.path("start"));
                var end = period(data.path("end"));
                if (start != null && end != null && start.date().isAfter(end.date()))
                    throw invalid();
                values =
                        Arrays.asList(
                                school,
                                Fold.fold(school),
                                degree,
                                DegreeLevels.level(degree),
                                major,
                                Fold.fold(major),
                                start == null ? null : start.date(),
                                start == null ? null : start.precision(),
                                end == null ? null : end.date(),
                                end == null ? null : end.precision());
            }
            case LANGUAGES -> {
                var language = text(data, "language", true);
                values =
                        Arrays.asList(
                                language,
                                Fold.fold(language),
                                LanguageCodes.code(language),
                                text(data, "level", false));
            }
            default -> throw invalid();
        }
        return new ExtendedValues(values, experience, null);
    }

    private static String text(JsonNode data, String field, boolean required) {
        var node = data.path(field);
        if (node.isNull() || node.isMissingNode()) {
            if (required) throw invalid();
            return null;
        }
        return nfc(node, 500);
    }

    private static String label(JsonNode node) {
        if (node.isNull() || node.isMissingNode()) return null;
        var value = nfc(node, DomainLabels.MAX_OTHER_LABEL);
        if (LINE_BREAK.matcher(value).find()
                || value.codePoints().anyMatch(Character::isISOControl)) throw invalid();
        return value;
    }

    private static String nfc(JsonNode node, int max) {
        if (!node.isString()) throw invalid();
        var value = Normalizer.normalize(node.asString(), Normalizer.Form.NFC).strip();
        if (value.isEmpty() || value.codePointCount(0, value.length()) > max) throw invalid();
        return value;
    }

    private static UUID uuid(JsonNode node) {
        if (!node.isString()) throw invalid();
        try {
            return UUID.fromString(node.asString());
        } catch (IllegalArgumentException e) {
            throw invalid();
        }
    }

    private static ExtendedPeriod period(JsonNode node) {
        if (node.isNull() || node.isMissingNode()) return null;
        if (!node.isString()) throw invalid();
        var match = PERIOD.matcher(node.asString());
        if (!match.matches()) throw invalid();
        int year = Integer.parseInt(match.group(1));
        int month = match.group(2) == null ? 1 : Integer.parseInt(match.group(2));
        if (year < 1950 || year > 2100 || month < 1 || month > 12) throw invalid();
        return new ExtendedPeriod(
                LocalDate.of(year, month, 1), match.group(2) == null ? "YEAR" : "MONTH");
    }

    private static CandidateFailure invalid() {
        return new CandidateFailure(400, "VALIDATION_ERROR");
    }
}
