package com.cvcompass.backend.candidate.service;

import com.cvcompass.backend.candidate.dto.ExtendedItem;
import com.cvcompass.backend.candidate.dto.ExtendedSection;
import com.cvcompass.backend.candidate.dto.ExtendedValues;
import com.cvcompass.backend.candidate.dto.Profile;
import com.cvcompass.backend.candidate.events.CandidateChanged;
import com.cvcompass.backend.candidate.exception.CandidateFailure;
import com.cvcompass.backend.candidate.mapping.ExtendedKeys;
import com.cvcompass.backend.candidate.repository.ExtendedEditRepository;
import com.cvcompass.backend.candidate.repository.ExtendedWriteRepository;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

/** HR edits of products, skills, educations, languages and certificates. */
@Service
public class ExtendedEditService {
    /** URL section to table section and the singular used in HISTORY actions. */
    private static final Map<String, ExtendedSection> SECTIONS =
            Map.of(
                    "products", ExtendedSection.PRODUCTS,
                    "skills", ExtendedSection.SKILLS,
                    "educations", ExtendedSection.EDUCATION,
                    "languages", ExtendedSection.LANGUAGES,
                    "certificates", ExtendedSection.CERTIFICATES,
                    "references", ExtendedSection.REFERENCES,
                    "achievements", ExtendedSection.ACHIEVEMENTS,
                    "salaries", ExtendedSection.SALARIES,
                    "links", ExtendedSection.LINKS);

    private final ApplicationEventPublisher events;
    private final ExtendedEditRepository repository;
    private final ExtendedWriteRepository keys;
    private final CandidateQueryService queries;
    private final CandidateRevisionService revisions;

    public ExtendedEditService(
            ApplicationEventPublisher events,
            ExtendedEditRepository repository,
            ExtendedWriteRepository keys,
            CandidateQueryService queries,
            CandidateRevisionService revisions) {
        this.events = events;
        this.repository = repository;
        this.keys = keys;
        this.queries = queries;
        this.revisions = revisions;
    }

    @Transactional
    public Profile edit(
            long id,
            long version,
            String sectionName,
            Long itemId,
            JsonNode data,
            String operation,
            String actor) {
        var section = SECTIONS.get(sectionName);
        if (section == null) throw new CandidateFailure(404, "SECTION_NOT_FOUND");
        revisions.expected(id, version);
        var before = queries.detail(id);
        switch (operation) {
            case "DELETE" -> {
                if (itemId == null) throw new CandidateFailure(400, "VALIDATION_ERROR");
                // A merged item stands for every row of its group, so all of them get tombstoned.
                var group = group(before, section, itemId);
                for (long row : group) found(repository.delete(section, id, row));
            }
            case "CONFIRM" -> {
                if (itemId == null) throw new CandidateFailure(400, "VALIDATION_ERROR");
                found(repository.confirm(section, id, itemId));
            }
            case "SAVE" -> {
                var clean = ExtendedEditValidator.validate(section, data);
                if (section == ExtendedSection.PRODUCTS
                        && before.experiences().stream()
                                .noneMatch(e -> e.id().equals(clean.experienceId())))
                    throw new CandidateFailure(404, "EXPERIENCE_NOT_FOUND");
                if (itemId != null && repository.find(section, id, itemId).isEmpty())
                    throw new CandidateFailure(404, "ITEM_NOT_FOUND");
                // REFERENCES has no unique index in V21, so its section key is checked here.
                if (section == ExtendedSection.REFERENCES) duplicateReference(id, itemId, clean);
                try {
                    if (itemId == null) repository.insert(section, id, clean);
                    else save(section, id, itemId, clean);
                } catch (DuplicateKeyException e) {
                    // The transaction rolls back with this exception, so no savepoint is needed.
                    throw new CandidateFailure(409, "DUPLICATE_VALUE");
                }
            }
            default -> throw new CandidateFailure(400, "VALIDATION_ERROR");
        }
        revisions.revision(
                id,
                version,
                actor,
                operation + "_" + singular(section),
                before,
                queries.detail(id));
        events.publishEvent(new CandidateChanged(id));
        return queries.detail(id);
    }

