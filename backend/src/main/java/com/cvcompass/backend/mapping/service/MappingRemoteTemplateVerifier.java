package com.cvcompass.backend.mapping.service;

import static com.cvcompass.backend.mapping.remote.MappingRemoteException.require;
import static com.cvcompass.backend.mapping.remote.MappingRemoteJson.exact;
import static com.cvcompass.backend.mapping.remote.MappingRemoteJson.nullable;
import static com.cvcompass.backend.mapping.remote.MappingRemoteJson.string;

import com.cvcompass.backend.ingestion.api.OcrExtractionReader.Extraction;
import com.cvcompass.backend.mapping.dto.ExperienceMappingResult.Issue;
import com.cvcompass.backend.mapping.dto.LlmExtractionV3Definition;
import com.cvcompass.backend.mapping.dto.MappingResult.Evidence;
import com.cvcompass.backend.mapping.dto.TemplateMappingResult.Achievement;
import com.cvcompass.backend.mapping.dto.TemplateMappingResult.Annotation;
import com.cvcompass.backend.mapping.dto.TemplateMappingResult.Link;
import com.cvcompass.backend.mapping.dto.TemplateMappingResult.Reference;
import com.cvcompass.backend.mapping.dto.TemplateMappingResult.Salary;
import com.cvcompass.backend.mapping.dto.TemplateMappingResult.Template;
import com.cvcompass.backend.mapping.dto.TemplateMappingResult.Text;
import com.cvcompass.backend.mapping.dto.TemplateMappingResult.TextSpans;
import com.cvcompass.backend.mapping.remote.MappingRemoteException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Function;
import tools.jackson.databind.JsonNode;

/** Engine 3.0 `template` block: structural errors fail the result, value errors drop the item. */
final class MappingRemoteTemplateVerifier {
    private static final Set<String> SPAN = Set.of("page", "start", "end", "text");
    private static final List<String> REFERENCE_TEXT =
            List.of("name", "title", "company", "relation");

    private MappingRemoteTemplateVerifier() {}

    /** `spans` are every structurally valid reference span, including those of dropped rows. */
    record Outcome(Template template, List<Evidence> spans) {}

    private static final int MAX_SPAN = 1500;

    static Outcome verify(
            Extraction input,
            JsonNode node,
            LlmExtractionV3Definition definition,
            List<Evidence> candidateName,
            List<Issue> issues) {
        exact(
                node,
                Set.of(
                        "objective",
                        "hometown",
                        "references",
                        "referencesOnRequest",
                        "achievements",
                        "salary",
                        "links"));
        shape(node);
        var spans = new java.util.IdentityHashMap<JsonNode, Evidence>();
        for (JsonNode row : node.path("references")) {
            Evidence span = validSpan(input, row, candidateName);
            if (span != null) spans.put(row, span);
        }
        var config = definition.template();
        var references = config.get("references");
        JsonNode onRequest = node.path("referencesOnRequest");
        Evidence requested = null;
        if (!onRequest.isNull()) {
            if (!references.enabled())
                issues.add(new Issue("FIELD_DISABLED", "references", List.of()));
            else
                requested =
                        guarded(
                                issues,
                                "references",
                                () -> evidence(input, onRequest.path("evidence"), null));
        }
        var template =
                new Template(
                        single(
                                config.get("objective").enabled(),
                                node.path("objective"),
                                "objective",
                                issues,
                                row -> objective(input, row)),
                        single(
                                config.get("hometown").enabled(),
                                node.path("hometown"),
                                "hometown",
                                issues,
                                row -> text(input, row)),
                        items(
                                node,
                                "references",
                                references,
                                issues,
                                row -> reference(input, row, spans.get(row), issues)),
                        requested,
                        items(
                                node,
                                "achievements",
                                config.get("achievements"),
                                issues,
                                row -> achievement(input, row)),
                        salary(input, node.path("salary"), config.get("salary").enabled(), issues),
                        items(node, "links", config.get("links"), issues, row -> link(input, row)));
        return new Outcome(template, List.copyOf(spans.values()));
    }

