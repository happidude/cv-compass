package com.cvcompass.backend.candidate.service;

import com.cvcompass.backend.candidate.catalogapi.CatalogLinks;
import com.cvcompass.backend.candidate.repository.CandidateProfileRepository;
import com.cvcompass.backend.candidate.repository.CatalogLinkRepository;
import com.cvcompass.backend.ingestion.candidateapi.CandidateDocuments;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;

@Service
public class CatalogLinksService implements CatalogLinks {
    private final CatalogLinkRepository repository;
    private final CandidateProfileRepository profiles;
    private final CandidateDocuments documents;

    public CatalogLinksService(
            CatalogLinkRepository repository,
            CandidateProfileRepository profiles,
            CandidateDocuments documents) {
        this.repository = repository;
        this.profiles = profiles;
        this.documents = documents;
    }

    @Override
    public List<ExperienceLink> experiences(long candidateId) {
        return repository.experiences(candidateId);
    }

    @Override
    public List<ExperienceLink> representativeExperiences(long candidateId) {
        var rows =
                repository.experiences(candidateId).stream()
                        .collect(Collectors.toMap(ExperienceLink::id, row -> row));
        return ExperienceGroups.group(
                        profiles.experiences(candidateId), documents.list(candidateId))
                .stream()
                .map(group -> rows.get(group.representativeId()))
                .toList();
    }

    @Override
    public Optional<ProfileLink> profile(long candidateId) {
        return repository.profile(candidateId);
    }

    @Override
    public List<ExperienceGroupLink> experienceGroups(long candidateId) {
        var rows =
                repository.experiences(candidateId).stream()
                        .collect(Collectors.toMap(ExperienceLink::id, row -> row));
        return ExperienceGroups.group(
                        profiles.experiences(candidateId), documents.list(candidateId))
                .stream()
                .flatMap(
                        group ->
                                group.sources().stream()
                                        .filter(source -> rows.containsKey(source.experienceId()))
                                        .map(
                                                source -> {
                                                    var row = rows.get(source.experienceId());
                                                    return new ExperienceGroupLink(
                                                            row.id(),
                                                            group.representativeId(),
                                                            row.titleRaw(),
                                                            row.companyRaw());
                                                }))
                .toList();
    }

    @Override
    public Optional<List<String>> languageCodes(long candidateId) {
        return repository.languageCodes(candidateId);
    }

    @Override
    public Optional<IndexProfile> lockIndexProfile(long candidateId) {
        return repository.lockIndexProfile(candidateId);
    }

    @Override
    public void metrics(long candidateId, ProfileLink metrics) {
        repository.metrics(candidateId, metrics);
    }

    @Override
    public long lastCandidateId() {
        return repository.lastCandidateId();
    }

    @Override
    public List<Long> indexCandidates(long after, long through, int limit) {
        return repository.indexCandidates(after, through, limit);
    }

    @Override
    public boolean normalize(long candidateId, UUID experienceId, Normalization normalization) {
        return repository.normalize(candidateId, experienceId, normalization);
    }
}
