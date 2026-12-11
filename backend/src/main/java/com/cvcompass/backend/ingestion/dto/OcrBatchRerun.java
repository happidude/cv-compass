package com.cvcompass.backend.ingestion.dto;

public record OcrBatchRerun(int selected, int queued, int skippedActive, int skippedNotAdmitted) {}