    // A span may exclude contacts only if it plausibly encloses one reference person.
    private static Evidence validSpan(
            Extraction input, JsonNode row, List<Evidence> candidateName) {
        Evidence span;
        try {
            span = evidence(input, row.path("span"), null);
        } catch (MappingRemoteException invalid) {
            return null;
        }
        boolean overlapsCandidate =
                candidateName.stream()
                        .anyMatch(
                                e ->
                                        e.page() == span.page()
                                                && e.start() < span.end()
                                                && span.start() < e.end());
        if (span.end() - span.start() > MAX_SPAN || overlapsCandidate) return null;
        Evidence name = provenEvidence(input, row, "name");
        if (name != null) return inside(name, span) ? span : null;
        for (String key : List.of("title", "company")) {
            Evidence other = provenEvidence(input, row, key);
            if (other != null && inside(other, span)) return span;
        }
        return null;
    }

    private static Evidence provenEvidence(Extraction input, JsonNode row, String key) {
        JsonNode value = row.path(key);
        if (!value.isString()) return null;
        try {
            return evidence(input, row.path("evidence").path(key), value.asString());
        } catch (MappingRemoteException invalid) {
            return null;
        }
    }

    // Shapes are checked for every row first so truncated or disabled tails cannot hide bad input.
    private static void shape(JsonNode node) {
        JsonNode objective = node.path("objective");
        if (!objective.isNull()) {
            exact(objective, Set.of("value", "evidence"));
            string(objective.path("value"));
            require(objective.path("evidence").isArray(), 422, "INVALID_RESULT");
            for (JsonNode span : objective.path("evidence")) exact(span, SPAN);
        }
        shapeText(node.path("hometown"));
        JsonNode request = node.path("referencesOnRequest");
        if (!request.isNull()) {
            exact(request, Set.of("evidence"));
            exact(request.path("evidence"), SPAN);
        }
        JsonNode salary = node.path("salary");
        exact(salary, Set.of("current", "expected"));
        shapeText(salary.path("current"));
        shapeText(salary.path("expected"));
        for (String field : List.of("references", "achievements", "links")) {
            JsonNode rows = node.path(field);
            require(rows.isArray() && rows.size() <= 300, 422, "INVALID_RESULT");
            for (JsonNode row : rows) shapeRow(field, row);
        }
    }

    private static void shapeText(JsonNode node) {
        if (node.isNull()) return;
        exact(node, Set.of("value", "evidence"));
        string(node.path("value"));
        exact(node.path("evidence"), SPAN);
    }

    private static void shapeRow(String field, JsonNode row) {
        Set<String> keys =
                switch (field) {
                    case "references" ->
                            Set.of(
                                    "name",
                                    "title",
                                    "company",
                                    "relation",
                                    "email",
                                    "phone",
                                    "span",
                                    "evidence");
                    case "achievements" ->
                            Set.of("kind", "name", "organization", "year", "evidence");
                    default -> Set.of("url", "source", "evidence");
                };
        exact(row, keys);
        var evidenceKeys = new HashSet<String>();
        for (String key : keys) {
            if (key.equals("evidence") || key.equals("span")) continue;
            String value = nullable(row.path(key));
            if (value != null && !Set.of("kind", "url", "source").contains(key))
                evidenceKeys.add(key);
            if (value == null
                    && Set.of("kind", "url", "source", "name").contains(key)
                    && !field.equals("references"))
                throw new MappingRemoteException(422, "INVALID_RESULT");
        }
        if (field.equals("links")) {
            require(row.path("evidence").isObject(), 422, "INVALID_RESULT");
            return;
        }
        if (field.equals("references")) exact(row.path("span"), SPAN);
        exact(row.path("evidence"), evidenceKeys);
        for (JsonNode span : row.path("evidence")) exact(span, SPAN);
    }

    private static <T> T single(
            boolean enabled,
            JsonNode node,
            String field,
            List<Issue> issues,
            Function<JsonNode, T> parse) {
        if (node.isNull()) return null;
        if (!enabled) {
            issues.add(new Issue("FIELD_DISABLED", field, List.of()));
            return null;
        }
        return guarded(issues, field, () -> parse.apply(node));
    }

