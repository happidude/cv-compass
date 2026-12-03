package com.cvcompass.backend.search.dto;

public record Suggestion(
        String kind, Long id, String code, String label, String parentName, int candidateCount) {}
