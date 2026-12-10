package com.cvcompass.backend.candidate.dto;

import java.util.List;
import tools.jackson.databind.JsonNode;

/** {@code values} follow {@link ExtendedSection#columns}; {@code node} is the original body item. */
public record ExtendedDraft(String key, List<Object> values, JsonNode evidence, JsonNode node) {}