    private static <T> T guarded(
            List<Issue> issues, String field, java.util.function.Supplier<T> parse) {
        try {
            return parse.get();
        } catch (MappingRemoteException invalid) {
            issues.add(new Issue(code(invalid), field, List.of()));
            return null;
        }
    }

    private static String code(MappingRemoteException invalid) {
        return switch (invalid.getMessage()) {
            case "INVALID_EVIDENCE" -> "TEMPLATE_EVIDENCE_INVALID";
            case "LINK_INVALID" -> "LINK_INVALID";
            default -> "TEMPLATE_VALUE_INVALID";
        };
    }

    private static <T> List<T> items(
            JsonNode node,
            String field,
            LlmExtractionV3Definition.TemplateField config,
            List<Issue> issues,
            Function<JsonNode, T> parse) {
        JsonNode rows = node.path(field);
        if (!config.enabled()) {
            if (!rows.isEmpty()) issues.add(new Issue("FIELD_DISABLED", field, List.of()));
            return List.of();
        }
        var accepted = new ArrayList<T>();
        for (JsonNode row : rows) {
            if (accepted.size() == config.maxItems()) {
                issues.add(new Issue("TEMPLATE_TRUNCATED", field, List.of()));
                break;
            }
            T item = guarded(issues, field, () -> parse.apply(row));
            if (item != null) accepted.add(item);
        }
        return List.copyOf(accepted);
    }

    private static TextSpans objective(Extraction input, JsonNode row) {
        String value = row.path("value").asString();
        JsonNode spans = row.path("evidence");
        require(
                !value.isBlank() && spans.size() >= 1 && spans.size() <= 8,
                422,
                "INVALID_EVIDENCE");
        var evidence = new ArrayList<Evidence>();
        var texts = new ArrayList<String>();
        Evidence previous = null;
        for (JsonNode span : spans) {
            Evidence current = evidence(input, span, null);
            require(
                    previous == null
                            || previous.page() < current.page()
                            || previous.page() == current.page()
                                    && previous.end() <= current.start(),
                    422,
                    "INVALID_EVIDENCE");
            evidence.add(current);
            texts.add(current.text());
            previous = current;
        }
        require(
                MappingRemoteVerifier.whitespace(value)
                        .equals(MappingRemoteVerifier.whitespace(String.join(" ", texts))),
                422,
                "INVALID_EVIDENCE");
        require(value.codePointCount(0, value.length()) <= 6000, 422, "TEMPLATE_VALUE_INVALID");
        return new TextSpans(value, evidence);
    }

    private static Text text(Extraction input, JsonNode row) {
        String value = row.path("value").asString();
        return new Text(value, evidence(input, row.path("evidence"), value));
    }

    private static Salary salary(
            Extraction input, JsonNode node, boolean enabled, List<Issue> issues) {
        Text current =
                single(enabled, node.path("current"), "salary", issues, row -> text(input, row));
        Text expected =
                single(enabled, node.path("expected"), "salary", issues, row -> text(input, row));
        return current == null && expected == null ? null : new Salary(current, expected);
    }

    private static Reference reference(
            Extraction input, JsonNode row, Evidence span, List<Issue> issues) {
        require(span != null, 422, "INVALID_EVIDENCE");
        var evidence = new TreeMap<String, Evidence>();
        var values = new TreeMap<String, String>();
        for (String key : List.of("name", "title", "company", "relation", "email", "phone")) {
            String value = nullable(row.path(key));
            if (value == null) continue;
            try {
                Evidence found = evidence(input, row.path("evidence").path(key), value);
                if (key.equals("email") || key.equals("phone")) {
                    require(inside(found, span), 422, "INVALID_EVIDENCE");
                    var checked =
                            key.equals("email")
                                    ? PersonalInfoValidation.check(key, value)
                                    : PersonalInfoValidation.checkRemote(key, value);
                    require(
                            checked.normalized() != null && checked.issue() == null,
                            422,
                            "TEMPLATE_VALUE_INVALID");
                }
                evidence.put(key, found);
                values.put(key, value);
            } catch (MappingRemoteException invalid) {
                // A bad contact only loses that field; a bad name/title/company/relation loses the
                // row.
                if (REFERENCE_TEXT.contains(key)) throw invalid;
                issues.add(new Issue(code(invalid), "references", List.of()));
            }
        }
        require(
                values.keySet().stream().anyMatch(key -> !key.equals("relation")),
                422,
                "TEMPLATE_VALUE_INVALID");
        return new Reference(
                values.get("name"),
                values.get("title"),
                values.get("company"),
                values.get("relation"),
                values.get("email"),
                values.get("phone"),
                span,
                evidence);
    }

