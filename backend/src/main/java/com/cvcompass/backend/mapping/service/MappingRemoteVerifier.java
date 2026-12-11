package com.cvcompass.backend.mapping.service;

import static com.cvcompass.backend.mapping.remote.MappingRemoteException.require;
import static com.cvcompass.backend.mapping.remote.MappingRemoteJson.exact;
import static com.cvcompass.backend.mapping.remote.MappingRemoteJson.nullable;
import static com.cvcompass.backend.mapping.remote.MappingRemoteJson.string;

import com.cvcompass.backend.ingestion.api.OcrExtractionReader.Extraction;
import com.cvcompass.backend.mapping.api.DomainLabels;
import com.cvcompass.backend.mapping.dto.ExperienceMappingResult.Company;
import com.cvcompass.backend.mapping.dto.ExperienceMappingResult.Experience;
import com.cvcompass.backend.mapping.dto.ExperienceMappingResult.Issue;
import com.cvcompass.backend.mapping.dto.ExperienceMappingResult.PartialDate;
import com.cvcompass.backend.mapping.dto.ExperienceMappingResult.Period;
import com.cvcompass.backend.mapping.dto.ExperienceMappingResult.Title;
import com.cvcompass.backend.mapping.dto.ExtendedMappingResult;
import com.cvcompass.backend.mapping.dto.ExtendedMappingResult.Certificate;
import com.cvcompass.backend.mapping.dto.ExtendedMappingResult.Education;
import com.cvcompass.backend.mapping.dto.ExtendedMappingResult.Extended;
import com.cvcompass.backend.mapping.dto.ExtendedMappingResult.Language;
import com.cvcompass.backend.mapping.dto.ExtendedMappingResult.Product;
import com.cvcompass.backend.mapping.dto.ExtendedMappingResult.Skill;
import com.cvcompass.backend.mapping.dto.LlmExtractionDefinition;
import com.cvcompass.backend.mapping.dto.LlmExtractionV2Definition;
import com.cvcompass.backend.mapping.dto.LlmExtractionV3Definition;
import com.cvcompass.backend.mapping.dto.MappingClaim;
import com.cvcompass.backend.mapping.dto.MappingOutcome;
import com.cvcompass.backend.mapping.dto.MappingResult.Evidence;
import com.cvcompass.backend.mapping.dto.MappingResult.Value;
import com.cvcompass.backend.mapping.dto.PersonalInfoDefinition;
import com.cvcompass.backend.mapping.dto.PersonalInfoMappingResult;
import com.cvcompass.backend.mapping.dto.PersonalInfoMappingResult.PersonalField;
import com.cvcompass.backend.mapping.dto.TemplateMappingResult;
import com.cvcompass.backend.mapping.remote.MappingRemoteException;
import com.cvcompass.backend.mapping.remote.MappingRemoteJson;
import java.time.DateTimeException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Function;
import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;

/** Validates untrusted compact output; only server-owned identities reach result envelopes. */
@Service
public class MappingRemoteVerifier {
    // OTHER_TRUNCATED is worker-owned and deliberately absent from this set.
    private static final Set<String> SERVER_ISSUE_CODES =
            Set.of(
                    "TEMPLATE_EVIDENCE_INVALID",
                    "TEMPLATE_VALUE_INVALID",
                    "TEMPLATE_TRUNCATED",
                    "LINK_INVALID",
                    "CONTACT_IN_REFERENCE",
                    "FIELD_DISABLED",
                    "EXTENDED_EVIDENCE_INVALID",
                    "EXTENDED_VALUE_INVALID",
                    "EXTENDED_DATE_INVALID",
                    "EXTENDED_TRUNCATED",
                    "PRODUCT_EXPERIENCE_UNLINKED",
                    "PRODUCT_DOMAIN_INVALID",
                    "GENDER_UNSUPPORTED",
                    "VALUE_LENGTH_INVALID",
                    "UNRECOGNIZED_GENDER",
                    "INVALID_EMAIL",
                    "INVALID_PHONE",
                    "PHONE_MULTIPLE_FIRST_KEPT",
                    "INVALID_NAME",
                    "LEGACY_UNPAGED",
                    "OCR_UNUSABLE",
                    "NO_OK_PAGES",
                    "INVALID_RESULT",
                    "INVALID_EVIDENCE",
                    "INPUT_CHANGED",
                    "UNSUPPORTED_PROTOCOL",
                    "LEASE_EXPIRED",
                    "HARD_DEADLINE_EXCEEDED",
                    "STALE_ATTEMPT",
                    "INVALID_LEASE_TOKEN",
                    "IDEMPOTENCY_CONFLICT",
                    "OUTCOME_CONFLICT",
                    "RESULT_TOO_LARGE",
                    "MAPPING_REMOTE_UNAVAILABLE",
                    "UNAUTHORIZED",
                    "TLS_REQUIRED",
                    "RESULT_ACCEPTED",
                    "UNSUPPORTED_MEDIA_TYPE");

