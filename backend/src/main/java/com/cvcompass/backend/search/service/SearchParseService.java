package com.cvcompass.backend.search.service;

import com.cvcompass.backend.catalog.api.CatalogText;
import com.cvcompass.backend.search.config.SearchV2Properties;
import com.cvcompass.backend.search.dto.SearchParseResponse;
import com.cvcompass.backend.search.dto.SearchParseResponse.Chip;
import com.cvcompass.backend.search.dto.SearchParseResponse.Option;
import com.cvcompass.backend.search.exception.SearchFailure;
import com.cvcompass.backend.search.repository.SearchInputRepository;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class SearchParseService {
    private static final Set<String> CONNECTORS = Set.of("tai", "o", "tung", "lam", "at", "in");
    private static final Pattern TOKEN = Pattern.compile("\\S+", Pattern.UNICODE_CHARACTER_CLASS);
    private final SearchInputRepository repository;
    private final SuggestionService suggestions;
    private final SearchV2Properties properties;

    public SearchParseService(
            SearchInputRepository repository,
            SuggestionService suggestions,
            SearchV2Properties properties) {
        this.repository = repository;
        this.suggestions = suggestions;
        this.properties = properties;
    }

    private record Word(String folded, int start, int end, boolean company) {}

    private record Segment(String raw, List<Word> words) {}

    private record Phrase(int segment, int start, int end, String folded) {}

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public SearchParseResponse parse(String text) {
        var segments = new ArrayList<Segment>();
        var phrases = new ArrayList<Phrase>();
        for (String raw : text.split("[-,|]")) {
            var words = new ArrayList<Word>();
            var matcher = TOKEN.matcher(raw);
            boolean company = false;
            while (matcher.find()) {
                String folded = CatalogText.fold(matcher.group());
                if (CONNECTORS.contains(folded)) {
                    if (folded.equals("tai") || folded.equals("o")) company = true;
                    continue;
                }
                words.add(new Word(folded, matcher.start(), matcher.end(), company));
            }
            int segment = segments.size();
            segments.add(new Segment(raw, words));
            for (int start = 0; start < words.size(); start++) {
                StringBuilder phrase = new StringBuilder();
                for (int end = start; end < Math.min(words.size(), start + 6); end++) {
                    if (end > start) phrase.append(' ');
                    phrase.append(words.get(end).folded());
                    if (phrases.size() == properties.getParseMaxPhrases()) {
                        throw new SearchFailure("text", "too many generated phrases");
                    }
                    phrases.add(new Phrase(segment, start, end + 1, phrase.toString()));
                }
            }
        }
        Map<String, List<Option>> exact = new HashMap<>();
        for (var match :
                repository.exact(
                        new LinkedHashSet<>(phrases.stream().map(Phrase::folded).toList()))) {
            exact.computeIfAbsent(match.text(), ignored -> new ArrayList<>()).add(match.option());
        }
        var selected = new HashMap<Phrase, List<Option>>();
        var occupied = segments.stream().map(s -> new boolean[s.words().size()]).toList();
        phrases.sort(
                Comparator.<Phrase>comparingInt(p -> p.end() - p.start())
                        .reversed()
                        .thenComparingInt(Phrase::segment)
                        .thenComparingInt(Phrase::start));
        for (var phrase : phrases) {
            var options = exact.get(phrase.folded());
            if (options == null) continue;
            boolean[] used = occupied.get(phrase.segment());
            boolean overlap = false;
            for (int i = phrase.start(); i < phrase.end(); i++) overlap |= used[i];
            if (overlap) continue;
            if (segments.get(phrase.segment()).words().get(phrase.start()).company()) {
                var companies = options.stream().filter(o -> o.kind().equals("COMPANY")).toList();
                if (!companies.isEmpty()) options = companies;
            }
            selected.put(phrase, options.stream().distinct().toList());
            for (int i = phrase.start(); i < phrase.end(); i++) used[i] = true;
        }
        var chips = new ArrayList<Chip>();
        for (int n = 0; n < segments.size(); n++) {
            Segment segment = segments.get(n);
            int position = 0;
            while (position < segment.words().size()) {
                if (chips.size() == properties.getMaxChips()) {
                    return new SearchParseResponse(List.copyOf(chips), true);
                }
                final int segmentIndex = n;
                final int wordIndex = position;
                var phrase =
                        selected.keySet().stream()
                                .filter(p -> p.segment() == segmentIndex && p.start() == wordIndex)
                                .findFirst()
                                .orElse(null);
                if (phrase != null) {
                    var options = selected.get(phrase);
                    chips.add(
                            options.size() == 1
                                    ? Chip.exact(options.getFirst())
                                    : new Chip(
                                            "AMBIGUOUS",
                                            null,
                                            null,
                                            null,
                                            null,
                                            original(segment, position, phrase.end()),
                                            options,
                                            null));
                    position = phrase.end();
                } else {
                    int end = position + 1;
                    while (end < segment.words().size() && !occupied.get(n)[end]) end++;
                    String raw = original(segment, position, end);
                    var candidates =
                            suggestions.similar(raw).stream()
                                    .map(s -> new Option(s.kind(), s.id(), s.code(), s.label()))
                                    .toList();
                    chips.add(
                            new Chip(
                                    candidates.isEmpty() ? "FREE_TEXT" : "SUGGEST",
                                    null,
                                    null,
                                    null,
                                    null,
                                    raw,
                                    null,
                                    candidates.isEmpty() ? null : candidates));
                    position = end;
                }
            }
        }
        return new SearchParseResponse(List.copyOf(chips), false);
    }

    private static String original(Segment segment, int start, int end) {
        return segment.raw()
                .substring(segment.words().get(start).start(), segment.words().get(end - 1).end());
    }
}
