package com.cvcompass.backend.search.config;

import java.time.Clock;

/** Module-owned wrapper avoids registering another framework Clock bean. */
public record SearchClock(Clock clock) {}
