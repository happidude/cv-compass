package com.cvcompass.backend;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class SearchQualityComparisonTests {
    @Test
    void meansAllowSeedVariationButNoNegativeMargin() {
        var baseline = measurement(.7, .9, .8, 5);
        var runs = new java.util.ArrayList<>(baseline.core());
        runs.set(0, new SearchQualityEvaluation.Average(.7, .89, .8, 0));
        for (int i = 1; i < 10; i++) {
            runs.set(i, new SearchQualityEvaluation.Average(.7, .91, .8, 0));
        }
        var v2 = new SearchQualityEvaluation.Measurement(runs, runs, Map.of());
        assertThatCode(() -> SearchQualityEvaluation.assertV2Wins(baseline, v2, List.of()))
                .doesNotThrowAnyException();
    }

    @Test
    void anyMetricRegressionInEitherSubsetOrCrossMatchFails() {
        var baseline = measurement(.7, .9, .8, 5);
        for (var worse :
                List.of(
                        measurement(.69, .95, .9, 0),
                        measurement(.8, .89, .9, 0),
                        measurement(.8, .95, .79, 0),
                        measurement(.8, .95, .9, 1))) {
            for (boolean core : List.of(true, false)) {
                var good = measurement(.8, .95, .9, 0);
                var actual =
                        new SearchQualityEvaluation.Measurement(
                                core ? worse.core() : good.core(),
                                core ? good.all() : worse.all(),
                                Map.of());
                assertThatThrownBy(
                                () ->
                                        SearchQualityEvaluation.assertV2Wins(
                                                baseline, actual, List.of()))
                        .isInstanceOf(AssertionError.class);
            }
        }
    }

    private static SearchQualityEvaluation.Measurement measurement(
            double p10, double ndcg, double recall, double cross) {
        var runs =
                Collections.nCopies(
                        10, new SearchQualityEvaluation.Average(p10, ndcg, recall, cross));
        return new SearchQualityEvaluation.Measurement(runs, runs, Map.of());
    }
}
