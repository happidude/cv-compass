package com.cvcompass.backend.candidate.service;

import com.cvcompass.backend.candidate.dto.Experience;
import com.cvcompass.backend.candidate.dto.ExperienceReadRow;
import com.cvcompass.backend.candidate.dto.Extended;
import com.cvcompass.backend.candidate.dto.ExtendedItem;
import com.cvcompass.backend.candidate.dto.Page;
import com.cvcompass.backend.candidate.dto.Profile;
import com.cvcompass.backend.candidate.dto.ProfileCore;
import com.cvcompass.backend.candidate.dto.Proposal;
import com.cvcompass.backend.candidate.dto.Summary;
import com.cvcompass.backend.candidate.dto.Template;
import com.cvcompass.backend.candidate.dto.TemplateSalaries;
import com.cvcompass.backend.candidate.exception.CandidateFailure;
import com.cvcompass.backend.candidate.mapping.SalaryParser;
import com.cvcompass.backend.candidate.repository.CandidateProfileRepository;
import com.cvcompass.backend.candidate.repository.ExtendedRepository;
import com.cvcompass.backend.ingestion.candidateapi.CandidateDocuments;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

@Service
public class CandidateQueryService {
    private final CandidateProfileRepository repository;
    private final ExtendedRepository extended;
    private final CandidateDocuments documents;
    private final CandidateExperienceTotals experienceTotals;

    public CandidateQueryService(
            CandidateProfileRepository repository,
            ExtendedRepository extended,
            CandidateDocuments documents,
            CandidateExperienceTotals experienceTotals) {
        this.repository = repository;
        this.extended = extended;
        this.documents = documents;
        this.experienceTotals = experienceTotals;
    }

    public Page list(Long before, int size) {
        if (size < 1 || size > 100 || before != null && before < 1)
            throw new CandidateFailure(400, "VALIDATION_ERROR");
        var rows = repository.list(before, size);
        boolean next = rows.size() > size;
        var page = rows.subList(0, Math.min(rows.size(), size));
        var filenames = documents.firstFilenames(page.stream().map(Summary::id).toList());
        var content =
                page.stream().map(row -> row.withSourceFilename(filenames.get(row.id()))).toList();
        return new Page(content, next, next ? content.getLast().id() : null);
    }

    public Profile detail(long id) {
        var rows = repository.detail(id);
        if (rows.isEmpty()) throw new CandidateFailure(404, "CANDIDATE_NOT_FOUND");
        var row = rows.getFirst();
        var experienceRows = repository.experiences(id);
        var linkedDocuments = documents.list(id);
        var groups = ExperienceGroups.group(experienceRows, linkedDocuments);
        var totals = experienceTotals.summarize(experienceRows, linkedDocuments);
        var experiences = experienceRows.stream().map(ExperienceReadRow::experience).toList();
        var extendedView =
                new Extended(
                        ExtendedGroups.products(extended.products(id), groups, linkedDocuments),
                        ExtendedGroups.merge(extended.skills(id), linkedDocuments),
                        ExtendedGroups.merge(extended.educations(id), linkedDocuments),
                        ExtendedGroups.merge(extended.languages(id), linkedDocuments),
                        ExtendedGroups.merge(extended.certificates(id), linkedDocuments));
        var templateView = template(id, linkedDocuments);
        var byDocument = documentSources(experiences, extendedView, templateView, linkedDocuments);
        // Basic has no document column: a mapped basic is IMPORT only when every linked document
        // is IMPORT, so a later UPLOAD (which may have supplied a value) is never hidden.
        String basicSource = basicSource(row.basicOrigin(), linkedDocuments, byDocument);
        boolean basicAutoApproved =
                "IMPORT".equals(basicSource) && "UNVERIFIED".equals(row.basicState());
        return new Profile(
                id,
                row.version(),
                basic(row),
                row.basicState(),
                row.basicOrigin(),
                row.extensions(),
                experiences.stream()
                        .map(e -> e.withDocumentSource(source(byDocument, e.documentId())))
                        .toList(),
                groups,
                linkedDocuments,
                totals,
                new Extended(
                        withSources(extendedView.products(), byDocument),
                        withSources(extendedView.skills(), byDocument),
                        withSources(extendedView.educations(), byDocument),
                        withSources(extendedView.languages(), byDocument),
                        withSources(extendedView.certificates(), byDocument)),
                new Template(
                        withSources(templateView.references(), byDocument),
                        templateView.referencesOnRequest(),
                        withSources(templateView.achievements(), byDocument),
                        new TemplateSalaries(
                                withSources(templateView.salaries().current(), byDocument),
                                withSources(templateView.salaries().expected(), byDocument)),
                        withSources(templateView.links(), byDocument)),
                basicSource,
                basicAutoApproved);
    }

