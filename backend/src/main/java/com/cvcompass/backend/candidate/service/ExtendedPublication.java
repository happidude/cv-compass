package com.cvcompass.backend.candidate.service;

import com.cvcompass.backend.candidate.dto.Proposal;
import com.cvcompass.backend.candidate.exception.CandidateFailure;
import com.cvcompass.backend.candidate.mapping.ExtendedItems;
import com.cvcompass.backend.candidate.mapping.ExtendedItems.Item;
import com.cvcompass.backend.candidate.mapping.ExtendedItems.Section;
import com.cvcompass.backend.candidate.repository.ExtendedWriteRepository;
import com.cvcompass.backend.candidate.repository.ExtendedWriteRepository.Row;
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
    private static final List<Section> KEYED =
            List.of(Section.SKILLS, Section.EDUCATION, Section.LANGUAGES, Section.CERTIFICATES);
    private static final Plan NONE = new Plan(List.of(), 0);
    private final ExtendedWriteRepository repository;
    private final ObjectMapper json;

    public ExtendedPublication(ExtendedWriteRepository repository, ObjectMapper json) {
        this.repository = repository;
        this.json = json;
    }

    public record SectionPlan(
            Section section, List<Long> supersede, List<Item> insert, List<Item> propose) {}

    public record Plan(List<SectionPlan> sections, int suppressed) {
        /** True when rows are written directly, so the ledger says PUBLISHED. */
        public boolean direct() {
            return sections.stream()
                    .anyMatch(s -> !s.supersede().isEmpty() || !s.insert().isEmpty());
        }

        public boolean changed() {
            return direct() || sections.stream().anyMatch(s -> !s.propose().isEmpty());
        }
    }

    /**
     * Decides, without writing, what each section does. {@code replaceable} is true for the first
     * publication or a republish of an already published document (REVIEW policy).
     */
    public Plan plan(
            long candidateId,
            long documentId,
            JsonNode extended,
            boolean directPolicy,
            boolean replaceable) {
        if (extended == null || !extended.isObject()) return NONE;
        var sections = new ArrayList<SectionPlan>();
        int suppressed = 0;
        for (var section : KEYED) {
            var items = ExtendedItems.parse(section, extended.path(section.body));
            if (items.isEmpty()) continue;
            var rows = repository.rows(section, candidateId);
            var tombstones = keys(rows, Row::hrDeleted);
            var own =
                    rows.stream().filter(r -> Objects.equals(r.documentId(), documentId)).toList();
            int before = items.size();
            items = items.stream().filter(i -> !tombstones.contains(i.key())).toList();
            suppressed += before - items.size();
            boolean ownProtected = own.stream().anyMatch(Row::protectedRow);
            if (directPolicy || replaceable && !ownProtected) {
                var protectedKeys = keys(own, r -> r.protectedRow() && !r.deleted());
                var old = own.stream().filter(r -> !r.deleted() && !r.protectedRow()).toList();
                var fresh = items.stream().filter(i -> !protectedKeys.contains(i.key())).toList();
                // Identical content republished: keep the rows (and history) untouched.
                boolean same =
                        old.stream().map(Row::key).collect(Collectors.toSet()).equals(keysOf(fresh))
                                && old.size() == fresh.size();
                if (!same)
                    sections.add(
                            new SectionPlan(
                                    section, old.stream().map(Row::id).toList(), fresh, List.of()));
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
        return new Plan(sections, suppressed);
    }

    /** Writes a plan; {@code positions} maps body localId to the experience row it was inserted as. */
    public void apply(
            long candidateId,
            CompletedMappings.Result result,
            Plan plan,
            JsonNode extended,
            Map<String, UUID> positions,
            List<UUID> supersededPositions) {
        repository.supersede(Section.PRODUCTS, supersededPositions);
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

    public static boolean hasItems(JsonNode extended) {
        return extended != null
                && java.util.Arrays.stream(Section.values())
                        .anyMatch(
                                s ->
                                        extended.path(s.body).isArray()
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
        for (var item : ExtendedItems.parse(Section.PRODUCTS, array))
            repository.insert(
                    Section.PRODUCTS, candidateId, item, state, documentId, resultId, position);
    }

    /** ACCEPT of an EXTENDED proposal: confirmed rows, skipping keys already active in the document. */
    public void accept(long candidateId, Proposal proposal) {
        var section = Section.of(proposal.data().path("section").asString()).orElse(null);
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

    private static Set<String> keys(List<Row> rows, java.util.function.Predicate<Row> filter) {
        return rows.stream()
                .filter(filter)
                .map(Row::key)
                .collect(Collectors.toCollection(HashSet::new));
    }

    private static Set<String> keysOf(List<Item> items) {
        return items.stream().map(Item::key).collect(Collectors.toSet());
    }
}
