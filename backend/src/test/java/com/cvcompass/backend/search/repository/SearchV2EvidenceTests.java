package com.cvcompass.backend.search.repository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;

import com.cvcompass.backend.search.config.SearchV2Properties;
import com.cvcompass.backend.search.dto.CandidateSearchV2Page.Result;
import com.cvcompass.backend.search.dto.CandidateSearchV2Request;
import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.jdbc.core.RowCallbackHandler;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.core.namedparam.SqlParameterSource;
import tools.jackson.databind.ObjectMapper;

class SearchV2EvidenceTests {
    private final NamedParameterJdbcTemplate jdbc = mock(NamedParameterJdbcTemplate.class);
    private final SearchV2Evidence evidence = new SearchV2Evidence(jdbc);
    private final SearchV2Properties properties = new SearchV2Properties();
    private final ObjectMapper json = new ObjectMapper();

    @Test
    void resolvesTheWholePageWithOneQuery() {
        var request =
                CandidateSearchV2Request.from(
                        json.readTree("{\"position\":{\"freeText\":[\"synthetic\"]}}"));
        var first = hit(11, false);
        var second = hit(12, true);
        evidence.matches(request, properties, List.of(first, second));
        var sql = ArgumentCaptor.forClass(String.class);
        var parameters = ArgumentCaptor.forClass(SqlParameterSource.class);
        verify(jdbc).query(sql.capture(), parameters.capture(), any(RowCallbackHandler.class));
        verifyNoMoreInteractions(jdbc);
        assertThat(sql.getValue()).contains("PARTITION BY candidate_id,key");
        assertThat(parameters.getValue().getValue("candidate0")).isEqualTo(11L);
        assertThat(parameters.getValue().getValue("group0")).isEqualTo(first.groupId());
        assertThat(parameters.getValue().getValue("singleton0")).isEqualTo(false);
        assertThat(parameters.getValue().getValue("candidate1")).isEqualTo(12L);
        assertThat(parameters.getValue().getValue("group1")).isEqualTo(second.groupId());
        assertThat(parameters.getValue().getValue("singleton1")).isEqualTo(true);
    }

    @Test
    void equivalentTitlesUseTheSharedCatalogPredicateInOnePageQuery() {
        var request =
                CandidateSearchV2Request.from(
                        json.readTree("{\"position\":{\"titles\":{\"ids\":[1]}}}"));
        evidence.matches(request, properties, List.of(hit(11, false), hit(12, false)));
        var sql = ArgumentCaptor.forClass(String.class);
        verify(jdbc)
                .query(sql.capture(), any(SqlParameterSource.class), any(RowCallbackHandler.class));
        verifyNoMoreInteractions(jdbc);
        assertThat(sql.getValue()).contains(SearchV2Titles.EQUIVALENT);
    }

    @Test
    void emptyPagesAndFilterOnlySearchesDoNotQueryEvidence() {
        var position =
                CandidateSearchV2Request.from(
                        json.readTree("{\"position\":{\"freeText\":[\"synthetic\"]}}"));
        var filters =
                CandidateSearchV2Request.from(json.readTree("{\"filters\":{\"gender\":\"MALE\"}}"));
        assertThat(evidence.matches(position, properties, List.of())).isEmpty();
        assertThat(evidence.matches(filters, properties, List.of(hit(11, false)))).isEmpty();
        verifyNoInteractions(jdbc);
    }

    private CandidateSearchV2Repository.Hit hit(long id, boolean singleton) {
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
                singleton);
    }
}
