package com.cvcompass.backend.candidate.service;

import com.cvcompass.backend.candidate.dto.Profile;
import com.cvcompass.backend.candidate.events.CandidateChanged;
import com.cvcompass.backend.candidate.exception.CandidateFailure;
import com.cvcompass.backend.candidate.mapper.CandidateValueMapper;
import com.cvcompass.backend.candidate.mapping.DerivedBasic;
import com.cvcompass.backend.candidate.mapping.PersonalInfoMapper;
import com.cvcompass.backend.candidate.repository.CandidateProfileRepository;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

@Service
public class CandidateReviewService {
    private final ApplicationEventPublisher events;
    private final CandidateProfileRepository repository;
    private final CandidateQueryService queries;
    private final CandidateRevisionService revisions;
    private final CandidateExperienceService experiences;
    private final CandidateValidator validator;
    private final ExtendedPublication extended;

    public CandidateReviewService(
            CandidateProfileRepository repository,
            CandidateQueryService queries,
            CandidateRevisionService revisions,
            CandidateExperienceService experiences,
            CandidateValidator validator,
            ExtendedPublication extended,
            ApplicationEventPublisher events) {
        this.events = events;
        this.repository = repository;
        this.queries = queries;
        this.revisions = revisions;
        this.experiences = experiences;
        this.validator = validator;
        this.extended = extended;
    }

