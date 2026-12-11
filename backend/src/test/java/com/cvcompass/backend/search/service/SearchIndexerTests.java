package com.cvcompass.backend.search.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.cvcompass.backend.candidate.catalogapi.CatalogLinks;
import com.cvcompass.backend.candidate.metrics.ExperienceMetrics;
import com.cvcompass.backend.catalog.api.CatalogLookup;
import com.cvcompass.backend.search.config.SearchClock;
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
                                        null, null, null, null, "2099", null, null, null, null)));
        var repository = mock(SearchIndexRepository.class);
        Clock clock = Clock.fixed(Instant.parse("2099-01-01T00:00:00Z"), ZoneOffset.UTC);
        var indexer =
                new SearchIndexer(
                        candidates,
                        mock(CatalogLookup.class),
                        repository,
                        mock(ExperienceMetrics.class),
                        new SearchClock(clock));

        indexer.rebuild(1L);

        var snapshot = ArgumentCaptor.forClass(IndexSnapshot.class);
        verify(repository).upsert(snapshot.capture());
        assertThat(snapshot.getValue().birthYear()).isEqualTo(2099);
    }

    @Test
    void recognizedCanonicalLocationWithoutCatalogAliasKeepsProvinceCodeNull() {
        var candidates = mock(CatalogLinks.class);
        when(candidates.lockIndexProfile(1L))
                .thenReturn(
                        Optional.of(
                                new CatalogLinks.IndexProfile(
                                        null, "Hà Nội", null, null, null, null, null, null, null)));
        var repository = mock(SearchIndexRepository.class);
        when(repository.provinceCode("ha noi")).thenReturn(null);
        var indexer =
                new SearchIndexer(
                        candidates,
                        mock(CatalogLookup.class),
                        repository,
                        mock(ExperienceMetrics.class),
                        new SearchClock(Clock.systemUTC()));

        indexer.rebuild(1L);

        verify(repository).provinceCode("ha noi");
        var snapshot = ArgumentCaptor.forClass(IndexSnapshot.class);
        verify(repository).upsert(snapshot.capture());
        assertThat(snapshot.getValue().province()).isEqualTo("Hà Nội");
        assertThat(snapshot.getValue().provinceCode()).isNull();
    }

    @Test
    void provinceKeysComeFromTheRepositoryForLocationAndHometown() {
        var candidates = mock(CatalogLinks.class);
        when(candidates.lockIndexProfile(1L))
                .thenReturn(
                        Optional.of(
                                new CatalogLinks.IndexProfile(
                                        null,
                                        "Hà Nội",
                                        null,
                                        null,
                                        null,
                                        null,
                                        null,
                                        "Xã Synthetic, tỉnh Bình Dương",
                                        null)));
        var repository = mock(SearchIndexRepository.class);
        when(repository.provinceKey("Hà Nội")).thenReturn("ha noi");
        when(repository.provinceKey("Bình Dương")).thenReturn("binh duong");
        var indexer =
                new SearchIndexer(
                        candidates,
                        mock(CatalogLookup.class),
                        repository,
                        mock(ExperienceMetrics.class),
                        new SearchClock(Clock.systemUTC()));

        indexer.rebuild(1L);

        var snapshot = ArgumentCaptor.forClass(IndexSnapshot.class);
        verify(repository).upsert(snapshot.capture());
        assertThat(snapshot.getValue().locationProvinceKey()).isEqualTo("ha noi");
        assertThat(snapshot.getValue().hometownProvinceKey()).isEqualTo("binh duong");
        var link = ArgumentCaptor.forClass(CatalogLinks.ProfileLink.class);
        verify(candidates).metrics(eq(1L), link.capture());
        assertThat(link.getValue().hometownProvince()).isEqualTo("Bình Dương");
    }
}