    public MappingOutcome verify(
            MappingClaim claim,
            Extraction input,
            String inputHash,
            JsonNode body,
            JsonNode provenance) {
        try {
            return build(claim, input, inputHash, body, provenance);
        } catch (MappingRemoteException safe) {
            throw safe;
        } catch (RuntimeException invalid) {
            throw new MappingRemoteException(422, "INVALID_RESULT");
        }
    }

    private MappingOutcome build(
            MappingClaim claim,
            Extraction input,
            String inputHash,
            JsonNode body,
            JsonNode provenance) {
        boolean v3 = LlmExtractionV3Definition.ENGINE_VERSION.equals(claim.engineVersion());
        boolean v2 = v3 || LlmExtractionV2Definition.ENGINE_VERSION.equals(claim.engineVersion());
        var keys =
                new HashSet<>(
                        Set.of(
                                "protocol",
                                "inputSha256",
                                "personal",
                                "experiences",
                                "other",
                                "issues",
                                "provenance"));
        if (v2) keys.add("extended");
        if (v3) keys.add("template");
        exact(body, keys);
        LlmExtractionV2Definition v2Definition =
                v3
                        ? ((LlmExtractionV3Definition) claim.definition()).v2Definition()
                        : v2 ? (LlmExtractionV2Definition) claim.definition() : null;
        LlmExtractionDefinition definition =
                v2 ? v2Definition.coreDefinition() : (LlmExtractionDefinition) claim.definition();
        var core = verifyCore(claim, input, inputHash, body, provenance, definition, v2);
        if (!v2) return core;
        var issues = new ArrayList<>(core.issues());
        var extended =
                verifyExtended(
                        input,
                        body.path("extended"),
                        v2Definition,
                        core.experiences().size(),
                        issues);
        if (v3)
            return templateResult(
                    input,
                    body,
                    (LlmExtractionV3Definition) claim.definition(),
                    core,
                    extended,
                    issues);
        return new ExtendedMappingResult(
                4,
                core.extractionId(),
                core.ocrSchemaVersion(),
                core.configId(),
                core.configRevision(),
                LlmExtractionV2Definition.ENGINE_VERSION,
                core.quality(),
                core.incompleteSource(),
                core.reason(),
                core.values(),
                core.inputSha256(),
                core.documentId(),
                core.profileRevision(),
                core.rulesRevision(),
                core.taxonomyRevision(),
                core.experiences(),
                issues,
                core.personalInfo(),
                extended);
    }

