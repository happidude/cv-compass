package com.cvcompass.backend.ingestion.api;

/**
 * SQL predicates over {@code INGESTION.EXTRACTIONS} owned by ingestion, so other modules do not
 * spell ingestion tables themselves. Each takes the alias of an extractions row in the caller's
 * query. The OCR-job predicate matches the partial index {@code UQ_OCR_ACTIVE_DOCUMENT}.
 */
public final class OcrExtractionEligibility {
    private OcrExtractionEligibility() {}

    /** A newer extraction of the same document exists. */
    public static String superseded(String alias) {
        return """
                EXISTS (SELECT 1 FROM "INGESTION"."EXTRACTIONS" newer
                  WHERE newer."CV_DOCUMENT_ID"=%1$s."CV_DOCUMENT_ID" AND newer."ID">%1$s."ID")
                """
                .formatted(alias);
    }

    /** The document has a new-protocol OCR job that is still pending or processing. */
    public static String documentOcrActive(String alias) {
        return """
                EXISTS (SELECT 1 FROM "INGESTION"."PROCESSING_JOBS" ocr
                  WHERE ocr."CV_DOCUMENT_ID"=%1$s."CV_DOCUMENT_ID" AND ocr."PROFILE_REVISION" IS NOT NULL
                  AND ocr."STATUS" IN ('PENDING','PROCESSING'))
                """
                .formatted(alias);
    }

    /** Latest extraction of its document and the document is not being OCR'd again. */
    public static String mappable(String alias) {
        return "NOT " + superseded(alias) + " AND NOT " + documentOcrActive(alias);
    }
}
