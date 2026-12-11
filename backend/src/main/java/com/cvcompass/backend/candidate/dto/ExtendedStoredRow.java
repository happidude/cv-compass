package com.cvcompass.backend.candidate.dto;

/** {@code protectedRow}: HR touched it; {@code hrDeleted}: an HR tombstone. */
public record ExtendedStoredRow(
        long id,
        Long documentId,
        boolean deleted,
        boolean protectedRow,
        boolean hrDeleted,
        String key) {}
