package com.cvcompass.backend.candidate.service;

import com.cvcompass.backend.candidate.dto.ExtendedPeriod;
import com.cvcompass.backend.candidate.dto.ExtendedSection;
import com.cvcompass.backend.candidate.dto.ExtendedValues;
import com.cvcompass.backend.candidate.exception.CandidateFailure;
import com.cvcompass.backend.candidate.mapping.DegreeLevels;
import com.cvcompass.backend.candidate.mapping.LanguageCodes;
import com.cvcompass.backend.candidate.mapping.LinkKinds;
import com.cvcompass.backend.candidate.mapping.RelationCodes;
import com.cvcompass.backend.candidate.mapping.SalaryParser;
import com.cvcompass.backend.candidate.mapping.UrlNormalizer;
import com.cvcompass.backend.mapping.api.DomainLabels;
import com.cvcompass.backend.text.Fold;
import java.math.BigDecimal;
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
    // Same shapes the mapping verifier accepts for reference email and phone.
    private static final Pattern EMAIL =
            Pattern.compile("[^\\s@<>]+@[^\\s@<>.]+(?:\\.[^\\s@<>.]+)+");
    private static final Pattern PHONE =
            Pattern.compile("\\+?[0-9(). /-]+(?:\\s*(?i:ext\\.?|x|máy lẻ)\\s*[0-9]{1,8})?");
    private static final Pattern CURRENCY = Pattern.compile("[A-Z]{3}");
    private static final BigDecimal AMOUNT_LIMIT = BigDecimal.TEN.pow(16);
    private static final List<String> NORMALIZED_KEYS =
            List.of("minAmount", "maxAmount", "currency", "period", "taxBasis", "negotiable");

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
                            "year", List.of("YEAR")),
                    ExtendedSection.REFERENCES,
                    Map.of(
                            "name", List.of("NAME_RAW"),
                            "title", List.of("TITLE_RAW"),
                            "company", List.of("COMPANY_RAW"),
                            "relation", List.of("RELATION_RAW"),
                            "email", List.of("EMAIL"),
                            "phone", List.of("PHONE")),
                    ExtendedSection.ACHIEVEMENTS,
                    Map.of(
                            "kind", List.of("KIND"),
                            "name", List.of("NAME_RAW"),
                            "organization", List.of("ORGANIZATION_RAW"),
                            "year", List.of("YEAR")),
                    ExtendedSection.SALARIES,
                    Map.of(
                            "kind", List.of("KIND"),
                            "raw", List.of("RAW"),
                            "minAmount", List.of("MIN_AMOUNT"),
                            "maxAmount", List.of("MAX_AMOUNT"),
                            "currency", List.of("CURRENCY"),
                            "period", List.of("PERIOD"),
                            "taxBasis", List.of("TAX_BASIS"),
                            "negotiable", List.of("NEGOTIABLE")),
                    ExtendedSection.LINKS,
                    Map.of("url", List.of("URL_RAW", "URL_NORMALIZED")));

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
                values =
                        Arrays.asList(
                                name, Fold.fold(name), text(data, "issuer", false), year(data));
            }
            case REFERENCES -> {
                var name = text(data, "name", false);
                var title = text(data, "title", false);
                var company = text(data, "company", false);
                var relation = text(data, "relation", false);
                var email = contact(data, "email", 255);
                var phone = contact(data, "phone", 50);
                if (email != null && (!EMAIL.matcher(email).matches() || email.contains("..")))
                    throw invalid();
                if (phone != null && !validPhone(phone)) throw invalid();
                // Same rule as the CHECK: a relation alone does not identify a reference.
                if (name == null
                        && title == null
                        && company == null
                        && email == null
                        && phone == null) throw invalid();
                values =
                        Arrays.asList(
                                name,
                                Fold.fold(name),
                                title,
                                Fold.fold(title),
                                company,
                                Fold.fold(company),
                                relation,
                                RelationCodes.code(relation),
                                email,
                                phone);
            }
            case ACHIEVEMENTS -> {
                var kind = text(data, "kind", true);
                if (!kind.equals("ACHIEVEMENT") && !kind.equals("TRAINING")) throw invalid();
                var name = text(data, "name", true);
                values =
                        Arrays.asList(
                                kind,
                                name,
                                Fold.fold(name),
                                text(data, "organization", false),
                                year(data));
            }
            case SALARIES -> {
                var kind = text(data, "kind", true);
                if (!kind.equals("CURRENT") && !kind.equals("EXPECTED")) throw invalid();
                var raw = text(data, "raw", true);
                // Keys HR sent override the parser result of RAW; the others keep it.
                boolean manual = NORMALIZED_KEYS.stream().anyMatch(data::has);
                values = manual ? manualSalary(kind, raw, data) : parsedSalary(kind, raw);
            }
            case LINKS -> {
                var raw = data.path("url");
                if (!raw.isString() || raw.asString().length() > 2100)
                    throw new CandidateFailure(400, "LINK_INVALID");
                var url = Normalizer.normalize(raw.asString(), Normalizer.Form.NFC).strip();
                var normalized = UrlNormalizer.normalize(url).orElse(null);
                if (normalized == null) throw new CandidateFailure(400, "LINK_INVALID");
                // SOURCE stays null: the CHECK ties it to ORIGIN='USER', which an edit makes it.
                values = Arrays.asList(url, normalized, LinkKinds.kind(normalized), null);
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

    private static Integer year(JsonNode data) {
        var year = data.path("year");
        if (year.isNull() || year.isMissingNode()) return null;
        if (!(year.isIntegralNumber() && year.canConvertToInt())) throw invalid();
        int number = year.asInt();
        if (number < 1950 || number > 2100) throw invalid();
        return number;
    }

    private static String contact(JsonNode data, String field, int max) {
        var node = data.path(field);
        if (node.isNull() || node.isMissingNode()) return null;
        return nfc(node, max);
    }

    private static boolean validPhone(String phone) {
        if (!PHONE.matcher(phone).matches()) return false;
        var number = phone.split("(?i)\\s*(?:ext\\.?|x|máy lẻ)", 2)[0];
        long digits = number.chars().filter(Character::isDigit).count();
        return digits >= 7 && digits <= 15;
    }

    private static List<Object> parsedSalary(String kind, String raw) {
        var parsed = SalaryParser.parse(raw);
        return Arrays.asList(
                kind,
                raw,
                parsed.min(),
                parsed.max(),
                parsed.currency(),
                parsed.period(),
                parsed.taxBasis(),
                parsed.negotiable());
    }

    /** Parser result of RAW, with every key HR sent (null included) replacing its value. */
    private static List<Object> manualSalary(String kind, String raw, JsonNode data) {
        var values = new java.util.ArrayList<>(parsedSalary(kind, raw));
        if (data.has("minAmount")) values.set(2, amount(data.get("minAmount")));
        if (data.has("maxAmount")) values.set(3, amount(data.get("maxAmount")));
        if (data.has("currency")) values.set(4, choice(data.get("currency"), null));
        if (data.has("period"))
            values.set(5, choice(data.get("period"), List.of("MONTH", "YEAR", "HOUR")));
        if (data.has("taxBasis"))
            values.set(6, choice(data.get("taxBasis"), List.of("GROSS", "NET")));
        if (data.has("negotiable")) {
            var negotiable = data.get("negotiable");
            if (!negotiable.isNull() && !negotiable.isBoolean()) throw invalid();
            values.set(7, negotiable.asBoolean(false));
        }
        var min = (BigDecimal) values.get(2);
        var max = (BigDecimal) values.get(3);
        if (min != null && max != null && min.compareTo(max) > 0) throw invalid();
        return values;
    }

    private static BigDecimal amount(JsonNode node) {
        if (node.isNull() || node.isMissingNode()) return null;
        if (!node.isNumber()) throw invalid();
        var value = node.decimalValue();
        if (value.signum() < 0
                || value.compareTo(AMOUNT_LIMIT) >= 0
                || value.stripTrailingZeros().scale() > 2) throw invalid();
        return value;
    }

    /** One of the allowed values; a null list means a three-letter upper-case currency code. */
    private static String choice(JsonNode node, List<String> allowed) {
        if (node.isNull() || node.isMissingNode()) return null;
        if (!node.isString()) throw invalid();
        var value = node.asString();
        if (allowed == null ? !CURRENCY.matcher(value).matches() : !allowed.contains(value))
            throw invalid();
        return value;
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
