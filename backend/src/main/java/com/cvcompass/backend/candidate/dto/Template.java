package com.cvcompass.backend.candidate.dto;

import java.util.List;

/** Template-derived read view (tf-plan section 7); items use the merged {@link ExtendedItem} shape. */
public record Template(
        List<ExtendedItem> references,
        boolean referencesOnRequest,
        List<ExtendedItem> achievements,
        TemplateSalaries salaries,
        List<ExtendedItem> links) {}
