package com.cvcompass.backend.candidate.service;

import com.cvcompass.backend.candidate.dto.ExtendedDraft;
import com.cvcompass.backend.candidate.dto.ExtendedPlan;
import com.cvcompass.backend.candidate.dto.ExtendedPlan.SectionPlan;
import com.cvcompass.backend.candidate.dto.ExtendedSection;
import com.cvcompass.backend.candidate.dto.ExtendedStoredRow;
import com.cvcompass.backend.candidate.dto.Proposal;
import com.cvcompass.backend.candidate.exception.CandidateFailure;
import com.cvcompass.backend.candidate.mapping.ExtendedItems;
import com.cvcompass.backend.candidate.mapping.TemplateItems;
import com.cvcompass.backend.candidate.repository.ExtendedWriteRepository;
import com.cvcompass.backend.mapping.api.CompletedMappings;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

/** Publishes the envelope-4 {@code extended} block under the source policy (p-v3 U2/U4/U5). */
@Service
public class ExtendedPublication {
    private static final List<ExtendedSection> KEYED =
            List.of(
                    ExtendedSection.SKILLS,
                    ExtendedSection.EDUCATION,
                    ExtendedSection.LANGUAGES,
                    ExtendedSection.CERTIFICATES,
                    ExtendedSection.REFERENCES,
                    ExtendedSection.ACHIEVEMENTS,
                    ExtendedSection.SALARIES,
                    ExtendedSection.LINKS);
    private static final List<ExtendedSection> TEMPLATE =
            List.of(
                    ExtendedSection.REFERENCES,
                    ExtendedSection.ACHIEVEMENTS,
                    ExtendedSection.SALARIES,
                    ExtendedSection.LINKS);
    private static final ExtendedPlan NONE = new ExtendedPlan(List.of(), 0);
    private final ExtendedWriteRepository repository;
    private final ObjectMapper json;

    public ExtendedPublication(ExtendedWriteRepository repository, ObjectMapper json) {
        this.repository = repository;
        this.json = json;
    }

    /**
     * Decides, without writing, what each section does. {@code replaceable} is true for the first
     * publication or a republish of an already published document (REVIEW policy).
     */
    public ExtendedPlan plan(
            long candidateId,
            long documentId,
            JsonNode extended,
            boolean directPolicy,
            boolean replaceable) {
        if (extended == null || !extended.isObject()) return NONE;
        var sections = new ArrayList<SectionPlan>();
        int suppressed = 0;
        for (var section : KEYED) {
            // Template sections exist only in envelope 5; an older body must not supersede them.
            if (TEMPLATE.contains(section) && !extended.has(section.body)) continue;
            var items = ExtendedItems.parse(section, extended.path(section.body));
            var rows = repository.rows(section, candidateId);
            var tombstones = keys(rows, ExtendedStoredRow::hrDeleted);
            var own =
                    rows.stream().filter(r -> Objects.equals(r.documentId(), documentId)).toList();
            int before = items.size();
            items = items.stream().filter(i -> !tombstones.contains(i.key())).toList();
            suppressed += before - items.size();
            boolean ownProtected = own.stream().anyMatch(ExtendedStoredRow::protectedRow);
            if (directPolicy || replaceable && !ownProtected) {
                var protectedKeys = keys(own, r -> r.protectedRow() && !r.deleted());
                var old = own.stream().filter(r -> !r.deleted() && !r.protectedRow()).toList();
                var fresh = items.stream().filter(i -> !protectedKeys.contains(i.key())).toList();
                if (!old.isEmpty() || !fresh.isEmpty())
                    sections.add(
                            new SectionPlan(
                                    section,
                                    old.stream().map(ExtendedStoredRow::id).toList(),
                                    fresh,
                                    List.of()));
            } else {
                var active = keys(rows, r -> !r.deleted());
                var fresh = items.stream().filter(i -> !active.contains(i.key())).toList();
                boolean open =
                        repository.openProposals(candidateId, section).stream()
                                .anyMatch(
                                        data ->
                                                keysOf(
                                                                ExtendedItems.parse(
                                                                        section,
                                                                        json.readTree(data)
                                                                                .path("items")))
                                                        .equals(keysOf(fresh)));
                if (!fresh.isEmpty() && !open)
                    sections.add(new SectionPlan(section, List.of(), List.of(), fresh));
            }
        }
        return new ExtendedPlan(sections, suppressed);
    }

