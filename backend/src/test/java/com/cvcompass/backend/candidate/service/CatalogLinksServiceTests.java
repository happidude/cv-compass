package com.cvcompass.backend.candidate.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.cvcompass.backend.candidate.catalogapi.CatalogLinks.ExperienceLink;
import com.cvcompass.backend.candidate.dto.Experience;
import com.cvcompass.backend.candidate.dto.ExperienceReadRow;
import com.cvcompass.backend.candidate.repository.CandidateProfileRepository;
import com.cvcompass.backend.candidate.repository.CatalogLinkRepository;
import com.cvcompass.backend.ingestion.candidateapi.CandidateDocuments;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class CatalogLinksServiceTests {
    @Test
    void experienceGroupsSkipSourcesMissingFromCatalogRows() {
        var repository = mock(CatalogLinkRepository.class);
        var profiles = mock(CandidateProfileRepository.class);
        var documents = mock(CandidateDocuments.class);
        UUID present = UUID.randomUUID();
        UUID missing = UUID.randomUUID();
        when(profiles.experiences(1L)).thenReturn(List.of(row(present), row(missing)));
        when(documents.list(1L)).thenReturn(List.of());
        when(repository.experiences(1L))
                .thenReturn(
                        List.of(
                                new ExperienceLink(
                                        present,
                                        1L,
                                        null,
                                        null,
                                        null,
                                        null,
                                        "Synthetic employer",
                                        null,
                                        "Synthetic title",
                                        null,
                                        null,
                                        null,
                                        null,
                                        null,
                                        null,
                                        null,
                                        false,
                                        null,
                                        "{}")));

        var service = new CatalogLinksService(repository, profiles, documents);
        assertThat(service.experienceGroups(1L))
                .singleElement()
                .satisfies(
                        group -> {
                            assertThat(group.experienceId()).isEqualTo(present);
                            assertThat(group.groupId()).isEqualTo(present);
                            assertThat(group.titleRaw()).isEqualTo("Synthetic title");
                            assertThat(group.companyRaw()).isEqualTo("Synthetic employer");
                        });
    }

    private ExperienceReadRow row(UUID id) {
        return new ExperienceReadRow(
                new Experience(id, "UNVERIFIED", "MAPPING", null, null, null),
                null,
                null,
                null,
                null,
                false,
                null,
                null);
    }
}