    @Transactional
    public Profile decide(
            long id,
            long version,
            UUID proposalId,
            String decision,
            UUID target,
            JsonNode edited,
            String actor) {
        revisions.expected(id, version);
        var before = queries.detail(id);
        var rows = repository.lockProposal(id, proposalId);
        if (rows.isEmpty()) throw new CandidateFailure(409, "PROPOSAL_CLOSED");
        var proposal = rows.getFirst();
        if (!List.of("ACCEPT", "EDIT", "REJECT").contains(decision))
            throw new CandidateFailure(400, "VALIDATION_ERROR");
        if ("PERSONAL_INFO".equals(proposal.kind())) {
            if (target != null) throw new CandidateFailure(400, "VALIDATION_ERROR");
            if (!"REJECT".equals(decision)) {
                boolean edit = "EDIT".equals(decision);
                var proposed = proposal.data().path("patch");
                var patch = edit ? edited : proposed;
                boolean flag = proposal.data().path("referencesOnRequest").asBoolean();
                // An explicit value in an EDIT is HR's own decision on the flag.
                Boolean explicit = null;
                if (edit && edited != null && edited.isObject()) {
                    // A missing flag in the edit keeps the proposal's value; false drops it.
                    if (edited.has("referencesOnRequest")
                            && !edited.path("referencesOnRequest").isBoolean())
                        throw new CandidateFailure(400, "VALIDATION_ERROR");
                    if (edited.has("referencesOnRequest"))
                        explicit = edited.path("referencesOnRequest").asBoolean();
                    var copy = (ObjectNode) edited.deepCopy();
                    copy.remove("referencesOnRequest");
                    patch = copy;
                }
                // A flag HR already decided is not turned on by a stale proposal.
                flag =
                        explicit == null
                                && flag
                                && !PersonalInfoMapper.flagOwnedByUser(before.extensions());
                patch = DerivedBasic.strip(patch);
                validator.validateBasic(patch);
                var kept = new ArrayList<String>();
                var changed = new ArrayList<String>();
                for (String name : patch.propertyNames())
                    if (!edit
                            || patch.get(name).isString()
                                    && PersonalInfoMapper.same(
                                            name, proposed.path(name), patch.get(name).asString()))
                        kept.add(name);
                    else changed.add(name);
                if (flag) kept.add("referencesOnRequest");
                var metadata = proposal.data().path("metadata");
                var extensions =
                        PersonalInfoMapper.extensions(before.extensions(), metadata, kept, false);
                // Only fields HR really changed are marked as user-edited.
                if (!changed.isEmpty())
                    extensions = PersonalInfoMapper.extensions(extensions, metadata, changed, true);
                if (explicit != null)
                    extensions =
                            PersonalInfoMapper.extensions(
                                    extensions,
                                    metadata,
                                    java.util.List.of("referencesOnRequest"),
                                    true);
                if (patch.isEmpty()) repository.personalExtensions(id, extensions);
                else {
                    var merged = PersonalInfoMapper.merge(before.basic(), patch);
                    repository.mappedBasic(
                            id,
                            merged,
                            new CandidateValueMapper().basic(merged),
                            edit ? "EDITED" : "CONFIRMED",
                            edit ? "USER" : "MAPPING",
                            extensions);
                }
                if (flag) repository.referencesOnRequest(id);
                if (explicit != null) repository.setReferencesOnRequest(id, explicit);
            }
        } else if ("EXTENDED".equals(proposal.kind())) {
            if (target != null || "EDIT".equals(decision))
                throw new CandidateFailure(400, "VALIDATION_ERROR");
            if ("ACCEPT".equals(decision)) extended.accept(id, proposal);
        } else if (!"REJECT".equals(decision)) {
            // Only a non-empty edited array keeps the proposal products; [] or null drops them.
            boolean editedKeepsProducts =
                    edited != null
                            && edited.path("products").isArray()
                            && !edited.path("products").isEmpty();
            if (edited != null && edited.has("products")) {
                // Never persist HR-edited product values as mapping data; the original ones are
                // reused.
                edited = edited.deepCopy();
                ((ObjectNode) edited).remove("products");
            }
            var old =
                    target == null
                            ? null
                            : before.experiences().stream()
                                    .filter(e -> e.id().equals(target))
                                    .findFirst()
                                    .orElseThrow(
                                            () ->
                                                    new CandidateFailure(
                                                            404, "EXPERIENCE_NOT_FOUND"));
            var data = "EDIT".equals(decision) ? validator.userExperience(edited) : proposal.data();
            if (data.has("products")) {
                var clean = (ObjectNode) data.deepCopy();
                clean.remove("products");
                data = clean;
            }
            if ("ACCEPT".equals(decision)
                    && old != null
                    && old.data().path("countInTotal").isBoolean()) {
                var replacement = (ObjectNode) data.deepCopy();
                replacement.set("countInTotal", old.data().get("countInTotal"));
                data = replacement;
            }
            String origin = "EDIT".equals(decision) ? "USER" : "MAPPING";
            String state = "EDIT".equals(decision) ? "EDITED" : "CONFIRMED";
            UUID position;
            if (old == null)
                position =
                        experiences.insertExperience(
                                id,
                                data,
                                state,
                                origin,
                                "EDIT".equals(decision) ? null : proposal.documentId(),
                                "EDIT".equals(decision) ? null : proposal.resultId());
            else {
                position = old.id();
                experiences.updateExperience(
                        old.id(),
                        data,
                        state,
                        origin,
                        "EDIT".equals(decision) ? null : proposal.documentId(),
                        "EDIT".equals(decision) ? null : proposal.resultId());
            }
            if (("ACCEPT".equals(decision) || editedKeepsProducts)
                    && proposal.data().path("products").isArray()) {
                var products = new ArrayList<JsonNode>();
                proposal.data().path("products").forEach(products::add);
                extended.insertProducts(
                        id,
                        position,
                        products,
                        "UNVERIFIED",
                        proposal.documentId(),
                        proposal.resultId());
            }
        }
        repository.decide(proposalId, decision, actor);
        revisions.revision(
                id,
                version,
                actor,
                decision + "_PROPOSAL",
                Map.of("profile", before, "proposal", proposal),
                Map.of(
                        "profile",
                        queries.detail(id),
                        "proposalId",
                        proposalId,
                        "decision",
                        decision));
        events.publishEvent(new CandidateChanged(id));
        return queries.detail(id);
    }
}
