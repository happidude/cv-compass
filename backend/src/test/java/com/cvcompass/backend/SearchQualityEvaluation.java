package com.cvcompass.backend;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.ToDoubleFunction;

/** Runs all engines against the same seeded load orders and question judgments. */
final class SearchQualityEvaluation {
    private SearchQualityEvaluation() {}

    @FunctionalInterface
    interface Loader {
        // Clear only synthetic candidate data before loading this order.
        SearchEngineUnderTest load(List<SearchQualityFixtures.Profile> profiles) throws Exception;
    }

    record Average(double p10, double ndcg10, double recall30, double crossMatches) {}

    record Measurement(
            List<Average> core,
            List<Average> all,
            Map<String, List<SearchQualityMetrics.Scores>> byQuestion) {}

    static Measurement measure(
            String engineName,
            SearchQualityFixtures.Dataset dataset,
            List<SearchQualityFixtures.Question> questions,
            Loader loader)
            throws Exception {
        Map<String, List<SearchQualityMetrics.Scores>> byQuestion = new LinkedHashMap<>();
        for (var question : questions) byQuestion.put(question.id(), new ArrayList<>());
        var allRuns = new ArrayList<Average>();
        var coreRuns = new ArrayList<Average>();
        for (int seed = 1; seed <= 10; seed++) {
            var engine = loader.load(SearchQualityFixtures.permutation(dataset.profiles(), seed));
            var all = new ArrayList<SearchQualityMetrics.Scores>();
            var core = new ArrayList<SearchQualityMetrics.Scores>();
            for (var question : questions) {
                var score =
                        SearchQualityMetrics.measure(
                                engine.search(question),
                                question.relevant(),
                                question.crossTraps());
                assertThat(score.p10()).as(question.id()).isBetween(0.0, 1.0);
                assertThat(score.ndcg10()).as(question.id()).isBetween(0.0, 1.0);
                assertThat(score.recall30()).as(question.id()).isBetween(0.0, 1.0);
                all.add(score);
                if (question.criteria().d4aSupported()) core.add(score);
                byQuestion.get(question.id()).add(score);
            }
            allRuns.add(average(all));
            coreRuns.add(average(core));
        }
        var csv = new ArrayList<String>();
        csv.add("id,p10,ndcg10,recall30,crossMatches");
        for (var entry : byQuestion.entrySet()) {
            assertThat(entry.getValue()).hasSize(10);
            var average = average(entry.getValue());
            csv.add(
                    String.format(
                            Locale.ROOT,
                            "%s,%.9f,%.9f,%.9f,%.9f",
                            entry.getKey(),
                            average.p10(),
                            average.ndcg10(),
                            average.recall30(),
                            average.crossMatches() / entry.getValue().size()));
        }
        Path report = Path.of("build/reports/search-quality/" + engineName + ".csv");
        Files.createDirectories(report.getParent());
        Files.write(report, csv, StandardCharsets.UTF_8);
        report(
                engineName,
                "core",
                questions.stream().filter(q -> q.criteria().d4aSupported()).count(),
                coreRuns);
        report(engineName, "all", questions.size(), allRuns);
        return new Measurement(List.copyOf(coreRuns), List.copyOf(allRuns), byQuestion);
    }

    static void assertV2Wins(
            Measurement d4a, Measurement v2, List<SearchQualityFixtures.Question> questions) {
        for (var question : questions) {
            if (!question.criteria().d4aSupported()) continue;
            double baseline = average(d4a.byQuestion().get(question.id())).ndcg10();
            double actual = average(v2.byQuestion().get(question.id())).ndcg10();
            if (actual < baseline) {
                System.out.printf(
                        Locale.ROOT,
                        "SEARCH_QUALITY_CORE_REGRESSION id=%s d4a_ndcg10=%.9f v2_ndcg10=%.9f delta=%.9f%n",
                        question.id(),
                        baseline,
                        actual,
                        actual - baseline);
            }
        }
        // Compare ten-run means on the same seeds, without a negative tolerance.
        // ID tie ordering varies between seeds; min(v2) vs max(D4a) is unnecessarily stricter.
        var softly = new org.assertj.core.api.SoftAssertions();
        var metrics =
                Map.<String, ToDoubleFunction<Average>>of(
                        "p10",
                        Average::p10,
                        "ndcg10",
                        Average::ndcg10,
                        "recall30",
                        Average::recall30);
        for (String subset : List.of("core", "all")) {
            var baseline = subset.equals("core") ? d4a.core() : d4a.all();
            var actual = subset.equals("core") ? v2.core() : v2.all();
            assertThat(baseline).hasSize(10);
            assertThat(actual).hasSize(10);
            for (var metric : metrics.entrySet()) {
                double before =
                        baseline.stream().mapToDouble(metric.getValue()).average().orElseThrow();
                double after =
                        actual.stream().mapToDouble(metric.getValue()).average().orElseThrow();
                softly.assertThat(after)
                        .as("%s %s ten-run mean >= D4a (margin=0)", subset, metric.getKey())
                        .isGreaterThanOrEqualTo(before);
            }
            softly.assertThat(actual)
                    .as("%s cross matches in every run", subset)
                    .allSatisfy(run -> assertThat(run.crossMatches()).isZero());
        }
        softly.assertAll();
    }

    private static Average average(List<SearchQualityMetrics.Scores> scores) {
        // Keep cross matches as a total for a run; CSV rows divide the ten-run total by ten.
        return new Average(
                scores.stream()
                        .mapToDouble(SearchQualityMetrics.Scores::p10)
                        .average()
                        .orElseThrow(),
                scores.stream()
                        .mapToDouble(SearchQualityMetrics.Scores::ndcg10)
                        .average()
                        .orElseThrow(),
                scores.stream()
                        .mapToDouble(SearchQualityMetrics.Scores::recall30)
                        .average()
                        .orElseThrow(),
                scores.stream().mapToInt(SearchQualityMetrics.Scores::crossMatches).sum());
    }

    private static void report(String engine, String subset, long questions, List<Average> runs) {
        System.out.printf(
                Locale.ROOT,
                "SEARCH_QUALITY engine=%s subset=%s questions=%d runs=10 %s %s %s cross=%.6f%n",
                engine,
                subset,
                questions,
                range("p10", runs, Average::p10),
                range("ndcg10", runs, Average::ndcg10),
                range("recall30", runs, Average::recall30),
                runs.stream().mapToDouble(Average::crossMatches).average().orElseThrow());
    }

    private static String range(String name, List<Average> runs, ToDoubleFunction<Average> metric) {
        var stats = runs.stream().mapToDouble(metric).summaryStatistics();
        return String.format(
                Locale.ROOT,
                "%s=%.6f %s_min=%.6f %s_max=%.6f",
                name,
                stats.getAverage(),
                name,
                stats.getMin(),
                name,
                stats.getMax());
    }
}
