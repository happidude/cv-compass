package com.cvcompass.backend.search.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import com.cvcompass.backend.catalog.api.CatalogText;
import com.cvcompass.backend.search.config.SearchV2Properties;
import com.cvcompass.backend.search.dto.SearchParseResponse.Option;
import com.cvcompass.backend.search.dto.Suggestion;
import com.cvcompass.backend.search.exception.SearchFailure;
import com.cvcompass.backend.search.repository.SearchInputRepository;
import com.cvcompass.backend.search.repository.SearchInputRepository.ExactPhrase;
import com.cvcompass.backend.search.repository.SuggestionRepository;
import java.util.Collection;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class SearchParseServiceTests {
    private final SearchInputRepository repository = mock(SearchInputRepository.class);
    private final SuggestionRepository suggestions = mock(SuggestionRepository.class);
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
        parser.parse("a b c d e f g");
        @SuppressWarnings("unchecked")
        ArgumentCaptor<Collection<String>> phrases = ArgumentCaptor.forClass(Collection.class);
        verify(repository).exact(phrases.capture());
        assertThat(phrases.getValue())
                .contains("a b c d e f", "b c d e f g")
                .doesNotContain("a b c d e f g");
    }

    @Test
    void meaningfulConnectorTokensRemainInsideExactPhrases() {
        var labels =
                List.of(
                        "Giám đốc Tài chính",
                        "Ô tô X",
                        "Lâm Sơn",
                        "Tùng Linh",
                        "Director in Residence",
                        "Manager at Large");
        when(repository.exact(any()))
                .thenReturn(
                        labels.stream()
                                .map(
                                        label ->
                                                new ExactPhrase(
                                                        CatalogText.fold(label),
                                                        new Option(
                                                                label.equals("Ô tô X")
                                                                        ? "COMPANY"
                                                                        : "TITLE",
                                                                1L,
                                                                null,
                                                                label)))
                                .toList());
        for (String label : labels) {
            assertThat(parser.parse(label).chips())
                    .singleElement()
                    .satisfies(c -> assertThat(c.label()).isEqualTo(label));
        }
        verifyNoInteractions(suggestions);
    }

    @Test
    void standaloneConnectorsSeparateOriginalRangesAndNeverCreateAnExactPhraseAcrossThem() {
        when(repository.exact(any()))
                .thenReturn(
                        List.of(
                                new ExactPhrase(
                                        "giam doc masan", new Option("TITLE", 3L, null, "Wrong")),
                                new ExactPhrase(
                                        "giam doc", new Option("TITLE", 1L, null, "Giám đốc")),
                                new ExactPhrase(
                                        "masan", new Option("PRODUCT", null, null, "Masan")),
                                new ExactPhrase(
                                        "masan", new Option("COMPANY", 2L, null, "Masan"))));
        assertThat(parser.parse("Giám đốc tại Masan").chips())
                .extracting(c -> c.type())
                .containsExactly("TITLE", "COMPANY");
        var unknown = parser.parse("ZữQXv  KỳLạ tại Wqzx in Rqzx").chips();
        assertThat(unknown)
                .extracting(c -> c.text())
                .containsExactly("ZữQXv  KỳLạ", "Wqzx", "Rqzx");
    }

    @Test
    void matchedConnectorDoesNotGiveTheFollowingPhraseCompanyPriority() {
        when(repository.exact(any()))
                .thenReturn(
                        List.of(
                                new ExactPhrase("o", new Option("PRODUCT", null, null, "Ô")),
                                new ExactPhrase("x", new Option("TITLE", 1L, null, "X")),
                                new ExactPhrase("x", new Option("COMPANY", 2L, null, "X"))));
        assertThat(parser.parse("Ô X").chips())
                .extracting(c -> c.type())
                .containsExactly("PRODUCT", "AMBIGUOUS");
    }

    @Test
    void edgePunctuationIsIgnoredForLookupAndPreservedForOriginalText() {
        when(repository.exact(any()))
                .thenReturn(
                        List.of(
                                new ExactPhrase("masan", new Option("COMPANY", 1L, null, "Masan")),
                                new ExactPhrase(
                                        "omachi", new Option("PRODUCT", null, null, "Omachi"))));
        assertThat(parser.parse("Masan. (Omachi) [Zqxx!]").chips())
                .extracting(c -> c.type())
                .containsExactly("COMPANY", "PRODUCT", "FREE_TEXT");
        assertThat(parser.parse("[Zqxx!]").chips().getFirst().text()).isEqualTo("[Zqxx!]");
    }

    @Test
    void exactLookupKeepsMeaningfulPunctuationAndPrefersIntactFormInOneBatch() {
        when(repository.exact(any()))
                .thenReturn(
                        List.of(
                                new ExactPhrase("c#", new Option("TITLE", 1L, null, "C#")),
                                new ExactPhrase("c", new Option("TITLE", 2L, null, "C")),
                                new ExactPhrase(".net", new Option("TITLE", 3L, null, ".NET")),
                                new ExactPhrase("net", new Option("TITLE", 4L, null, "NET")),
                                new ExactPhrase("r & d", new Option("TITLE", 5L, null, "R & D")),
                                new ExactPhrase("!", new Option("PRODUCT", null, null, "!"))));
        var chips = parser.parse("C# | .NET | R & D | !").chips();
        assertThat(chips).extracting(c -> c.label()).containsExactly("C#", ".NET", "R & D", "!");
        @SuppressWarnings("unchecked")
        ArgumentCaptor<Collection<String>> phrases = ArgumentCaptor.forClass(Collection.class);
        verify(repository).exact(phrases.capture());
        verifyNoMoreInteractions(repository);
        assertThat(phrases.getValue())
                .contains("c#", ".net", "net", "r & d", "&", "!")
                .doesNotContain("", "r  d", "c");
        verifyNoInteractions(suggestions);
    }

    @Test
    void similarityStripsOnlyAllowedEdgePunctuationAndKeepsChipText() {
        when(repository.exact(any())).thenReturn(List.of());
        when(suggestions.similarWithConfiguredThreshold(
                        "massan", SuggestionService.KINDS, properties.getSuggestLimit()))
                .thenReturn(List.of(new Suggestion("COMPANY", 1L, null, "Masan", null, 0)));
        var chip = parser.parse("Massan.").chips().getFirst();
        assertThat(chip.type()).isEqualTo("SUGGEST");
        assertThat(chip.text()).isEqualTo("Massan.");
        assertThat(chip.candidates()).extracting(Option::label).containsExactly("Masan");
        verify(suggestions).configureSimilarity(properties.getSuggestSimilarity());
        verify(suggestions)
                .similarWithConfiguredThreshold(
                        "massan", SuggestionService.KINDS, properties.getSuggestLimit());
        verifyNoMoreInteractions(suggestions);
    }

    @Test
    void hyphensOnlySeparateSegmentsWhenAdjacentToWhitespace() {
        when(repository.exact(any()))
                .thenReturn(
                        List.of(
                                new ExactPhrase(
                                        "coca-cola",
                                        new Option("COMPANY", 1L, null, "Coca-Cola"))));
        assertThat(parser.parse("Coca-Cola").chips().getFirst().type()).isEqualTo("COMPANY");
        assertThat(parser.parse("Bà Rịa-Vũng Tàu").chips().getFirst().text())
                .isEqualTo("Bà Rịa-Vũng Tàu");
        for (String text : List.of("A - B", "A -B", "A- B", "A,B", "A|B")) {
            assertThat(parser.parse(text).chips())
                    .extracting(c -> c.text())
                    .containsExactly("A", "B");
        }
    }

    @Test
    void similarityThresholdIsConfiguredOnceForMultipleRangesAndCompanyHintAppliesImmediately() {
        when(repository.exact(any())).thenReturn(List.of());
        when(suggestions.similarWithConfiguredThreshold(anyString(), anyList(), anyInt()))
                .thenReturn(
                        List.of(
                                new Suggestion("PRODUCT", null, null, "X", null, 0),
                                new Suggestion("COMPANY", 2L, null, "X", null, 0)));
        var chips = parser.parse("tại Massan in Qzx | Wzx").chips();
        assertThat(chips).extracting(c -> c.text()).containsExactly("Massan", "Qzx", "Wzx");
        assertThat(chips.getFirst().candidates())
                .extracting(Option::kind)
                .containsExactly("COMPANY");
        assertThat(chips.get(1).candidates())
                .extracting(Option::kind)
                .containsExactly("PRODUCT", "COMPANY");
        verify(suggestions).configureSimilarity(properties.getSuggestSimilarity());
        verify(suggestions)
                .similarWithConfiguredThreshold(
                        "massan",
                        List.of("TITLE", "COMPANY", "PRODUCT", "DOMAIN"),
                        properties.getSuggestLimit());
        verify(suggestions)
                .similarWithConfiguredThreshold(
                        "qzx",
                        List.of("TITLE", "COMPANY", "PRODUCT", "DOMAIN"),
                        properties.getSuggestLimit());
        verify(suggestions)
                .similarWithConfiguredThreshold(
                        "wzx",
                        List.of("TITLE", "COMPANY", "PRODUCT", "DOMAIN"),
                        properties.getSuggestLimit());
        verifyNoMoreInteractions(suggestions);
    }

    @Test
    void droppedTrailingConnectorsDoNotMarkResponseTruncated() {
        properties.setMaxChips(1);
        when(repository.exact(any())).thenReturn(List.of());
        assertThat(parser.parse("Qzx tại ở").truncated()).isFalse();
        assertThat(parser.parse("Qzx tại Wzx").truncated()).isTrue();
    }
}
