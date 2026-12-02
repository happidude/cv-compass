package com.cvcompass.backend;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class SearchQualityMetricsTests {
    @Test
    void handCalculatedGradedRankingUsesFixedPrecisionDenominator() {
        // DCG = 1 + 3/log2(4) = 2.5; IDCG = 3 + 1/log2(3) + 1/log2(4).
        var scores =
                SearchQualityMetrics.measure(
                        List.of("b", "trap", "a"), Map.of("a", 2, "b", 1, "c", 1), List.of("trap"));
        assertThat(scores.p10()).isEqualTo(0.2);
        assertThat(scores.ndcg10()).isCloseTo(2.5 / 4.130929753571458, within(1e-12));
        assertThat(scores.recall30()).isCloseTo(2.0 / 3, within(1e-12));
        assertThat(scores.crossMatches()).isEqualTo(1);
    }

    @Test
    void cutoffsIncludeRanksTenAndThirtyButExcludeTheNextRank() {
        var ranked = new ArrayList<String>();
        for (int rank = 1; rank <= 31; rank++) ranked.add("p" + rank);
        var scores =
                SearchQualityMetrics.measure(
                        ranked,
                        Map.of("p10", 2, "p11", 1, "p30", 1, "p31", 2),
                        List.of("p30", "p31"));
        // Only rank 10 contributes to DCG; ideal relevance is [2,2,1,1].
        assertThat(scores.p10()).isEqualTo(0.1);
        assertThat(scores.ndcg10())
                .isCloseTo((3 / 3.4594316186372973) / 5.823465818787765, within(1e-12));
        assertThat(scores.recall30()).isEqualTo(0.75);
        assertThat(scores.crossMatches()).isEqualTo(1);
    }

    @Test
    void emptyJudgmentsAndEmptyResultsHaveZeroScores() {
        assertThat(SearchQualityMetrics.measure(List.of(), Map.of("a", 2), List.of()))
                .isEqualTo(new SearchQualityMetrics.Scores(0, 0, 0, 0));
        assertThat(SearchQualityMetrics.measure(List.of("a"), Map.of(), List.of()))
                .isEqualTo(new SearchQualityMetrics.Scores(0, 0, 0, 0));
    }

    @Test
    void idealRankingTruncatesIdealGainAtTenAndCountsProfilesOnce() {
        var ranked = new ArrayList<String>();
        var relevant = new java.util.HashMap<String, Integer>();
        for (int i = 0; i < 12; i++) {
            ranked.add("p" + i);
            relevant.put("p" + i, 2);
        }
        assertThat(SearchQualityMetrics.measure(ranked, relevant, List.of()))
                .isEqualTo(new SearchQualityMetrics.Scores(1, 1, 1, 0));
        var repeated =
                SearchQualityMetrics.measure(
                        List.of("a", "a", "trap", "trap"), Map.of("a", 2), List.of("trap"));
        assertThat(repeated).isEqualTo(new SearchQualityMetrics.Scores(0.1, 1, 1, 1));
    }
}
