package com.cvcompass.backend.search.repository;

import com.cvcompass.backend.catalog.api.CatalogText;
import java.util.HashSet;
import java.util.Set;
import java.util.regex.Pattern;

/** Cuts a short, word-aligned excerpt of the stored summary/objective around a keyword. */
final class AboutSnippets {
    static final int MAX_LENGTH = 160;
    private static final Pattern WORD = Pattern.compile("\\S+");

    record Snippet(String kind, String snippet) {}

    private record Hit(int start, int end, double similarity) {}

    private AboutSnippets() {}

    /**
     * Picks the source whose best word is most similar to the keyword, or null when no word reaches
     * the threshold (the match is then dropped rather than showing unrelated text).
     */
    static Snippet pick(String summary, String objective, String keyword, double threshold) {
        String s = normalize(summary);
        String o = normalize(objective);
        Hit inSummary = locate(s, keyword);
        Hit inObjective = locate(o, keyword);
        boolean summaryOk = inSummary != null && inSummary.similarity() >= threshold;
        boolean objectiveOk = inObjective != null && inObjective.similarity() >= threshold;
        if (summaryOk && (!objectiveOk || inSummary.similarity() >= inObjective.similarity()))
            return new Snippet("SUMMARY", cut(s, inSummary));
        if (objectiveOk) return new Snippet("OBJECTIVE", cut(o, inObjective));
        return null;
    }

    private static String normalize(String text) {
        return text == null ? "" : text.strip().replaceAll("\\s+", " ");
    }

    /** Most similar word (first on ties); offsets are on the original text. */
    private static Hit locate(String text, String keyword) {
        if (text.isEmpty()) return null;
        String folded = CatalogText.fold(keyword);
        if (folded == null || folded.isBlank()) return null;
        var wanted = new java.util.ArrayList<Set<String>>();
        for (String part : folded.split(" ")) if (!part.isEmpty()) wanted.add(trigrams(part));
        Hit best = null;
        var words = WORD.matcher(text);
        while (words.find()) {
            String word = CatalogText.fold(words.group());
            if (word == null || word.isEmpty()) continue;
            var have = trigrams(word);
            for (var query : wanted) {
                double similarity = similarity(query, have);
                if (best == null || similarity > best.similarity())
                    best = new Hit(words.start(), words.end(), similarity);
            }
        }
        return best;
    }

    // Share of the keyword's trigrams found in the word, padded like pg_trgm.
    private static double similarity(Set<String> query, Set<String> word) {
        if (query.isEmpty()) return 0;
        int shared = 0;
        for (String trigram : query) if (word.contains(trigram)) shared++;
        return (double) shared / query.size();
    }

    private static Set<String> trigrams(String word) {
        String padded = "  " + word + " ";
        var result = new HashSet<String>();
        for (int i = 0; i + 3 <= padded.length(); i++) result.add(padded.substring(i, i + 3));
        return result;
    }

    private static String cut(String text, Hit hit) {
        if (text.length() <= MAX_LENGTH) return text;
        int length = hit.end() - hit.start();
        int from = Math.max(0, hit.start() - (MAX_LENGTH - length) / 2);
        int to = Math.min(text.length(), from + MAX_LENGTH);
        from = Math.max(0, to - MAX_LENGTH);
        // Move inwards to word boundaries, never past the matched word.
        while (from > 0 && from < hit.start() && text.charAt(from - 1) != ' ') from++;
        while (to < text.length() && to > hit.end() && text.charAt(to) != ' ') to--;
        return text.substring(from, to).strip();
    }
}