    /** 409 when another live row of the same document scope (null = manual) has the same key. */
    private void duplicateReference(long id, Long itemId, ExtendedValues clean) {
        var key =
                ExtendedKeys.reference(
                        (String) clean.values().get(1),
                        (String) clean.values().get(3),
                        (String) clean.values().get(5),
                        (String) clean.values().get(8),
                        (String) clean.values().get(9));
        var rows = keys.rows(ExtendedSection.REFERENCES, id);
        Long scope = null;
        for (var r : rows) if (itemId != null && r.id() == itemId) scope = r.documentId();
        final Long ownScope = scope;
        boolean clash =
                rows.stream()
                        .anyMatch(
                                r ->
                                        !r.deleted()
                                                && (itemId == null || r.id() != itemId)
                                                && Objects.equals(r.documentId(), ownScope)
                                                && r.key().equals(key));
        if (clash) throw new CandidateFailure(409, "DUPLICATE_VALUE");
    }

    private void save(ExtendedSection section, long id, long itemId, ExtendedValues clean) {
        var stored =
                repository
                        .find(section, id, itemId)
                        .orElseThrow(() -> new CandidateFailure(404, "ITEM_NOT_FOUND"));
        var evidence = (ObjectNode) stored.evidence().deepCopy();
        // Evidence belongs to the text the parser saw, so a changed field loses it.
        ExtendedEditValidator.fields(section)
                .forEach(
                        (field, columns) -> {
                            boolean changed =
                                    columns.stream()
                                            .map(section.columns::indexOf)
                                            .anyMatch(
                                                    i ->
                                                            !Objects.toString(
                                                                            stored.values().get(i))
                                                                    .equals(
                                                                            Objects.toString(
                                                                                    clean.values()
                                                                                            .get(
                                                                                                    i))));
                            if (!changed) return;
                            evidence.remove(field);
                        });
        repository.update(
                section,
                itemId,
                new ExtendedValues(clean.values(), clean.experienceId(), evidence));
    }

    private static List<Long> group(Profile profile, ExtendedSection section, long itemId) {
        var extended = profile.extended();
        var template = profile.template();
        var items =
                switch (section) {
                    case REFERENCES -> template.references();
                    case ACHIEVEMENTS -> template.achievements();
                    case LINKS -> template.links();
                    case SALARIES ->
                            java.util.stream.Stream.of(
                                            template.salaries().current(),
                                            template.salaries().expected())
                                    .filter(Objects::nonNull)
                                    .toList();
                    case PRODUCTS -> extended.products();
                    case SKILLS -> extended.skills();
                    case EDUCATION -> extended.educations();
                    case LANGUAGES -> extended.languages();
                    case CERTIFICATES -> extended.certificates();
                };
        return items.stream()
                .filter(i -> i.sources().stream().anyMatch(s -> s.id() == itemId))
                .findFirst()
                .map(i -> i.sources().stream().map(ExtendedItem.Source::id).toList())
                .orElseThrow(() -> new CandidateFailure(404, "ITEM_NOT_FOUND"));
    }

    private static void found(int updated) {
        if (updated == 0) throw new CandidateFailure(404, "ITEM_NOT_FOUND");
    }

    private static String singular(ExtendedSection section) {
        return switch (section) {
            case PRODUCTS -> "PRODUCT";
            case SKILLS -> "SKILL";
            case EDUCATION -> "EDUCATION";
            case LANGUAGES -> "LANGUAGE";
            case CERTIFICATES -> "CERTIFICATE";
            case REFERENCES -> "REFERENCE";
            case ACHIEVEMENTS -> "ACHIEVEMENT";
            case SALARIES -> "SALARY";
            case LINKS -> "LINK";
        };
    }
}
