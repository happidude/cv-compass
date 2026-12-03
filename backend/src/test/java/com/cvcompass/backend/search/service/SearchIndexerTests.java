package com.cvcompass.backend.search.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.cvcompass.backend.candidate.catalogapi.CatalogLinks;
import com.cvcompass.backend.candidate.metrics.ExperienceMetrics;
import com.cvcompass.backend.catalog.api.CatalogLookup;
import com.cvcompass.backend.search.dto.IndexSnapshot;
import com.cvcompass.backend.search.repository.SearchIndexRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class SearchIndexerTests {
    @Test
    void birthYearUsesTheInjectedClock() {
        var candidates = mock(CatalogLinks.class);
        when(candidates.lockIndexProfile(1L))
                .thenReturn(
                        Optional.of(
                                new CatalogLinks.IndexProfile(
                                        null, null, null, null, "2099", null, null)));
        var repository = mock(SearchIndexRepository.class);
        Clock clock = Clock.fixed(Instant.parse("2099-01-01T00:00:00Z"), ZoneOffset.UTC);
        var indexer =
                new SearchIndexer(
                        candidates,
                        mock(CatalogLookup.class),
                        repository,
                        mock(ExperienceMetrics.class),
                        clock);

        indexer.rebuild(1L);

        var snapshot = ArgumentCaptor.forClass(IndexSnapshot.class);
        verify(repository).upsert(snapshot.capture());
        assertThat(snapshot.getValue().birthYear()).isEqualTo(2099);
    }
}