    private TemplateMappingResult templateResult(
            Extraction input,
            JsonNode body,
            LlmExtractionV3Definition definition,
            PersonalInfoMappingResult core,
            Extended extended,
            List<Issue> issues) {
        var fullName = core.personalInfo().get("fullName");
        var outcome =
                MappingRemoteTemplateVerifier.verify(
                        input,
                        body.path("template"),
                        definition,
                        fullName == null ? List.of() : fullName.evidence(),
                        issues);
        var template = outcome.template();
        // Applied after verifyCore: a reference person's contacts must never become the
        // candidate's.
        var spans = outcome.spans();
        var personal = new TreeMap<>(core.personalInfo());
        for (String field : List.of("email", "phone")) {
            var current = personal.get(field);
            if (current != null && inSpans(current.evidence(), spans)) {
                personal.put(
                        field,
                        new PersonalField(
                                current.enabled(),
                                null,
                                null,
                                "NOT_FOUND",
                                List.of(),
                                List.of(),
                                List.of()));
                issues.add(new Issue("CONTACT_IN_REFERENCE", "references", List.of()));
            }
        }
        var values = new ArrayList<Value>();
        for (Value value : core.values()) {
            if (value.field().equalsIgnoreCase("other:url")) {
                // Engine 3.0 links travel in template.links only; a stray url is dropped, not
                // fatal.
                issues.add(new Issue("LINK_INVALID", "links", List.of()));
                continue;
            }
            if (value.field().startsWith("other:")
                    && inSpans(List.of(value.evidence()), spans)
                    && contactLike(value.value())) {
                issues.add(new Issue("CONTACT_IN_REFERENCE", "references", List.of()));
            } else values.add(value);
        }
        return new TemplateMappingResult(
                5,
                core.extractionId(),
                core.ocrSchemaVersion(),
                core.configId(),
                core.configRevision(),
                LlmExtractionV3Definition.ENGINE_VERSION,
                core.quality(),
                core.incompleteSource(),
                core.reason(),
                values,
                core.inputSha256(),
                core.documentId(),
                core.profileRevision(),
                core.rulesRevision(),
                core.taxonomyRevision(),
                core.experiences(),
                issues,
                personal,
                extended,
                template);
    }

    private static boolean inSpans(List<Evidence> evidence, List<Evidence> spans) {
        return evidence.stream()
                .anyMatch(
                        e ->
                                spans.stream()
                                        .anyMatch(
                                                s ->
                                                        s.page() == e.page()
                                                                && e.start() >= s.start()
                                                                && e.end() <= s.end()));
    }

    private static boolean contactLike(String value) {
        return PersonalInfoValidation.check("email", value).issue() == null && value.contains("@")
                || PersonalInfoValidation.checkRemote("phone", value).issue() == null;
    }

