package com.cvcompass.backend;

import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Offline metrics over ranked profile keys and independently authored relevance judgments. */
final class SearchQualityMetrics {
    private SearchQualityMetrics() {}

    record Scores(double p10, double ndcg10, double recall30, int crossMatches) {}

    static Scores measure(
            List<String> ranked, Map<String, Integer> relevant, List<String> crossTraps) {
        Set<String> top10 = new HashSet<>(ranked.subList(0, Math.min(10, ranked.size())));
        Set<String> top30 = new HashSet<>(ranked.subList(0, Math.min(30, ranked.size())));
        long positives = relevant.values().stream().filter(rel -> rel >= 1).count();
        long hits10 = top10.stream().filter(key -> relevant.getOrDefault(key, 0) >= 1).count();
        long hits30 = top30.stream().filter(key -> relevant.getOrDefault(key, 0) >= 1).count();
        double dcg = 0;
        var seen = new HashSet<String>();
        for (int rank = 0; rank < Math.min(10, ranked.size()); rank++) {
            String key = ranked.get(rank);
            if (seen.add(key)) dcg += gain(relevant.getOrDefault(key, 0)) / log2(rank + 2);
        }
        var ideal = relevant.values().stream().sorted(Comparator.reverseOrder()).limit(10).toList();
        double idcg = 0;
        for (int rank = 0; rank < ideal.size(); rank++) {
            idcg += gain(ideal.get(rank)) / log2(rank + 2);
        }
        int cross = (int) new HashSet<>(crossTraps).stream().filter(top30::contains).count();
        return new Scores(
                hits10 / 10.0,
                idcg == 0 ? 0 : dcg / idcg,
                positives == 0 ? 0 : hits30 / (double) positives,
                cross);
    }

    private static double gain(int relevance) {
        return Math.pow(2, relevance) - 1;
    }

    private static double log2(int value) {
        return Math.log(value) / Math.log(2);
    }
}
