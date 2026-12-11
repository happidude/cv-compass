package com.cvcompass.backend.candidate.dto;

import java.util.List;

public record ExtendedPlan(List<SectionPlan> sections, int suppressed) {
    public record SectionPlan(
            ExtendedSection section,
            List<Long> supersede,
            List<ExtendedDraft> insert,
            List<ExtendedDraft> propose) {}

    /** True when rows are written directly, so the ledger says PUBLISHED. */
    public boolean direct() {
        return sections.stream().anyMatch(s -> !s.supersede().isEmpty() || !s.insert().isEmpty());
    }

    public boolean changed() {
        return direct() || sections.stream().anyMatch(s -> !s.propose().isEmpty());
    }
}
