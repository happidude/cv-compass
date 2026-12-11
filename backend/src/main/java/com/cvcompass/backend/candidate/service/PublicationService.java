package com.cvcompass.backend.candidate.service;

import com.cvcompass.backend.candidate.dto.ExperienceRow;
import com.cvcompass.backend.candidate.dto.PublicationPolicy;
import com.cvcompass.backend.candidate.events.CandidateChanged;
import com.cvcompass.backend.candidate.mapper.CandidateValueMapper;
import com.cvcompass.backend.candidate.mapping.ExperienceKey;
import com.cvcompass.backend.candidate.mapping.PersonalInfoMapper;
import com.cvcompass.backend.candidate.mapping.TemplateItems;
import com.cvcompass.backend.candidate.repository.CandidateProfileRepository;
import com.cvcompass.backend.candidate.repository.PublicationRepository;
import com.cvcompass.backend.ingestion.candidateapi.CandidateDocuments;
import com.cvcompass.backend.mapping.api.CompletedMappings;
import com.cvcompass.backend.web.OperationalLog;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Objects;
import java.util.UUID;
import org.slf4j.event.Level;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

@Service
public class PublicationService {
    private final ApplicationEventPublisher events;
    private final PublicationRepository publications;
    private final CandidateProfileRepository repository;
    private final CompletedMappings mappings;
    private final CandidateDocuments documents;
    private final CandidateQueryService queries;
    private final CandidateRevisionService revisions;
    private final CandidateExperienceService experiences;
    private final ExtendedPublication extended;
    private final ObjectMapper json;
    private final PublicationPolicy policy;

    public PublicationService(
            PublicationRepository publications,
            CandidateProfileRepository repository,
            CompletedMappings mappings,
            CandidateDocuments documents,
            CandidateQueryService queries,
            CandidateRevisionService revisions,
            CandidateExperienceService experiences,
            ExtendedPublication extended,
            ObjectMapper json,
            PublicationPolicy policy,
            ApplicationEventPublisher events) {
        this.events = events;
        this.publications = publications;
        this.repository = repository;
        this.mappings = mappings;
        this.documents = documents;
        this.queries = queries;
        this.revisions = revisions;
        this.experiences = experiences;
        this.extended = extended;
        this.json = json;
        this.policy = policy;
    }

