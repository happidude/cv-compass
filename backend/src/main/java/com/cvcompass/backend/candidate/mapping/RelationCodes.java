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
        // Each hit is {start, end}, parallel to hitCodes.
        var hits = new ArrayList<int[]>();
        var hitCodes = new ArrayList<String>();
        for (var entry : PATTERNS.entrySet()) {
            for (var pattern : entry.getValue()) {
                for (int start = 0; start + pattern.size() <= words.size(); start++) {
                    if (words.subList(start, start + pattern.size()).equals(pattern)) {
                        hits.add(new int[] {start, start + pattern.size()});
                        hitCodes.add(entry.getKey());
                    }
                }
            }
        }
        var codes = new LinkedHashSet<String>();
        for (int i = 0; i < hits.size(); i++) {
            boolean nested = false;
            for (int j = 0; j < hits.size() && !nested; j++) {
                nested = j != i && strictlyContains(hits.get(j), hits.get(i));
            }
            if (!nested) codes.add(hitCodes.get(i));
        }
        return codes.size() == 1 ? codes.iterator().next() : OTHER;
    }

    private static boolean strictlyContains(int[] outer, int[] inner) {
        return outer[0] <= inner[0]
                && outer[1] >= inner[1]
                && (outer[1] - outer[0]) > (inner[1] - inner[0]);
    }

    private static void add(String code, String... patterns) {
        PATTERNS.put(code, Arrays.stream(patterns).map(RelationCodes::words).toList());
    }

    private static List<String> words(String folded) {
        return Arrays.stream(folded.split("[^a-z0-9]+")).filter(word -> !word.isEmpty()).toList();
    }
}