    private PersonalInfoMappingResult verifyCore(
            MappingClaim claim,
            Extraction input,
            String inputHash,
            JsonNode body,
            JsonNode provenance,
            LlmExtractionDefinition definition,
            boolean extended) {
        MappingRemoteJson.protocol(body);
        require(string(body.path("inputSha256")).matches("[0-9a-f]{64}"), 422, "INVALID_RESULT");
        require(inputHash.equals(body.path("inputSha256").asString()), 409, "INPUT_CHANGED");
        require(
                MappingRemoteJson.provenance(body.path("provenance")).equals(provenance),
                422,
                "INVALID_RESULT");
        exact(body.path("personal"), PersonalInfoDefinition.V33_FIELD_NAMES);
        var issues = new ArrayList<Issue>();
        var personal = new TreeMap<String, PersonalField>();
        for (String field : PersonalInfoDefinition.V33_FIELD_NAMES) {
            JsonNode node = body.path("personal").path(field);
            String raw = null;
            var evidence = new ArrayList<Evidence>();
            var fieldIssues = new ArrayList<Issue>();
            if (!node.isNull()) {
                exact(node, Set.of("value", "evidence"));
                raw = string(node.path("value"));
                JsonNode spans = node.path("evidence");
                if (field.equals("summary") && spans.isArray()) {
                    require(
                            !raw.isBlank() && spans.size() >= 1 && spans.size() <= 8,
                            422,
                            "INVALID_EVIDENCE");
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
                            whitespace(raw).equals(whitespace(String.join(" ", texts))),
                            422,
                            "INVALID_EVIDENCE");
                } else {
                    require(!spans.isArray(), 422, "INVALID_EVIDENCE");
                    require(!raw.isBlank(), 422, "INVALID_RESULT");
                    evidence.add(
                            evidence(
                                    input,
                                    spans,
                                    Set.of("gender", "dateOfBirth").contains(field) ? null : raw));
                }
                if (field.equals("gender"))
                    require(Set.of("MALE", "FEMALE", "OTHER").contains(raw), 422, "INVALID_RESULT");
                if (field.equals("dateOfBirth")) birthDate(raw);
            }
            boolean enabled = definition.fieldDefinitions().get(field).enabled();
            String normalized = null;
            if (!enabled) {
                raw = null;
                evidence.clear();
                fieldIssues.add(new Issue("FIELD_DISABLED", field, List.of()));
            } else if (raw != null) {
                var checked = PersonalInfoValidation.checkRemote(field, raw);
                normalized = checked.normalized();
                String code =
                        field.equals("gender") && raw.equals("OTHER")
                                ? "GENDER_UNSUPPORTED"
                                : checked.issue();
                if (code != null) fieldIssues.add(new Issue(code, field, evidence));
                if (checked.info() != null)
                    fieldIssues.add(new Issue(checked.info(), field, evidence));
            }
            personal.put(
                    field,
                    new PersonalField(
                            enabled,
                            raw,
                            normalized,
                            raw == null ? "NOT_FOUND" : "PROPOSED",
                            List.of(),
                            evidence,
                            fieldIssues));
        }
        JsonNode rows = body.path("experiences");
        require(rows.isArray() && rows.size() <= 50, 422, "INVALID_RESULT");
        var experiences = new ArrayList<Experience>();
        for (JsonNode row : rows) {
            exact(row, Set.of("title", "company", "start", "end", "ongoing", "evidence"));
            String title = nullable(row.path("title")), company = nullable(row.path("company"));
            String start = nullable(row.path("start")), end = nullable(row.path("end"));
            require(row.path("ongoing").isBoolean(), 422, "INVALID_RESULT");
            boolean ongoing = row.path("ongoing").asBoolean();
            var keys = new HashSet<String>();
            if (title != null) keys.add("title");
            if (company != null) keys.add("company");
            if (start != null || end != null || ongoing) keys.add("period");
            exact(row.path("evidence"), keys);
            var titleEvidence =
                    title == null
                            ? List.<Evidence>of()
                            : List.of(evidence(input, row.path("evidence").path("title"), title));
            var companyEvidence =
                    company == null
                            ? List.<Evidence>of()
                            : List.of(
                                    evidence(input, row.path("evidence").path("company"), company));
            var periodEvidence =
                    !keys.contains("period")
                            ? List.<Evidence>of()
                            : List.of(evidence(input, row.path("evidence").path("period"), null));
            PartialDate from = date(start, 1950), to = date(end, 1950);
            require(!ongoing || end == null, 422, "INVALID_RESULT");
            require(
                    from == null || to == null || !from.earliest().isAfter(to.latest()),
                    422,
                    "INVALID_RESULT");
            var all = new ArrayList<Evidence>();
            all.addAll(titleEvidence);
            all.addAll(companyEvidence);
            all.addAll(periodEvidence);
            experiences.add(
                    new Experience(
                            "llm-" + (experiences.size() + 1),
                            new Company(
                                    company,
                                    null,
                                    company == null ? "NOT_FOUND" : "PROPOSED",
                                    List.of(),
                                    "NOT_FOUND",
                                    null,
                                    companyEvidence),
                            new Title(
                                    title,
                                    null,
                                    title == null ? "NOT_FOUND" : "PROPOSED",
                                    List.of(),
                                    "NOT_FOUND",
                                    null,
                                    titleEvidence,
                                    List.of()),
                            new Period(
                                    from,
                                    to,
                                    ongoing,
                                    periodEvidence.isEmpty() ? "NOT_FOUND" : "PROPOSED",
                                    List.of(),
                                    periodEvidence),
                            "",
                            List.of(),
                            all,
                            List.of()));
        }
        if (!definition.fieldDefinitions().get("experiences").enabled()) {
            experiences.clear();
            issues.add(new Issue("FIELD_DISABLED", "experiences", List.of()));
        }
        var values = new ArrayList<Value>();
        JsonNode other = body.path("other");
        require(
                other.isArray()
                        && other.size()
                                <= (definition.other().enabled()
                                        ? definition.other().maxItems()
                                        : 0),
                422,
                "INVALID_RESULT");
        for (JsonNode row : other) {
            exact(row, Set.of("label", "value", "evidence"));
            String label = string(row.path("label")), value = string(row.path("value"));
            require(!label.isBlank() && !value.isBlank(), 422, "INVALID_RESULT");
            values.add(
                    new Value(
                            "other:" + label, value, evidence(input, row.path("evidence"), value)));
        }
        JsonNode reported = body.path("issues");
        require(reported.isArray() && reported.size() <= 200, 422, "INVALID_RESULT");
        for (JsonNode row : reported) {
            exact(row, Set.of("code", "field"));
            String code = string(row.path("code"));
            require(code.matches("[A-Z][A-Z0-9_]{0,63}"), 422, "INVALID_RESULT");
            require(!SERVER_ISSUE_CODES.contains(code), 422, "INVALID_RESULT");
            String field = nullable(row.path("field"));
            require(
                    field == null
                            || PersonalInfoDefinition.V33_FIELD_NAMES.contains(field)
                            || Set.of("experiences", "other").contains(field)
                            || extended
                                    && LlmExtractionV2Definition.EXTENDED_FIELDS.contains(field),
                    422,
                    "INVALID_RESULT");
            issues.add(new Issue(code, field, List.of()));
        }
        boolean incomplete =
                !"success".equals(input.status())
                        || input.pages().stream()
                                .anyMatch(
                                        p ->
                                                List.of("failed", "not_processed")
                                                        .contains(p.status()));
        String reason =
                input.legacy()
                        ? "LEGACY_UNPAGED"
                        : !List.of("success", "partial").contains(input.status())
                                ? "OCR_UNUSABLE"
                                : input.pages().stream().noneMatch(p -> "ok".equals(p.status()))
                                        ? "NO_OK_PAGES"
                                        : null;
        return new PersonalInfoMappingResult(
                3,
                input.id(),
                input.schemaVersion(),
                claim.configId(),
                claim.configRevision(),
                LlmExtractionDefinition.ENGINE_VERSION,
                "NEEDS_REVIEW",
                incomplete,
                reason,
                values,
                inputHash,
                input.documentId(),
                input.profileRevision(),
                definition.revision(),
                "none",
                experiences,
                issues,
                personal);
    }

    private Extended verifyExtended(
            Extraction input,
            JsonNode node,
            LlmExtractionV2Definition definition,
            int experiences,
            List<Issue> issues) {
        exact(node, LlmExtractionV2Definition.EXTENDED_FIELDS);
        // Validate every shape before value filtering, including disabled or truncated collections.
        for (String field : LlmExtractionV2Definition.EXTENDED_FIELDS) {
            JsonNode rows = node.path(field);
            require(rows.isArray() && rows.size() <= 300, 422, "INVALID_RESULT");
            for (JsonNode row : rows) extendedShape(field, row);
        }
        return new Extended(
                items(
                        node,
                        "products",
                        definition,
                        issues,
                        row -> product(input, row, experiences, issues)),
                items(
                        node,
                        "skills",
                        definition,
                        issues,
                        row ->
                                new Skill(
                                        row.path("name").asString(), extendedEvidence(input, row))),
                items(node, "education", definition, issues, row -> education(input, row)),
                items(
                        node,
                        "languages",
                        definition,
                        issues,
                        row ->
                                new Language(
                                        row.path("language").asString(),
                                        nullable(row.path("level")),
                                        extendedEvidence(input, row))),
                items(node, "certificates", definition, issues, row -> certificate(input, row)));
    }

    private static void extendedShape(String field, JsonNode row) {
        Set<String> fields =
                switch (field) {
                    case "products" -> Set.of("experience", "name", "client", "domain", "evidence");
                    case "skills" -> Set.of("name", "evidence");
                    case "education" ->
                            Set.of("school", "degree", "major", "start", "end", "evidence");
                    case "languages" -> Set.of("language", "level", "evidence");
                    case "certificates" -> Set.of("name", "issuer", "year", "evidence");
                    default -> throw new IllegalArgumentException("Unknown extended field");
                };
        exact(row, fields);
        var evidenceKeys = new HashSet<String>();
        for (String key : fields) {
            if (key.equals("evidence")) continue;
            if (key.equals("experience")) {
                require(row.path(key).isIntegralNumber(), 422, "INVALID_RESULT");
                continue;
            }
            String value = nullable(row.path(key));
            if (key.equals("name") || key.equals("language"))
                require(value != null, 422, "INVALID_RESULT");
            if (value != null && !key.equals("domain")) evidenceKeys.add(key);
        }
        exact(row.path("evidence"), evidenceKeys);
        for (JsonNode span : row.path("evidence")) {
            exact(span, Set.of("page", "start", "end", "text"));
            for (String key : List.of("page", "start", "end"))
                require(span.path(key).isIntegralNumber(), 422, "INVALID_RESULT");
            string(span.path("text"));
        }
    }

    private static <T> List<T> items(
            JsonNode node,
            String field,
            LlmExtractionV2Definition definition,
            List<Issue> issues,
            Function<JsonNode, T> parse) {
        var config = definition.extended().get(field);
        if (!config.enabled()) {
            issues.add(new Issue("FIELD_DISABLED", field, List.of()));
            return List.of();
        }
        var accepted = new ArrayList<T>();
        boolean truncated = false;
        for (JsonNode row : node.path(field)) {
            if (accepted.size() == config.maxItems()) {
                // Every shape was checked above; discarded tail values must not produce issues.
                truncated = true;
                break;
            }
            try {
                accepted.add(parse.apply(row));
            } catch (MappingRemoteException invalid) {
                String code =
                        switch (invalid.getMessage()) {
                            case "INVALID_EVIDENCE" -> "EXTENDED_EVIDENCE_INVALID";
                            case "EXTENDED_DATE_INVALID" -> "EXTENDED_DATE_INVALID";
                            case "PRODUCT_EXPERIENCE_UNLINKED" -> "PRODUCT_EXPERIENCE_UNLINKED";
                            default -> "EXTENDED_VALUE_INVALID";
                        };
                issues.add(new Issue(code, field, List.of()));
            }
        }
        if (truncated) issues.add(new Issue("EXTENDED_TRUNCATED", field, List.of()));
        return List.copyOf(accepted);
    }

    private static Map<String, Evidence> extendedEvidence(Extraction input, JsonNode row) {
        var result = new TreeMap<String, Evidence>();
        for (String field : row.path("evidence").propertyNames()) {
            String value = row.path(field).asString();
            require(!value.isBlank(), 422, "INVALID_RESULT");
            result.put(
                    field,
                    evidence(
                            input,
                            row.path("evidence").path(field),
                            Set.of("start", "end").contains(field) ? null : value));
        }
        return result;
    }

    private static Product product(
            Extraction input, JsonNode row, int experiences, List<Issue> issues) {
        JsonNode index = row.path("experience");
        require(
                index.canConvertToInt() && index.asInt() >= 0 && index.asInt() < experiences,
                422,
                "PRODUCT_EXPERIENCE_UNLINKED");
        var evidence = extendedEvidence(input, row);
        String domain = nullable(row.path("domain"));
        var parsed = DomainLabels.parse(domain);
        if (domain != null && parsed.isEmpty()) {
            issues.add(new Issue("PRODUCT_DOMAIN_INVALID", "products", List.of()));
            domain = null;
        }
        return new Product(
                "llm-" + (index.asInt() + 1),
                row.path("name").asString(),
                nullable(row.path("client")),
                domain,
                parsed.map(DomainLabels.Domain::code).orElse(null),
                parsed.map(DomainLabels.Domain::otherLabel).orElse(null),
                evidence);
    }

    private static Education education(Extraction input, JsonNode row) {
        require(
                !row.path("school").isNull() || !row.path("degree").isNull(),
                422,
                "INVALID_RESULT");
        PartialDate start, end;
        try {
            start = date(nullable(row.path("start")), 1950);
            end = date(nullable(row.path("end")), 1950);
            require(
                    start == null || end == null || !start.earliest().isAfter(end.latest()),
                    422,
                    "INVALID_RESULT");
        } catch (MappingRemoteException invalid) {
            throw new MappingRemoteException(422, "EXTENDED_DATE_INVALID");
        }
        return new Education(
                nullable(row.path("school")),
                nullable(row.path("degree")),
                nullable(row.path("major")),
                start,
                end,
                extendedEvidence(input, row));
    }

    private static Certificate certificate(Extraction input, JsonNode row) {
        String year = nullable(row.path("year"));
        require(
                year == null
                        || year.matches("[0-9]{4}")
                                && Integer.parseInt(year) >= 1950
                                && Integer.parseInt(year) <= 2100,
                422,
                "EXTENDED_DATE_INVALID");
        return new Certificate(
                row.path("name").asString(),
                nullable(row.path("issuer")),
                year == null ? null : Integer.valueOf(year),
                extendedEvidence(input, row));
    }

    static Evidence evidence(Extraction input, JsonNode node, String value) {
        exact(node, Set.of("page", "start", "end", "text"));
        for (String key : List.of("page", "start", "end"))
            require(
                    node.path(key).isIntegralNumber() && node.path(key).canConvertToInt(),
                    422,
                    "INVALID_EVIDENCE");
        int page = node.path("page").asInt(),
                start = node.path("start").asInt(),
                end = node.path("end").asInt();
        require(node.path("text").isString(), 422, "INVALID_EVIDENCE");
        String text = node.path("text").asString();
        String raw =
                input.pages().stream()
                        .filter(p -> p.number() == page)
                        .map(p -> p.rawText() == null ? "" : p.rawText())
                        .findFirst()
                        .orElse(null);
        require(
                raw != null
                        && start >= 0
                        && start < end
                        && end <= raw.codePointCount(0, raw.length()),
                422,
                "INVALID_EVIDENCE");
        require(
                text.equals(
                        raw.substring(
                                raw.offsetByCodePoints(0, start), raw.offsetByCodePoints(0, end))),
                422,
                "INVALID_EVIDENCE");
        require(
                value == null || !value.isBlank() && whitespace(value).equals(whitespace(text)),
                422,
                "INVALID_EVIDENCE");
        return new Evidence(input.id(), page, start, end, text);
    }

    static String whitespace(String value) {
        return value.replaceAll("(?U)\\s+", " ").strip();
    }

    // Birth dates may carry a day; experience periods stay YYYY/YYYY-MM only (see date()).
    private static void birthDate(String value) {
        require(
                value.matches("[0-9]{4}(?:-(?:0[1-9]|1[0-2])(?:-[0-9]{2})?)?"),
                422,
                "INVALID_RESULT");
        if (value.length() < 10) {
            date(value, 1900);
            return;
        }
        int year = Integer.parseInt(value.substring(0, 4));
        require(year >= 1900 && year <= 2100, 422, "INVALID_RESULT");
        boolean valid = true;
        try {
            LocalDate.of(
                    year,
                    Integer.parseInt(value.substring(5, 7)),
                    Integer.parseInt(value.substring(8)));
        } catch (DateTimeException e) {
            valid = false;
        }
        require(valid, 422, "INVALID_RESULT");
    }

    private static PartialDate date(String value, int minimum) {
        if (value == null) return null;
        require(value.matches("[0-9]{4}(?:-(?:0[1-9]|1[0-2]))?"), 422, "INVALID_RESULT");
        int year = Integer.parseInt(value.substring(0, 4));
        require(year >= minimum && year <= 2100, 422, "INVALID_RESULT");
        return new PartialDate(
                year,
                value.length() == 4 ? null : Integer.valueOf(value.substring(5)),
                null,
                value.length() == 4 ? "YEAR" : "MONTH");
    }
}
