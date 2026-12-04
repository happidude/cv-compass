package com.cvcompass.backend.search.config;

import com.cvcompass.backend.search.service.SuggestionService;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(name = "cv.search.v2.enabled", havingValue = "true")
public class SuggestionsRefreshJob {
    private final SuggestionService service;

    public SuggestionsRefreshJob(SuggestionService service) {
        this.service = service;
    }

    @Scheduled(
            cron =
                    "#{@'cv.search.v2-com.cvcompass.backend.search.config.SearchV2Properties'.suggestionsRefreshCron}")
    public void refresh() {
        service.refresh();
    }
}
