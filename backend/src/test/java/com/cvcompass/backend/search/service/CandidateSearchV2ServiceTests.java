package com.cvcompass.backend.search.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.cvcompass.backend.catalog.api.CatalogLookup;
import com.cvcompass.backend.search.config.SearchClock;
import com.cvcompass.backend.search.config.SearchV2Properties;
import com.cvcompass.backend.search.dto.CandidateSearchV2Page.Result;
import com.cvcompass.backend.search.dto.CandidateSearchV2Request;
import com.cvcompass.backend.search.repository.CandidateSearchV2Repository;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

class CandidateSearchV2ServiceTests {
    @Test
    void fetchesEvidenceAfterTrimmingTheLookaheadRow() {
        var catalog = mock(CatalogLookup.class);
        var repository = mock(CandidateSearchV2Repository.class);
        var properties = new SearchV2Properties();
        var service =
                new CandidateSearchV2Service(
                        catalog, repository, properties, mock(SearchClock.class));
        var request =
                CandidateSearchV2Request.from(
                        new ObjectMapper()
                                .readTree(
                                        "{\"position\":{\"freeText\":[\"synthetic\"]},\"limit\":1}"));
        when(catalog.titles(anyList())).thenReturn(Map.of());
        when(catalog.companies(anyList())).thenReturn(Map.of());
        when(repository.activeDomains()).thenReturn(List.of());
        when(repository.activeProvinces()).thenReturn(List.of());
        var first = hit(12);
        var extra = hit(11);
        when(repository.search(request, properties, 1)).thenReturn(List.of(first, extra));
        when(repository.results(request, properties, List.of(first)))
                .thenReturn(List.of(first.result()));

        var page = service.search(request);

        verify(repository).results(request, properties, List.of(first));
        assertThat(page.content()).containsExactly(first.result());
        assertThat(page.hasNext()).isTrue();
        assertThat(page.nextCursor()).isNotBlank();
    }

    private CandidateSearchV2Repository.Hit hit(long id) {
        return new CandidateSearchV2Repository.Hit(
                new Result(
                        id,
                        "Synthetic",
                        "EXACT",
                        BigDecimal.ONE,
                        null,
                        List.of(),
                        List.of(),
                        null,
                        false,
                        false),
                1,
                UUID.randomUUID(),
                false);
    }
}