    private static String basicSource(
            String origin, List<CandidateDocuments.Document> linked, Map<Long, String> byDocument) {
        if (!"MAPPING".equals(origin)) return null;
        var kinds =
                linked.stream()
                        .map(d -> byDocument.get(d.id()))
                        .filter(java.util.Objects::nonNull)
                        .toList();
        if (kinds.isEmpty()) return null;
        return kinds.contains("UPLOAD") ? "UPLOAD" : "IMPORT";
    }

    private static String source(Map<Long, String> byDocument, Long documentId) {
        return documentId == null ? null : byDocument.get(documentId);
    }

    private static List<ExtendedItem> withSources(
            List<ExtendedItem> items, Map<Long, String> byDocument) {
        return items.stream().map(i -> i.withDocumentSources(byDocument)).toList();
    }

    private static ExtendedItem withSources(ExtendedItem item, Map<Long, String> byDocument) {
        return item == null ? null : item.withDocumentSources(byDocument);
    }

    /** One batched lookup (no N+1) of IMPORT/UPLOAD for every document the profile references. */
    private Map<Long, String> documentSources(
            List<Experience> experiences,
            Extended extendedView,
            Template templateView,
            List<CandidateDocuments.Document> linkedDocuments) {
        var ids = new TreeSet<Long>();
        linkedDocuments.forEach(d -> ids.add(d.id()));
        experiences.forEach(e -> add(ids, e.documentId()));
        var items = new ArrayList<ExtendedItem>();
        items.addAll(extendedView.products());
        items.addAll(extendedView.skills());
        items.addAll(extendedView.educations());
        items.addAll(extendedView.languages());
        items.addAll(extendedView.certificates());
        items.addAll(templateView.references());
        items.addAll(templateView.achievements());
        items.addAll(templateView.links());
        if (templateView.salaries().current() != null) items.add(templateView.salaries().current());
        if (templateView.salaries().expected() != null)
            items.add(templateView.salaries().expected());
        for (var item : items) {
            add(ids, item.documentId());
            item.sources().forEach(s -> add(ids, s.documentId()));
        }
        var result = new HashMap<Long, String>();
        documents.sources(ids).forEach((k, v) -> result.put(k, v.name()));
        return result;
    }

    private static void add(Set<Long> ids, Long id) {
        if (id != null) ids.add(id);
    }

    /** BASIC plus the read-only province columns; the overlay is never written back. */
    private static JsonNode basic(ProfileCore row) {
        var basic = row.basic();
        if (!basic.isObject()) return basic;
        var copy = (ObjectNode) basic.deepCopy();
        if (row.hometownProvince() != null) copy.put("hometownProvince", row.hometownProvince());
        if (row.locationProvince() != null) copy.put("locationProvince", row.locationProvince());
        return copy;
    }

    private Template template(long id, List<CandidateDocuments.Document> linkedDocuments) {
        var salaries = ExtendedGroups.merge(extended.salaries(id), linkedDocuments);
        return new Template(
                ExtendedGroups.merge(extended.references(id), linkedDocuments),
                repository.referencesOnRequestEnabled(id),
                ExtendedGroups.merge(extended.achievements(id), linkedDocuments),
                new TemplateSalaries(salary(salaries, "CURRENT"), salary(salaries, "EXPECTED")),
                ExtendedGroups.merge(extended.links(id), linkedDocuments));
    }

    /**
     * Mapping rows (whatever their review state) are normalized only when the parser is sure (the publish-time
     * SALARY_UNPARSED condition); User-written rows count as normalized once an amount or the
     * negotiable flag is present.
     */
    private static boolean normalized(ExtendedItem item, Map<String, Object> values) {
        if ("MAPPING".equals(item.origin()))
            return SalaryParser.parse((String) values.get("raw")).complete();
        return values.get("minAmount") != null
                || values.get("maxAmount") != null
                || Boolean.TRUE.equals(values.get("negotiable"));
    }

    /**
     * Normalized means an amount or the negotiable flag survived parsing; a RAW-only row
     * (SALARY_UNPARSED at publish) reads as not normalized.
     */
    private static ExtendedItem salary(List<ExtendedItem> merged, String kind) {
        return merged.stream()
                .filter(item -> kind.equals(item.values().get("kind")))
                .findFirst()
                .map(
                        item -> {
                            var values = new LinkedHashMap<>(item.values());
                            values.put("normalized", normalized(item, values));
                            return new ExtendedItem(
                                    item.id(),
                                    item.state(),
                                    item.origin(),
                                    item.documentId(),
                                    item.resultId(),
                                    item.evidence(),
                                    values,
                                    item.sources(),
                                    item.documentSource());
                        })
                .orElse(null);
    }

    public List<Proposal> proposals(long id, Long ignored, int size) {
        requireExists(id);
        if (size < 1 || size > 100) throw new CandidateFailure(400, "VALIDATION_ERROR");
        return repository.proposals(id, size);
    }

    public void requireExists(long id) {
        if (!repository.exists(id)) throw new CandidateFailure(404, "CANDIDATE_NOT_FOUND");
    }
}
