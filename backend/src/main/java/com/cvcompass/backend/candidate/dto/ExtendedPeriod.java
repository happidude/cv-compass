package com.cvcompass.backend.candidate.dto;

import java.time.LocalDate;

/** A validated education start/end: first day of the stated year or month. */
public record ExtendedPeriod(LocalDate date, String precision) {}