    @Transactional
    public boolean publish(long resultId) {
        var result = mappings.read(resultId).orElse(null);
        if (result == null) return false;
        // Same-document row lock serializes identity resolution, order checks and publication.
        if (!documents.valid(result.documentId())) return false;
        // Serialize skipped rows too, and replay ledger entries without reassessing their body.
        documents.lock(result.documentId());
        if (publications.exists(resultId)) return false;
        var mapping = mappings.publishable(result).orElse(null);
        if (mapping == null) {
            publications.ledger(
                    result,
                    null,
                    "SKIPPED",
                    mappings.supportsPublicationVersion(result)
                            ? "INVALID_MAPPING_ENVELOPE"
                            : "UNSUPPORTED_MAPPING_VERSION");
            logPublication(
                    result,
                    "SKIPPED",
                    mappings.supportsPublicationVersion(result)
                            ? "INVALID_MAPPING_ENVELOPE"
                            : "UNSUPPORTED_MAPPING_VERSION");
            return true;
        }
        var body = json.readTree(result.body());
        boolean v3 = mapping.personalInfo();
        var template = mapping.schemaVersion() >= 5 ? body.path("template") : null;
        var extendedBody =
                mapping.schemaVersion() >= 4
                        ? template == null
                                ? body.path("extended")
                                : ExtendedPublication.withTemplate(body.path("extended"), template)
                        : null;
        // Objective and hometown follow the personal-field rules, so they join personalInfo here.
        var personalBody = template == null ? body : TemplateItems.withPersonal(body, template);
        boolean referencesOnRequest = TemplateItems.referencesOnRequest(template);
        var personal =
                PersonalInfoMapper.patch(
                        personalBody, json.createObjectNode(), mapping.canonicalPersonalValues());
        boolean usable =
                "NEEDS_REVIEW".equals(result.quality())
                        && body.path("documentId").asLong() == result.documentId()
                        && body.path("extractionId").asLong() == result.extractionId()
                        && body.path("experiences").isArray()
                        && (!body.path("experiences").isEmpty()
                                || (v3 && !personal.isEmpty())
                                || referencesOnRequest
                                || ExtendedPublication.hasItems(extendedBody));
        if (!usable) {
            publications.ledger(result, null, "SKIPPED", skipReason(result, body));
            logPublication(result, "SKIPPED", skipReason(result, body));
            return true;
        }
        boolean stale = publications.stale(result);
        if (stale) {
            publications.ledger(result, null, "SUPERSEDED");
            logPublication(result, "SKIPPED", "SUPERSEDED");
            return true;
        }
        long id = documents.lockAndResolve(result.documentId());
        publications.ensureProfile(id);
        long version = revisions.lock(id);
        var before = queries.detail(id);
        boolean initial = repository.experienceCount(id) == 0 && version == 0;
        boolean sameDocument = publications.publishedDocument(id, result.documentId());
        boolean directPolicy = policy.direct(documents.source(result.documentId()));
        var rows = publications.experienceRows(id);
        var documentExperiences =
                before.experiences().stream()
                        .filter(e -> java.util.Objects.equals(e.documentId(), result.documentId()))
                        .toList();
        boolean replaceExperiences =
                sameDocument && publications.canReplaceMappedExperiences(id, result.documentId());
        boolean replaceBasic =
                "UNVERIFIED".equals(before.basicState())
                        && "MAPPING".equals(before.basicOrigin())
                        && (sameDocument || initial && before.basic().isEmpty());
        var patch =
                v3
                        ? PersonalInfoMapper.patch(
                                personalBody, before.basic(), mapping.canonicalPersonalValues())
                        : json.createObjectNode();
        boolean direct =
                initial
                        || replaceExperiences
                                && (!documentExperiences.isEmpty()
                                        || !body.path("experiences").isEmpty())
                        || replaceBasic && !patch.isEmpty();
        var superseded =
                rows.stream()
                        .filter(
                                row ->
                                        (directPolicy || replaceExperiences)
                                                && !row.deleted()
                                                && !row.protectedRow()
                                                && Objects.equals(
                                                        row.documentId(), result.documentId()))
                        .toList();
        var inserted = new ArrayList<JsonNode>();
        var proposed = new ArrayList<JsonNode>();
        var tombstones = new HashSet<ExperienceKey>();
        var protectedKeys = new HashSet<ExperienceKey>();
        var proposalKeys = new HashSet<ExperienceKey>();
        if (!directPolicy && !initial && !replaceExperiences)
            proposalKeys.addAll(publications.openExperienceKeys(id));
        for (var row : rows) {
            if (row.hrDeleted()) tombstones.add(ExperienceKey.of(row));
            if (!row.deleted()) {
                proposalKeys.add(ExperienceKey.of(row));
                if (row.protectedRow() && Objects.equals(row.documentId(), result.documentId()))
                    protectedKeys.add(ExperienceKey.of(row));
            }
        }
        // DIRECT only: keys the previous result of this document produced without an unprotected
        // active row were handled by HR (confirmed, edited or deleted); never re-add them.
        var handledKeys = new HashSet<ExperienceKey>();
        var previous = publications.previousResultId(result.documentId(), result.id());
        if (directPolicy && previous.isPresent()) {
            var active = new HashSet<ExperienceKey>();
            for (var row : rows)
                if (!row.deleted()
                        && !row.protectedRow()
                        && Objects.equals(row.documentId(), result.documentId()))
                    active.add(ExperienceKey.of(row));
            var earlier = mappings.read(previous.getAsLong()).orElse(null);
            if (earlier != null)
                for (var experience : json.readTree(earlier.body()).path("experiences")) {
                    var key = ExperienceKey.of(experience);
                    if (!active.contains(key)) handledKeys.add(key);
                }
        }
        int suppressed = 0;
        for (var experience : body.path("experiences")) {
            var key = ExperienceKey.of(experience);
            if (tombstones.contains(key)) {
                suppressed++;
                continue;
            }
            if (handledKeys.contains(key)) continue;
            if (directPolicy || initial || replaceExperiences) {
                if (directPolicy && protectedKeys.contains(key)) continue;
                inserted.add(experience);
            } else if (proposalKeys.add(key)) {
                proposed.add(experience);
            }
        }
        direct |= directPolicy && (!superseded.isEmpty() || !inserted.isEmpty());
        var extendedPlan =
                extended.plan(
                        id,
                        result.documentId(),
                        extendedBody,
                        directPolicy,
                        initial || sameDocument);
        direct |= extendedPlan.direct();
        suppressed += extendedPlan.suppressed();
        // Proposals reference the publication ledger, so persist it before any proposal rows.
        boolean published = direct || directPolicy;
        publications.ledger(result, id, published ? "PUBLISHED" : "PROPOSED");
        logPublication(result, published ? "PUBLISHED" : "PROPOSED", null);
        if (suppressed > 0) logSuppressed(result, suppressed);
        for (var row : superseded) publications.supersedeMappedExperience(row.id());
        var positions = new HashMap<String, UUID>();
        for (var experience : inserted) {
            var position =
                    experiences.insertExperience(
                            id,
                            experience,
                            "UNVERIFIED",
                            "MAPPING",
                            result.documentId(),
                            result.id());
            if (experience.path("localId").isString())
                positions.put(experience.path("localId").asString(), position);
        }
        var products = ExtendedPublication.productsByPosition(extendedBody);
        for (var experience : proposed)
            publications.propose(
                    UUID.randomUUID(), id, result, extended.embed(experience, products));
        if (extendedBody != null)
            extended.apply(
                    id,
                    result,
                    extendedPlan,
                    extendedBody,
                    positions,
                    superseded.stream().map(ExperienceRow::id).toList());
        boolean changed =
                !superseded.isEmpty()
                        || !inserted.isEmpty()
                        || !proposed.isEmpty()
                        || extendedPlan.changed();
        // A flag the profile already has is not news: no proposal, metadata or revision for it.
        // HR's own decision on the flag (either way) is never overridden by a later publish.
        boolean flagByUser = PersonalInfoMapper.flagOwnedByUser(before.extensions());
        boolean newFlag =
                referencesOnRequest && !flagByUser && !repository.referencesOnRequestEnabled(id);
        if (v3 && (!patch.isEmpty() || newFlag)) {
            var metadata =
                    PersonalInfoMapper.metadata(personalBody, result.documentId(), result.id());
            boolean flagDirect = newFlag && patch.isEmpty() && directPolicy;
            if (replaceBasic && !patch.isEmpty()) {
                var merged = PersonalInfoMapper.merge(before.basic(), patch);
                repository.mappedBasic(
                        id,
                        merged,
                        new CandidateValueMapper().basic(merged),
                        "UNVERIFIED",
                        "MAPPING",
                        PersonalInfoMapper.extensions(
                                before.extensions(),
                                metadata,
                                metadata.path("fields").propertyNames().stream()
                                        .filter(
                                                name ->
                                                        !flagByUser
                                                                || !name.equals(
                                                                        "referencesOnRequest"))
                                        .toList(),
                                false));
                if (newFlag) repository.referencesOnRequest(id);
                changed = true;
            } else if (flagDirect) {
                // The flag only counts as a change (revision, event) when it really flips.
                if (repository.referencesOnRequest(id)) {
                    repository.personalExtensions(
                            id,
                            PersonalInfoMapper.extensions(
                                    before.extensions(),
                                    metadata,
                                    java.util.List.of("referencesOnRequest"),
                                    false));
                    changed = true;
                }
            } else {
                // The flag rides along with its personal proposal; ACCEPT sets it.
                var data = json.createObjectNode();
                data.set("patch", patch);
                data.set("metadata", metadata);
                if (newFlag) data.put("referencesOnRequest", true);
                changed |= publications.proposePersonal(id, result, data);
            }
        }
        if (!changed) return true;
        publications.extensions(
                id,
                json.createObjectNode()
                        .put("schemaVersion", 1)
                        .set("mapping", template == null ? body : withIssues(body, template))
                        .toString());
        revisions.revision(id, version, "SYSTEM", "PUBLISH_MAPPING", before, queries.detail(id));
        events.publishEvent(new CandidateChanged(id));
        return true;
    }

