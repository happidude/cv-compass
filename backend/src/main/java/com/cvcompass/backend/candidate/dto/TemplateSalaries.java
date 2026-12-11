package com.cvcompass.backend.candidate.dto;

/** Merged salary per kind; null when the candidate has none of that kind. */
public record TemplateSalaries(ExtendedItem current, ExtendedItem expected) {}
