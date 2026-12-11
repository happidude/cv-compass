package com.cvcompass.backend.search.repository;

import com.cvcompass.backend.catalog.api.CatalogText;
import java.util.regex.Pattern;

/** Cuts a short, word-aligned excerpt of the stored summary/objective around a keyword. */
final class AboutSnippets {
    static final int MAX_LENGTH = 160;
    private static final Pattern WORD = Pattern.compile("\\S+");

    record Snippet(String kind, String snippet) {}

    private AboutSnippets() {}

    /** Prefers the source containing the keyword (summary first); otherwise the first non-blank. */
    static Snippet pick(String summary, String objective, String keyword) {
        String s = normalize(summary);
        String o = normalize(objective);
        int[] inSummary = locate(s, keyword);
        if (inSummary != null) return new Snippet("SUMMARY", cut(s, inSummary));
        int[] inObjective = locate(o, keyword);
        if (inObjective != null) return new Snippet("OBJECTIVE", cut(o, inObjective));
        if (!s.isEmpty()) return new Snippet("SUMMARY", cut(s, new int[] {0, 0}));
        if (!o.isEmpty()) return new Snippet("OBJECTIVE", cut(o, new int[] {0, 0}));
        return null;
    }

    private static String normalize(String text) {
        return text == null ? "" : text.strip().replaceAll("\\s+", " ");
    }

    /** First word whose folded form contains a keyword word; offsets are on the original text. */
    private static int[] locate(String text, String keyword) {
        if (text.isEmpty()) return null;
        String folded = CatalogText.fold(keyword);
        if (folded == null || folded.isBlank()) return null;
        String[] wanted = folded.split(" ");
        var words = WORD.matcher(text);
        while (words.find()) {
            String word = CatalogText.fold(words.group());
            if (word == null || word.isEmpty()) continue;
            for (String candidate : wanted) {
                if (!candidate.isEmpty() && word.contains(candidate))
                    return new int[] {words.start(), words.end()};
            }
        }
        return null;
    }

    private static String cut(String text, int[] hit) {
        if (text.length() <= MAX_LENGTH) return text;
        int length = hit[1] - hit[0];
        int from = Math.max(0, hit[0] - (MAX_LENGTH - length) / 2);
        int to = Math.min(text.length(), from + MAX_LENGTH);
        from = Math.max(0, to - MAX_LENGTH);
        // Move inwards to word boundaries, never past the matched word.
        while (from > 0 && from < hit[0] && text.charAt(from - 1) != ' ') from++;
        while (to < text.length() && to > hit[1] && text.charAt(to) != ' ') to--;
        return text.substring(from, to).strip();
    }
}
