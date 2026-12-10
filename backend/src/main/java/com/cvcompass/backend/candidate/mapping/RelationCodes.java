package com.cvcompass.backend.candidate.mapping;

import com.cvcompass.backend.text.Fold;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;

/**
 * Deterministic RELATION_CODE lookup for a reference relation. Matches whole words/phrases on the
 * folded text; a phrase nested inside a longer matched phrase is ignored, and two different
 * un-nested codes are ambiguous, so the result is OTHER rather than a guess.
 */
public final class RelationCodes {
    public static final String OTHER = "OTHER";

    private static final Map<String, List<List<String>>> PATTERNS = new LinkedHashMap<>();

    static {
        add(
                "DIRECT_MANAGER",
                "quan ly truc tiep",
                "sep truc tiep",
                "cap tren truc tiep",
                "direct manager",
                "line manager",
                "direct supervisor",
                "reporting manager");
        add(
                "MANAGER",
                "quan ly",
                "cap tren",
                "sep",
                "manager",
                "supervisor",
                "boss",
                "former manager");
        add("SUBORDINATE", "cap duoi", "nhan vien cap duoi", "subordinate", "direct report");
        add("COLLEAGUE", "dong nghiep", "colleague", "co-worker", "coworker", "peer", "teammate");
        add("CLIENT", "khach hang", "client", "customer");
        add("PARTNER", "doi tac", "partner");
        add(
                "TEACHER",
                "giang vien",
                "giao vien",
                "thay giao",
                "co giao",
                "giang vien huong dan",
                "teacher",
                "lecturer",
                "professor",
                "academic advisor");
        add("FRIEND", "ban be", "ban", "friend");
    }

    private RelationCodes() {}

    /** Returns null for null/blank input; OTHER when unmatched or ambiguous. */
    public static String code(String raw) {
        if (raw == null || raw.isBlank()) return null;
        var words = words(Fold.fold(raw));
        var hits = new ArrayList<Hit>();
        for (var entry : PATTERNS.entrySet()) {
            for (var pattern : entry.getValue()) {
                for (int start = 0; start + pattern.size() <= words.size(); start++) {
                    if (words.subList(start, start + pattern.size()).equals(pattern)) {
                        hits.add(new Hit(entry.getKey(), start, start + pattern.size()));
                    }
                }
            }
        }
        var codes = new LinkedHashSet<String>();
        for (var hit : hits) {
            if (hits.stream().noneMatch(other -> other != hit && other.strictlyContains(hit))) {
                codes.add(hit.code());
            }
        }
        return codes.size() == 1 ? codes.iterator().next() : OTHER;
    }

    private record Hit(String code, int start, int end) {
        boolean strictlyContains(Hit inner) {
            return start <= inner.start
                    && end >= inner.end
                    && (end - start) > (inner.end - inner.start);
        }
    }

    private static void add(String code, String... patterns) {
        PATTERNS.put(code, Arrays.stream(patterns).map(RelationCodes::words).toList());
    }

    private static List<String> words(String folded) {
        return Arrays.stream(folded.split("[^a-z0-9]+")).filter(word -> !word.isEmpty()).toList();
    }
}
