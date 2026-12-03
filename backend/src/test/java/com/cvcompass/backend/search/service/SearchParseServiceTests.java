package com.cvcompass.backend.search.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import com.cvcompass.backend.search.config.SearchV2Properties;
import com.cvcompass.backend.search.dto.SearchParseResponse.Option;
import com.cvcompass.backend.search.exception.SearchFailure;
import com.cvcompass.backend.search.repository.SearchInputRepository;
import com.cvcompass.backend.search.repository.SearchInputRepository.ExactPhrase;
import java.util.Collection;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class SearchParseServiceTests {
    private final SearchInputRepository repository = mock(SearchInputRepository.class);
    private final SuggestionService suggestions = mock(SuggestionService.class);
    private final SearchV2Properties properties = new SearchV2Properties();
    private final SearchParseService parser =
            new SearchParseService(repository, suggestions, properties);

    @Test
    void allSegmentsAndPhrasesAreLookedUpInOneBatchAndLongerOverlapWins() {
        when(repository.exact(any()))
                .thenReturn(
                        List.of(
                                new ExactPhrase("a b c", new Option("TITLE", 1L, null, "ABC")),
                                new ExactPhrase("b c d e", new Option("COMPANY", 2L, null, "BCDE")),
                                new ExactPhrase("f", new Option("PRODUCT", null, null, "F"))));
        when(suggestions.similar("A")).thenReturn(List.of());
        var response = parser.parse("A B C D E | F");
        assertThat(response.chips())
                .extracting(c -> c.type())
                .containsExactly("FREE_TEXT", "COMPANY", "PRODUCT");
        @SuppressWarnings("unchecked")
        ArgumentCaptor<Collection<String>> phrases = ArgumentCaptor.forClass(Collection.class);
        verify(repository).exact(phrases.capture());
        verifyNoMoreInteractions(repository);
        assertThat(phrases.getValue()).contains("a b c d e", "b c d e", "f").doesNotContain("e f");
    }

    @Test
    void generationIsBoundedBeforeAnyDatabaseOrSuggestionCall() {
        properties.setParseMaxPhrases(2);
        assertThatThrownBy(() -> parser.parse("one two")).isInstanceOf(SearchFailure.class);
        verifyNoInteractions(repository, suggestions);
    }

    @Test
    void phrasesNeverExceedSixWords() {
        when(repository.exact(any())).thenReturn(List.of());
        when(suggestions.similar(any())).thenReturn(List.of());
        parser.parse("a b c d e f g");
        @SuppressWarnings("unchecked")
        ArgumentCaptor<Collection<String>> phrases = ArgumentCaptor.forClass(Collection.class);
        verify(repository).exact(phrases.capture());
        assertThat(phrases.getValue())
                .contains("a b c d e f", "b c d e f g")
                .doesNotContain("a b c d e f g");
    }
}
