package com.cvcompass.backend.search.service;

import com.cvcompass.backend.catalog.api.CatalogText;
import com.cvcompass.backend.search.config.SearchV2Properties;
import com.cvcompass.backend.search.dto.Suggestion;
import com.cvcompass.backend.search.exception.SearchFailure;
import com.cvcompass.backend.search.repository.SuggestionRepository;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class SuggestionService {
    private static final Logger LOG = LoggerFactory.getLogger(SuggestionService.class);
    private static final List<String> KINDS = List.of("TITLE", "COMPANY", "PRODUCT", "DOMAIN");
    private final SuggestionRepository repository;
    private final SearchV2Properties properties;

    public SuggestionService(SuggestionRepository repository, SearchV2Properties properties) {
        this.repository = repository;
        this.properties = properties;
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public List<Suggestion> suggest(String text, List<String> kinds) {
        if (text == null || text.codePointCount(0, text.length()) > 100) {
            throw new SearchFailure("text", "must be a string of at most 100 characters");
        }
        if (kinds != null
                && kinds.stream().anyMatch(kind -> kind == null || !KINDS.contains(kind))) {
            throw new SearchFailure("kinds", "must contain TITLE, COMPANY, PRODUCT or DOMAIN");
        }
        String folded = CatalogText.fold(text);
        if (folded.length() < properties.getSuggestMinLength()) return List.of();
        var selected = kinds == null || kinds.isEmpty() ? KINDS : kinds;
        var result =
                new ArrayList<>(repository.prefix(folded, selected, properties.getSuggestLimit()));
        if (result.size() < properties.getSuggestLimit()) {
            result.addAll(
                    repository.fuzzy(
                            folded,
                            selected,
                            properties.getSuggestLimit() - result.size(),
                            properties.getSuggestSimilarity()));
        }
        return List.copyOf(result);
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public List<Suggestion> similar(String text) {
        String folded = CatalogText.fold(text);
        if (folded.length() < properties.getSuggestMinLength()) return List.of();
        return repository.similar(
                folded, KINDS, properties.getSuggestLimit(), properties.getSuggestSimilarity());
    }

    public boolean refresh() {
        long started = System.nanoTime();
        int rows = repository.refresh();
        boolean skipped = rows == SuggestionRepository.REFRESH_SKIPPED;
        LOG.info(
                "Suggestions refresh rows={} elapsedMs={} skipped={}",
                skipped ? 0 : rows,
                TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started),
                skipped);
        return !skipped;
    }
}
