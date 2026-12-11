package com.cvcompass.backend.candidate.dto;

import java.util.List;

public record Extended(
        List<ExtendedItem> products,
        List<ExtendedItem> skills,
        List<ExtendedItem> educations,
        List<ExtendedItem> languages,
        List<ExtendedItem> certificates) {}
