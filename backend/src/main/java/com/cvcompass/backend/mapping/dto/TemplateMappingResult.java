package com.cvcompass.backend.mapping.dto;

import com.cvcompass.backend.mapping.dto.ExperienceMappingResult.Experience;
import com.cvcompass.backend.mapping.dto.ExperienceMappingResult.Issue;
import com.cvcompass.backend.mapping.dto.ExtendedMappingResult.Extended;
import com.cvcompass.backend.mapping.dto.MappingResult.Evidence;
import com.cvcompass.backend.mapping.dto.MappingResult.Value;
import com.cvcompass.backend.mapping.dto.PersonalInfoMappingResult.PersonalField;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/** Envelope 5 = envelope 4 plus verbatim template values; normalization happens at publish. */
public record TemplateMappingResult(
        int schemaVersion,
        long extractionId,
        String ocrSchemaVersion,
        long configId,
        String configRevision,
        String engineVersion,
        String quality,
        boolean incompleteSource,
        String reason,
        List<Value> values,
        String inputSha256,
        long documentId,
        String profileRevision,
        String rulesRevision,
        String taxonomyRevision,
        List<Experience> experiences,
        List<Issue> issues,
        Map<String, PersonalField> personalInfo,
        Extended extended,
        Template template)
        implements MappingOutcome {
    public TemplateMappingResult {
        if (schemaVersion != 5
                || !LlmExtractionV3Definition.ENGINE_VERSION.equals(engineVersion)
                || extended == null
                || template == null) throw new IllegalArgumentException("Invalid template result");
        // Reuse the envelope 4 invariants (personal-field and gender rules) on the shared part.
        var base =
                new ExtendedMappingResult(
                        4,
                        extractionId,
                        ocrSchemaVersion,
                        configId,
                        configRevision,
                        LlmExtractionV2Definition.ENGINE_VERSION,
                        quality,
                        incompleteSource,
                        reason,
                        values,
                        inputSha256,
                        documentId,
                        profileRevision,
                        rulesRevision,
                        taxonomyRevision,
                        experiences,
                        issues,
                        personalInfo,
                        extended);
        values = base.values();
        experiences = base.experiences();
        issues = base.issues();
        personalInfo = base.personalInfo();
    }

    public record Template(
            TextSpans objective,
            Text hometown,
            List<Reference> references,
            Evidence referencesOnRequest,
            List<Achievement> achievements,
            Salary salary,
            List<Link> links) {
        public Template {
            references = List.copyOf(references);
            achievements = List.copyOf(achievements);
            links = List.copyOf(links);
        }
    }

    public record TextSpans(String value, List<Evidence> evidence) {
        public TextSpans {
            evidence = List.copyOf(evidence);
        }
    }

    public record Text(String value, Evidence evidence) {}

    public record Reference(
            String name,
            String title,
            String company,
            String relation,
            String email,
            String phone,
            Evidence span,
            Map<String, Evidence> evidence) {
        public Reference {
            evidence = stable(evidence);
        }
    }

    public record Achievement(
            String kind,
            String name,
            String organization,
            Integer year,
            Map<String, Evidence> evidence) {
        public Achievement {
            evidence = stable(evidence);
        }
    }

    public record Salary(Text current, Text expected) {}

    /** TEXT links carry a text span; ANNOTATION links point at the OCR link by page and index. */
    public record Link(String url, String source, Evidence evidence, Annotation annotation) {}

    public record Annotation(long extractionId, int page, int index, String text) {}

    private static Map<String, Evidence> stable(Map<String, Evidence> evidence) {
        return Collections.unmodifiableMap(new TreeMap<>(evidence));
    }
}
