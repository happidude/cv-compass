package com.cvcompass.backend.candidate.dto;

import tools.jackson.databind.JsonNode;

/** Province columns are derived from BASIC text and exposed read-only through {@code basic}. */
public record ProfileCore(
        long version,
        JsonNode basic,
        String basicState,
        String basicOrigin,
        JsonNode extensions,
        String hometownProvince,
        String locationProvince) {}
