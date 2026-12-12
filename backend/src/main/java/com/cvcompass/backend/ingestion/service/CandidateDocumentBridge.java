package com.cvcompass.backend.ingestion.service;

import com.cvcompass.backend.ingestion.candidateapi.CandidateDocuments;
import com.cvcompass.backend.ingestion.candidateapi.DocumentSource;
import com.cvcompass.backend.ingestion.repository.CandidateDocumentRepository;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class CandidateDocumentBridge implements CandidateDocuments {
    private final CandidateDocumentRepository repository;

    public CandidateDocumentBridge(CandidateDocumentRepository repository) {
        this.repository = repository;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public boolean attach(long documentId, long candidateId) {
        return repository.attach(documentId, candidateId);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public long lockAndResolve(long documentId) {
        var rows = repository.lockCandidate(documentId);
        if (rows.isEmpty()) throw new IllegalArgumentException("INVALID_DOCUMENT_SOURCE");
        Long existing = rows.getFirst().candidateId();
        if (existing != null) return existing;
        long id = repository.createCandidate();
        repository.resolve(id, documentId);
        return id;
    }

    public boolean valid(long documentId) {
        return repository.valid(documentId);
    }

    public DocumentSource source(long documentId) {
        return repository.source(documentId);
    }

    public Map<Long, DocumentSource> sources(Collection<Long> documentIds) {
        return documentIds.isEmpty() ? Map.of() : repository.sources(documentIds);
    }

    public List<Document> list(long candidateId) {
        return repository.list(candidateId);
    }

    public Map<Long, String> firstFilenames(Collection<Long> candidateIds) {
        return candidateIds.isEmpty() ? Map.of() : repository.firstFilenames(candidateIds);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void lock(long documentId) {
        repository.lock(documentId);
    }
}
