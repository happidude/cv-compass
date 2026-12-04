package com.cvcompass.backend.search.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.cvcompass.backend.search.config.SearchV2Properties;
import com.cvcompass.backend.search.dto.Suggestion;
import com.cvcompass.backend.search.exception.SearchFailure;
import com.cvcompass.backend.search.repository.SuggestionRepository;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

@ExtendWith(OutputCaptureExtension.class)
class SuggestionServiceTests {
    private final SuggestionRepository repository = mock(SuggestionRepository.class);
    private final SearchV2Properties properties = new SearchV2Properties();
    private final SuggestionService service = new SuggestionService(repository, properties);

    @Test
    void refreshLogsOnlyRowCountDurationAndSkippedStatus(CapturedOutput output) {
        when(repository.refresh()).thenReturn(7, 0, SuggestionRepository.REFRESH_SKIPPED);
        assertThat(service.refresh()).isTrue();
        assertThat(service.refresh()).isTrue();
        assertThat(service.refresh()).isFalse();
        var logs =
                output.getOut()
                        .lines()
                        .filter(line -> line.contains("Suggestions refresh rows="))
                        .map(line -> line.substring(line.indexOf("Suggestions refresh rows=")))
                        .toList();
        assertThat(logs).hasSize(3);
        assertThat(logs.get(0))
                .matches("Suggestions refresh rows=7 elapsedMs=[0-9]+ skipped=false");
        assertThat(logs.get(1))
                .matches("Suggestions refresh rows=0 elapsedMs=[0-9]+ skipped=false");
        assertThat(logs.get(2)).matches("Suggestions refresh rows=0 elapsedMs=[0-9]+ skipped=true");
    }

    @Test
    void shortFoldedTextDoesNotQueryAndInvalidInputDoesNotReachDatabase() {
        assertThat(service.suggest("  Á  ", null)).isEmpty();
        assertThat(service.suggest("  ", List.of())).isEmpty();
        assertThatThrownBy(() -> service.suggest("a".repeat(101), null))
                .isInstanceOf(SearchFailure.class);
        assertThatThrownBy(() -> service.suggest("", List.of("INVALID")))
                .isInstanceOf(SearchFailure.class);
        verifyNoInteractions(repository);
    }

    @Test
    void foldsTextAndOnlyFillsTheRemainingSlots() {
        properties.setSuggestLimit(2);
        var prefix = new Suggestion("COMPANY", 1L, null, "Synthetic", null, 1);
        var fuzzy = new Suggestion("COMPANY", 2L, null, "Synthetic Two", null, 0);
        when(repository.prefix("cong ty", List.of("COMPANY"), 2)).thenReturn(List.of(prefix));
        when(repository.fuzzy(eq("cong ty"), eq(List.of("COMPANY")), eq(1), any()))
                .thenReturn(List.of(fuzzy));
        assertThat(service.suggest("  CÔNG   TY ", List.of("COMPANY")))
                .containsExactly(prefix, fuzzy);
        verify(repository)
                .fuzzy("cong ty", List.of("COMPANY"), 1, properties.getSuggestSimilarity());
    }

    @Test
    void fullPrefixResultDoesNotRunFuzzyQuery() {
        properties.setSuggestLimit(1);
        var prefix = new Suggestion("PRODUCT", null, null, "Synthetic", null, 1);
        when(repository.prefix(eq("sy"), any(), anyInt())).thenReturn(List.of(prefix));
        assertThat(service.suggest("sy", null)).containsExactly(prefix);
        verify(repository).prefix(eq("sy"), any(), eq(1));
        org.mockito.Mockito.verifyNoMoreInteractions(repository);
    }
}
