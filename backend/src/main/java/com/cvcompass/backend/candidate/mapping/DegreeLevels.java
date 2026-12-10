package com.cvcompass.backend.candidate.mapping;

import com.cvcompass.backend.text.Fold;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Deterministic DEGREE_LEVEL lookup; first matching level in priority order wins. */
public final class DegreeLevels {
    private static final Map<String, List<List<String>>> PATTERNS = new LinkedHashMap<>();

    static {
        add("DOCTOR", "tien si", "phd", "ph.d", "doctor", "doctorate");
        add("MBA", "mba", "thac si quan tri kinh doanh");
        add("MASTER", "thac si", "master", "msc", "m.sc", "m.eng", "meng", "m.a.");
        add("ENGINEER", "ky su", "engineer");
        add("BACHELOR", "cu nhan", "bachelor", "bsc", "b.sc", "b.eng", "beng", "b.a.", "dai hoc");
        add("ASSOCIATE", "associate");
        add("COLLEGE", "cao dang");
        add("VOCATIONAL", "trung cap", "so cap", "nghe", "vocational");
    }

    private DegreeLevels() {}

    public static String level(String degreeRaw) {
        if (degreeRaw == null) return null;
        var words = words(Fold.fold(degreeRaw));
        for (var entry : PATTERNS.entrySet()) {
            for (var pattern : entry.getValue()) {
                if (contains(words, pattern)) return entry.getKey();
            }
        }
        return "OTHER";
    }

    private static void add(String level, String... patterns) {
        PATTERNS.put(level, Arrays.stream(patterns).map(p -> words(p)).toList());
    }

    // Trailing dots are punctuation ("B.A." / "m.a."); inner dots stay part of the word.
    private static List<String> words(String folded) {
        return Arrays.stream(folded.split("[^a-z0-9.]+"))
                .map(word -> word.replaceAll("^\\.+|\\.+$", ""))
                .filter(word -> !word.isEmpty())
                .toList();
    }

    private static boolean contains(List<String> words, List<String> pattern) {
        for (int start = 0; start + pattern.size() <= words.size(); start++) {
            if (words.subList(start, start + pattern.size()).equals(pattern)) return true;
        }
        return false;
    }
}
