package com.cvcompass.backend.search.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.cvcompass.backend.candidate.catalogapi.CatalogLinks;
import com.cvcompass.backend.search.config.SearchProperties;
import com.cvcompass.backend.search.config.SearchV2Properties;
import com.cvcompass.backend.search.dto.RebuildResult;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;

@ExtendWith(OutputCaptureExtension.class)
class SearchRebuildServiceTests {
    @Test
    void refreshFailurePreservesRebuildCountsAndLogsOnlyExceptionClass(CapturedOutput output) {
        var candidates = mock(CatalogLinks.class);
        var indexer = mock(SearchIndexer.class);
        var suggestions = mock(SuggestionService.class);
        var transactions = mock(PlatformTransactionManager.class);
        var properties = new SearchV2Properties();
        properties.setEnabled(true);
        when(candidates.lastCandidateId()).thenReturn(2L);
        when(candidates.indexCandidates(0, 2, 200)).thenReturn(List.of(1L, 2L));
        when(candidates.indexCandidates(2, 2, 200)).thenReturn(List.of());
        when(transactions.getTransaction(any())).thenReturn(new SimpleTransactionStatus());
        doThrow(new IllegalArgumentException("synthetic-private-candidate-detail"))
                .when(indexer)
                .rebuild(2L);
        when(suggestions.refresh())
                .thenThrow(new IllegalStateException("synthetic-private-refresh-detail"));
        var service =
                new SearchRebuildService(
                        candidates,
                        indexer,
                        new SearchProperties(),
                        transactions,
                        properties,
                        suggestions);
        assertThat(service.rebuildAll()).isEqualTo(new RebuildResult(1, 1));
        verify(suggestions).refresh();
        assertThat(output.getOut())
                .contains(
                        "Suggestions refresh after search rebuild failed error=IllegalStateException")
                .doesNotContain(
                        "synthetic-private-refresh-detail", "synthetic-private-candidate-detail");
    }

    @Test
    void completeRebuildRefreshesSuggestionsOnlyWhenV2IsEnabled() {
        for (boolean enabled : new boolean[] {false, true}) {
            var candidates = mock(CatalogLinks.class);
            var indexer = mock(SearchIndexer.class);
            var suggestions = mock(SuggestionService.class);
            var properties = new SearchV2Properties();
            properties.setEnabled(enabled);
            when(candidates.lastCandidateId()).thenReturn(0L);
            when(candidates.indexCandidates(0, 0, 200)).thenReturn(List.of());
            var service =
                    new SearchRebuildService(
                            candidates,
                            indexer,
                            new SearchProperties(),
                            mock(PlatformTransactionManager.class),
                            properties,
                            suggestions);
            service.rebuildAll();
            if (enabled) verify(suggestions).refresh();
            else verifyNoInteractions(suggestions);
            verifyNoInteractions(indexer);
        }
    }
}