    /** Writes a plan; {@code positions} maps body localId to the experience row it was inserted as. */
    public void apply(
            long candidateId,
            CompletedMappings.Result result,
            ExtendedPlan plan,
            JsonNode extended,
            Map<String, UUID> positions,
            List<UUID> supersededPositions) {
        repository.supersede(ExtendedSection.PRODUCTS, supersededPositions);
        for (var s : plan.sections()) {
            repository.supersede(s.section(), s.supersede());
            for (var item : s.insert())
                repository.insert(
                        s.section(),
                        candidateId,
                        item,
                        "UNVERIFIED",
                        result.documentId(),
                        result.id(),
                        null);
            if (!s.propose().isEmpty()) {
                var data = json.createObjectNode().put("section", s.section().body);
                var array = data.putArray("items");
                s.propose().forEach(i -> array.add(i.node()));
                repository.proposeExtended(candidateId, result.id(), result.documentId(), data);
            }
        }
        var products = productsByPosition(extended);
        positions.forEach(
                (localId, position) ->
                        insertProducts(
                                candidateId,
                                position,
                                products.getOrDefault(localId, List.of()),
                                "UNVERIFIED",
                                result.documentId(),
                                result.id()));
    }

    /** Envelope 5: the {@code extended} block plus the template list sections as extended ones. */
    public static JsonNode withTemplate(JsonNode extended, JsonNode template) {
        if (!template.isObject()) return extended;
        var merged =
                extended != null && extended.isObject()
                        ? (ObjectNode) extended.deepCopy()
                        : new ObjectMapper().createObjectNode();
        merged.setAll(TemplateItems.sections(template));
        return merged;
    }

    public static boolean hasItems(JsonNode extended) {
        return extended != null
                && java.util.Arrays.stream(ExtendedSection.values())
                        .anyMatch(
                                s ->
                                        s != ExtendedSection.PRODUCTS
                                                && extended.path(s.body).isArray()
                                                && !extended.path(s.body).isEmpty());
    }

    /** Embeds the position's products in a proposed experience so they follow its decision. */
    public JsonNode embed(JsonNode experience, Map<String, List<JsonNode>> products) {
        var own = products.get(experience.path("localId").asString(""));
        if (own == null || own.isEmpty()) return experience;
        var copy = (ObjectNode) experience.deepCopy();
        copy.putArray("products").addAll(own);
        return copy;
    }

    /** Products of the body grouped by the {@code experienceLocalId} of their position. */
    public static Map<String, List<JsonNode>> productsByPosition(JsonNode extended) {
        var grouped = new HashMap<String, List<JsonNode>>();
        if (extended != null && extended.path("products").isArray())
            for (var product : extended.path("products"))
                if (product.path("experienceLocalId").isString())
                    grouped.computeIfAbsent(
                                    product.path("experienceLocalId").asString(),
                                    k -> new ArrayList<>())
                            .add(product);
        return grouped;
    }

    public void insertProducts(
            long candidateId,
            UUID position,
            List<JsonNode> products,
            String state,
            long documentId,
            long resultId) {
        var array = json.createArrayNode();
        products.forEach(array::add);
        for (var item : ExtendedItems.parse(ExtendedSection.PRODUCTS, array))
            repository.insert(
                    ExtendedSection.PRODUCTS,
                    candidateId,
                    item,
                    state,
                    documentId,
                    resultId,
                    position);
    }

    /** ACCEPT of an EXTENDED proposal: confirmed rows, skipping keys already active in the document. */
    public void accept(long candidateId, Proposal proposal) {
        var section = ExtendedSection.of(proposal.data().path("section").asString()).orElse(null);
        if (section == null || !KEYED.contains(section))
            throw new CandidateFailure(400, "VALIDATION_ERROR");
        var existing =
                keys(
                        repository.rows(section, candidateId),
                        r -> !r.deleted() && Objects.equals(r.documentId(), proposal.documentId()));
        for (var item : ExtendedItems.parse(section, proposal.data().path("items")))
            if (existing.add(item.key()))
                repository.insert(
                        section,
                        candidateId,
                        item,
                        "CONFIRMED",
                        proposal.documentId(),
                        proposal.resultId(),
                        null);
    }

    private static Set<String> keys(
            List<ExtendedStoredRow> rows, java.util.function.Predicate<ExtendedStoredRow> filter) {
        return rows.stream()
                .filter(filter)
                .map(ExtendedStoredRow::key)
                .collect(Collectors.toCollection(HashSet::new));
    }

    private static Set<String> keysOf(List<ExtendedDraft> items) {
        return items.stream().map(ExtendedDraft::key).collect(Collectors.toSet());
    }
}
