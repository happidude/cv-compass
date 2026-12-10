package com.cvcompass.backend.candidate.dto;

import java.util.List;
import java.util.UUID;
import tools.jackson.databind.JsonNode;

/**
 * Column values of one extended row in {@link ExtendedSection#columns} order. {@code evidence} is
 * null for freshly validated user input.
 */
public record ExtendedValues(List<Object> values, UUID experienceId, JsonNode evidence) {}
