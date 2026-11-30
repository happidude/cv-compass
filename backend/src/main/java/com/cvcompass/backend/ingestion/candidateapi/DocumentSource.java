package com.cvcompass.backend.ingestion.candidateapi;

/** Origin of a document: bulk/disk import (batch) versus a single upload. */
public enum DocumentSource {
    IMPORT,
    UPLOAD
}
