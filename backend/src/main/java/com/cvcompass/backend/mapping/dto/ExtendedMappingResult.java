package com.cvcompass.backend.mapping.dto;

import com.cvcompass.backend.mapping.dto.ExperienceMappingResult.Experience;
import com.cvcompass.backend.mapping.dto.ExperienceMappingResult.Issue;
import com.cvcompass.backend.mapping.dto.ExperienceMappingResult.PartialDate;
import com.cvcompass.backend.mapping.dto.MappingResult.Evidence;
import com.cvcompass.backend.mapping.dto.MappingResult.Value;
import com.cvcompass.backend.mapping.dto.PersonalInfoMappingResult.PersonalField;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

public record ExtendedMappingResult(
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
        Extended extended)
        implements MappingOutcome {
    public ExtendedMappingResult {
        if (schemaVersion != 4
                || !LlmExtractionV2Definition.ENGINE_VERSION.equals(engineVersion)
                || extended == null) throw new IllegalArgumentException("Invalid extended result");
        // Reuse v3 personal-field and gender invariants without widening its engine gate.
        var core =
                new PersonalInfoMappingResult(
                        3,
                        extractionId,
                        ocrSchemaVersion,
                        configId,
                        configRevision,
                        LlmExtractionDefinition.ENGINE_VERSION,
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
                        personalInfo);
        values = core.values();
        experiences = core.experiences();
        issues = core.issues();
        personalInfo = core.personalInfo();
    }

    public record Extended(
            List<Product> products,
            List<Skill> skills,
            List<Education> education,
            List<Language> languages,
            List<Certificate> certificates) {
        public Extended {
            products = List.copyOf(products);
            skills = List.copyOf(skills);
            education = List.copyOf(education);
            languages = List.copyOf(languages);
            certificates = List.copyOf(certificates);
        }
    }

    public record Product(
            String experienceLocalId,
            String name,
            String client,
            String domainRaw,
            String domainCode,
            String domainOtherLabel,
            Map<String, Evidence> evidence) {
        public Product {
            evidence = stable(evidence);
        }
    }

    public record Skill(String name, Map<String, Evidence> evidence) {
        public Skill {
            evidence = stable(evidence);
        }
    }

    public record Education(
            String school,
            String degree,
            String major,
            PartialDate start,
            PartialDate end,
            Map<String, Evidence> evidence) {
        public Education {
            evidence = stable(evidence);
        }
    }

    public record Language(String language, String level, Map<String, Evidence> evidence) {
        public Language {
            evidence = stable(evidence);
        }
    }

    public record Certificate(
            String name, String issuer, Integer year, Map<String, Evidence> evidence) {
        public Certificate {
            evidence = stable(evidence);
        }
    }

    private static Map<String, Evidence> stable(Map<String, Evidence> evidence) {
        return Collections.unmodifiableMap(new TreeMap<>(evidence));
    }
}
