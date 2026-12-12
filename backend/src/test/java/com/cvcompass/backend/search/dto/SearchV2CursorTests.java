package com.cvcompass.backend.search.dto;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.cvcompass.backend.search.exception.SearchFailure;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

class SearchV2CursorTests {
    private final ObjectMapper json = new ObjectMapper();

    @Test
    void roundTripsEveryRankAndBindsCriteriaButAllowsAnotherPageSize() {
        var request = request(null, 2, "one");
        for (int rank = 1; rank <= 5; rank++) {
            var cursor =
                    new SearchV2Cursor(
                            rank,
                            rank % 2 == 0,
                            rank == 3 ? 3 : 0,
                            rank == 3 ? 2 : 0,
                            new BigDecimal("0.700000"),
                            Long.MAX_VALUE,
                            SearchV2Cursor.fingerprint(request));
            assertThat(SearchV2Cursor.decode(request(cursor.encode(), 5, "one"))).isEqualTo(cursor);
        }
        assertThat(SearchV2Cursor.decode(request)).isNull();
    }

    @Test
    void rejectsInvalidEncodingRangesPrecisionOverflowAndQueryChanges() {
        var request = request(null, 2, "one");
        String hash = SearchV2Cursor.fingerprint(request);
        for (String value :
                new String[] {
                    "0:0:0:0:0.000000:1:",
                    "6:0:0:0:0.000000:1:",
                    "1:2:0:0:0.000000:1:",
                    "1:0:6:0:0.000000:1:",
                    "1:0:0:6:0.000000:1:",
                    "1:0:0:0:1.500001:1:",
                    "1:0:0:0:-0.000001:1:",
                    "1:0:0:0:0.5:1:",
                    "1:0:0:0:0.000000:0:",
                    "1:0:0:0:0.000000:9223372036854775808:",
                    "1:0:0.000000:1:"
                }) {
            String encoded =
                    Base64.getUrlEncoder()
                            .withoutPadding()
                            .encodeToString((value + hash).getBytes(StandardCharsets.US_ASCII));
            assertThatThrownBy(() -> SearchV2Cursor.decode(request(encoded, 2, "one")))
                    .isInstanceOf(SearchFailure.class);
        }
        String valid = new SearchV2Cursor(1, false, BigDecimal.ZERO, 1, hash).encode();
        for (String invalid : new String[] {"", "!", "eA", valid + "=", "a".repeat(161)}) {
            assertThatThrownBy(() -> SearchV2Cursor.decode(request(invalid, 2, "one")))
                    .isInstanceOf(SearchFailure.class);
        }
        assertThatThrownBy(() -> SearchV2Cursor.decode(request(valid, 2, "two")))
                .isInstanceOf(SearchFailure.class);
    }

    private CandidateSearchV2Request request(String cursor, int limit, String text) {
        var base =
                CandidateSearchV2Request.from(
                        json.readTree("{\"position\":{\"freeText\":[\"" + text + "\"]}}"));
        return new CandidateSearchV2Request(base.position(), base.filters(), limit, cursor);
    }
}
