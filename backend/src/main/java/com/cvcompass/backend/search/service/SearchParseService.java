package com.cvcompass.backend.search.service;

import static com.cvcompass.backend.search.service.SuggestionService.KINDS;

import com.cvcompass.backend.catalog.api.CatalogText;
import com.cvcompass.backend.search.config.SearchV2Properties;
import com.cvcompass.backend.search.dto.SearchParseResponse;
import com.cvcompass.backend.search.dto.SearchParseResponse.Chip;
import com.cvcompass.backend.search.dto.SearchParseResponse.Option;
import com.cvcompass.backend.search.exception.SearchFailure;
import com.cvcompass.backend.search.repository.SearchInputRepository;
import com.cvcompass.backend.search.repository.SuggestionRepository;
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
    private static final Pattern EDGE_PUNCTUATION =
            Pattern.compile("^[.,;:()\\[\\]\\\"'!?…]+|[.,;:()\\[\\]\\\"'!?…]+$");
    private final SearchInputRepository repository;
    private final SuggestionRepository suggestions;
    private final SearchV2Properties properties;

    public SearchParseService(
            SearchInputRepository repository,
            SuggestionRepository suggestions,
            SearchV2Properties properties) {
        this.repository = repository;
        this.suggestions = suggestions;
        this.properties = properties;
    }

    private record Word(String folded, String strippedFolded, int start, int end) {}

    private record Segment(String raw, List<Word> words) {}

    private record Phrase(int segment, int start, int end, String folded, String strippedFolded) {}

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public SearchParseResponse parse(String text) {
        var segments = new ArrayList<Segment>();
        var phrases = new ArrayList<Phrase>();
        for (String raw : text.split("[,|]|(?<=\\s)-|-(?=\\s)", -1)) {
            var words = new ArrayList<Word>();
            var matcher = TOKEN.matcher(raw);
            while (matcher.find()) {
                String token = matcher.group();
                words.add(
                        new Word(
                                CatalogText.fold(token),
                                CatalogText.fold(stripEdgePunctuation(token)),
                                matcher.start(),
                                matcher.end()));
            }
            int segment = segments.size();
            segments.add(new Segment(raw, words));
            for (int start = 0; start < words.size(); start++) {
                StringBuilder phrase = new StringBuilder();
                StringBuilder strippedPhrase = new StringBuilder();
                for (int end = start; end < Math.min(words.size(), start + 6); end++) {
                    if (end > start) {
                        phrase.append(' ');
                        strippedPhrase.append(' ');
                    }
                    phrase.append(words.get(end).folded());
                    strippedPhrase.append(words.get(end).strippedFolded());
                    if (phrases.size() == properties.getParseMaxPhrases()) {
                        throw new SearchFailure("text", "too many generated phrases");
                    }
                    phrases.add(
                            new Phrase(
                                    segment,
                                    start,
                                    end + 1,
                                    phrase.toString(),
                                    strippedPhrase.toString()));
                }
            }
        }
        Map<String, List<Option>> exact = new HashMap<>();
        var lookups = new LinkedHashSet<String>();
        for (var phrase : phrases) {
            lookups.add(phrase.folded());
            lookups.add(phrase.strippedFolded());
        }
        for (var match : repository.exact(lookups)) {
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
            if (options == null) options = exact.get(phrase.strippedFolded());
            if (options == null) continue;
            boolean[] used = occupied.get(phrase.segment());
            boolean overlap = false;
            for (int i = phrase.start(); i < phrase.end(); i++) overlap |= used[i];
            if (overlap) continue;
            selected.put(phrase, options.stream().distinct().toList());
            for (int i = phrase.start(); i < phrase.end(); i++) used[i] = true;
        }
        var chips = new ArrayList<Chip>();
        boolean similarityConfigured = false;
        for (int n = 0; n < segments.size(); n++) {
            Segment segment = segments.get(n);
            int position = 0;
            while (position < segment.words().size()) {
                if (droppedConnector(segment, occupied.get(n), position)) {
                    position++;
                    continue;
                }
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
                    var options =
                            preferCompany(
                                    selected.get(phrase),
                                    followsCompanyConnector(segment, occupied.get(n), position));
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
                    while (end < segment.words().size()
                            && !occupied.get(n)[end]
                            && !droppedConnector(segment, occupied.get(n), end)) end++;
                    String raw = original(segment, position, end);
                    String folded = CatalogText.fold(stripEdgePunctuation(raw));
                    List<Option> candidates = List.of();
                    if (folded.length() >= properties.getSuggestMinLength()) {
                        if (!similarityConfigured) {
                            suggestions.configureSimilarity(properties.getSuggestSimilarity());
                            similarityConfigured = true;
                        }
                        candidates =
                                suggestions
                                        .similarWithConfiguredThreshold(
                                                folded, KINDS, properties.getSuggestLimit())
                                        .stream()
                                        .map(s -> new Option(s.kind(), s.id(), s.code(), s.label()))
                                        .toList();
                        candidates =
                                preferCompany(
                                        candidates,
                                        followsCompanyConnector(
                                                segment, occupied.get(n), position));
                    }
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

    private static String stripEdgePunctuation(String text) {
        String stripped = EDGE_PUNCTUATION.matcher(text).replaceAll("");
        return stripped.isEmpty() ? text : stripped;
    }

    private static boolean droppedConnector(Segment segment, boolean[] occupied, int position) {
        return !occupied[position]
                && CONNECTORS.contains(segment.words().get(position).strippedFolded());
    }

    private static boolean followsCompanyConnector(
            Segment segment, boolean[] occupied, int position) {
        if (position == 0 || !droppedConnector(segment, occupied, position - 1)) return false;
        String previous = segment.words().get(position - 1).strippedFolded();
        return previous.equals("tai") || previous.equals("o");
    }

    private static List<Option> preferCompany(List<Option> options, boolean prefer) {
        if (!prefer) return options;
        var companies = options.stream().filter(o -> o.kind().equals("COMPANY")).toList();
        return companies.isEmpty() ? options : companies;
    }

    private static String original(Segment segment, int start, int end) {
        return segment.raw()
                .substring(segment.words().get(start).start(), segment.words().get(end - 1).end());
    }
}
