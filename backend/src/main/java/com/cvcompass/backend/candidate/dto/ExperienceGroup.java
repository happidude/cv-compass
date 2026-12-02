package com.cvcompass.backend.candidate.dto;

import java.util.List;
import java.util.UUID;

public record ExperienceGroup(UUID representativeId, List<Source> sources) {
    public record Source(UUID experienceId, Long documentId, String state, String origin) {}
}