    /** Stored mapping body with codes of template values dropped or only partly normalized. */
    private JsonNode withIssues(JsonNode body, JsonNode template) {
        var copy = (ObjectNode) body.deepCopy();
        if (copy.path("issues").isArray())
            TemplateItems.issues(template).forEach(((ArrayNode) copy.path("issues"))::add);
        return copy;
    }

    private void logPublication(CompletedMappings.Result result, String status, String code) {
        var context = new HashMap<String, Object>();
        context.put("documentId", result.documentId());
        Long jobId = mappings.jobId(result.id());
        if (jobId != null) context.put("jobId", jobId);
        context.put("status", status);
        OperationalLog.committed(
                Level.INFO, OperationalLog.Event.CANDIDATE_PUBLICATION_RECORDED, code, context);
    }

    private void logSuppressed(CompletedMappings.Result result, int count) {
        var context = new HashMap<String, Object>();
        context.put("documentId", result.documentId());
        Long jobId = mappings.jobId(result.id());
        if (jobId != null) context.put("jobId", jobId);
        context.put("count", count);
        OperationalLog.committed(
                Level.INFO,
                OperationalLog.Event.CANDIDATE_PUBLICATION_RECORDED,
                "SUPPRESSED_DELETED",
                context);
    }

    private static String skipReason(
            CompletedMappings.Result result, tools.jackson.databind.JsonNode body) {
        if (!"NEEDS_REVIEW".equals(result.quality())) return "UNSUPPORTED_MAPPING_QUALITY";
        if (body.path("documentId").asLong() != result.documentId()
                || body.path("extractionId").asLong() != result.extractionId())
            return "MAPPING_SOURCE_MISMATCH";
        if (!body.path("experiences").isArray()) return "INVALID_MAPPING_ENVELOPE";
        return "NO_USABLE_FIELDS";
    }
}
