package com.cvcompass.backend.search.dto;

import com.cvcompass.backend.search.exception.SearchFailure;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Base64;
import java.util.HexFormat;

/**
 * Keyset position. {@code kinds} and {@code groupKinds} order the PARTIAL rank (rank 3) and are 0
 * for every other rank.
 */
public record SearchV2Cursor(
        int rank,
        boolean viaReference,
        int kinds,
        int groupKinds,
        BigDecimal score,
        long candidateId,
        String query) {
    public SearchV2Cursor(
            int rank, boolean viaReference, BigDecimal score, long candidateId, String query) {
        this(rank, viaReference, 0, 0, score, candidateId, query);
    }

    public String encode() {
        return Base64.getUrlEncoder()
                .withoutPadding()
                .encodeToString(
                        (rank
                                        + ":"
                                        + (viaReference ? 1 : 0)
                                        + ":"
                                        + kinds
                                        + ":"
                                        + groupKinds
                                        + ":"
                                        + score.setScale(6).toPlainString()
                                        + ":"
                                        + candidateId
                                        + ":"
                                        + query)
                                .getBytes(StandardCharsets.US_ASCII));
    }

    public static String fingerprint(CandidateSearchV2Request request) {
        // Record text binds the cursor to the DSL without storing search text in it.
        // Changing the record shape may invalidate old cursors with 400; this is acceptable.
        try {
            return HexFormat.of()
                    .formatHex(
                            MessageDigest.getInstance("SHA-256")
                                    .digest(
                                            (request.position().toString() + request.filters())
                                                    .getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    public static SearchV2Cursor decode(CandidateSearchV2Request request) {
        String encoded = request.cursor();
        if (encoded == null) return null;
        try {
            if (encoded.length() > 160) throw new IllegalArgumentException();
            String value =
                    new String(Base64.getUrlDecoder().decode(encoded), StandardCharsets.US_ASCII);
            if (!value.matches("[1-5]:[01]:[0-5]:[0-5]:[01]\\.[0-9]{6}:[1-9][0-9]*:[0-9a-f]{64}"))
                throw new IllegalArgumentException();
            String[] parts = value.split(":");
            var cursor =
                    new SearchV2Cursor(
                            Integer.parseInt(parts[0]),
                            parts[1].equals("1"),
                            Integer.parseInt(parts[2]),
                            Integer.parseInt(parts[3]),
                            new BigDecimal(parts[4]),
                            Long.parseLong(parts[5]),
                            parts[6]);
            // The hometown bonus (at most 0.5, see SearchV2Properties) can lift a score above 1.
            if (cursor.score().compareTo(new BigDecimal("1.5")) > 0
                    || !cursor.encode().equals(encoded)
                    || !cursor.query().equals(fingerprint(request)))
                throw new IllegalArgumentException();
            return cursor;
        } catch (IllegalArgumentException failure) {
            throw new SearchFailure("cursor", "Invalid cursor for this query");
        }
    }
}