    private static Achievement achievement(Extraction input, JsonNode row) {
        String kind = row.path("kind").asString();
        require(Set.of("ACHIEVEMENT", "TRAINING").contains(kind), 422, "TEMPLATE_VALUE_INVALID");
        String year = nullable(row.path("year"));
        require(
                year == null
                        || year.matches("[0-9]{4}")
                                && Integer.parseInt(year) >= 1950
                                && Integer.parseInt(year) <= 2100,
                422,
                "TEMPLATE_VALUE_INVALID");
        var evidence = new TreeMap<String, Evidence>();
        for (String key : row.path("evidence").propertyNames())
            evidence.put(
                    key, evidence(input, row.path("evidence").path(key), row.path(key).asString()));
        return new Achievement(
                kind,
                row.path("name").asString(),
                nullable(row.path("organization")),
                year == null ? null : Integer.valueOf(year),
                evidence);
    }

    private static Link link(Extraction input, JsonNode row) {
        String url = row.path("url").asString();
        String source = row.path("source").asString();
        JsonNode proof = row.path("evidence");
        Link link;
        if (source.equals("TEXT")) {
            Evidence found = evidence(input, proof, null);
            require(url.equals(trimPunctuation(found.text())), 422, "TEMPLATE_VALUE_INVALID");
            link = new Link(url, source, found, null);
        } else {
            require(source.equals("ANNOTATION"), 422, "TEMPLATE_VALUE_INVALID");
            exact(proof, Set.of("page", "index"));
            require(
                    proof.path("page").isIntegralNumber()
                            && proof.path("page").canConvertToInt()
                            && proof.path("index").isIntegralNumber()
                            && proof.path("index").canConvertToInt(),
                    422,
                    "INVALID_EVIDENCE");
            int index = proof.path("index").asInt();
            var anchor =
                    input.pages().stream()
                            .filter(p -> p.number() == proof.path("page").asInt())
                            .filter(p -> index >= 0 && index < p.links().size())
                            .map(p -> p.links().get(index))
                            .findFirst()
                            .orElseThrow(() -> new MappingRemoteException(422, "INVALID_EVIDENCE"));
            require(url.equals(anchor.uri()), 422, "TEMPLATE_VALUE_INVALID");
            link =
                    new Link(
                            url,
                            source,
                            null,
                            new Annotation(
                                    input.id(), proof.path("page").asInt(), index, anchor.text()));
        }
        require(httpUrl(url), 422, "LINK_INVALID");
        return link;
    }

    private static String trimPunctuation(String text) {
        return text.strip().replaceFirst("[.,;:!?)\\]}>'\"]+$", "");
    }

    // Only http(s):// or a scheme-less host (optionally host:port) passes; "//host" is rejected.
    private static boolean httpUrl(String url) {
        if (url.isBlank()
                || url.length() > 2048
                || url.matches("(?s).*[\\s\\p{Cntrl}].*")
                || !Character.isLetterOrDigit(url.charAt(0))) return false;
        var scheme =
                java.util.regex.Pattern.compile("^([A-Za-z][A-Za-z0-9+.-]*):(.*)$").matcher(url);
        if (!scheme.find()) return true;
        String name = scheme.group(1).toLowerCase(java.util.Locale.ROOT);
        String rest = scheme.group(2);
        if (name.equals("http") || name.equals("https"))
            return rest.startsWith("//") && rest.length() > 2;
        return name.contains(".") && rest.matches("[0-9]{1,5}(?:[/?#].*)?");
    }

    private static boolean inside(Evidence inner, Evidence outer) {
        return inner.page() == outer.page()
                && inner.start() >= outer.start()
                && inner.end() <= outer.end();
    }

    private static Evidence evidence(Extraction input, JsonNode node, String value) {
        return MappingRemoteVerifier.evidence(input, node, value);
    }
}
