package com.cvcompass.backend.candidate.dto;

import com.cvcompass.backend.ingestion.candidateapi.DocumentSource;

/** Publication policy by document source; implemented by configuration so services stay config-free. */
@FunctionalInterface
public interface PublicationPolicy {
    /** True when experiences from this source are published directly instead of proposed. */
    boolean direct(DocumentSource source);
}
