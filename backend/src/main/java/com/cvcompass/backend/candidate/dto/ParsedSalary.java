package com.cvcompass.backend.candidate.dto;

import java.math.BigDecimal;

/** Result of deterministic salary normalization; {@code complete=false} means some part was uncertain. */
public record ParsedSalary(
        BigDecimal min,
        BigDecimal max,
        String currency,
        String period,
        String taxBasis,
        boolean negotiable,
        boolean complete) {}
