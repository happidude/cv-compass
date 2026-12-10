package com.cvcompass.backend.candidate.service;

import com.cvcompass.backend.candidate.dto.Profile;
import com.cvcompass.backend.candidate.events.CandidateChanged;
import com.cvcompass.backend.candidate.exception.CandidateFailure;
import com.cvcompass.backend.candidate.mapper.CandidateValueMapper;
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
                var patch = "EDIT".equals(decision) ? edited : proposal.data().path("patch");
                validator.validateBasic(patch);
                boolean flag = proposal.data().path("referencesOnRequest").asBoolean();
                var names = new ArrayList<String>();
                patch.propertyNames().forEach(names::add);
                if (flag) names.add("referencesOnRequest");
                var extensions =
                        PersonalInfoMapper.extensions(
                                before.extensions(),
                                proposal.data().path("metadata"),
                                names,
                                "EDIT".equals(decision));
                if (patch.isEmpty()) repository.personalExtensions(id, extensions);
                else {
                    var merged = PersonalInfoMapper.merge(before.basic(), patch);
                    repository.mappedBasic(
                            id,
                            merged,
                            new CandidateValueMapper().basic(merged),
                            "EDIT".equals(decision) ? "EDITED" : "CONFIRMED",
                            "EDIT".equals(decision) ? "USER" : "MAPPING",
                            extensions);
                }
                if (flag) repository.referencesOnRequest(id);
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
