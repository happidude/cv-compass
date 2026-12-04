package com.cvcompass.backend.search.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import com.cvcompass.backend.search.config.SearchV2Properties;
import com.cvcompass.backend.search.dto.SearchPersonRequest;
import com.cvcompass.backend.search.dto.SearchPersonRequest.Mode;
import com.cvcompass.backend.search.exception.SearchFailure;
import com.cvcompass.backend.search.repository.SearchInputRepository;
import org.junit.jupiter.api.Test;

class SearchPersonServiceTests {
    private final SearchInputRepository repository = mock(SearchInputRepository.class);
    private final SearchV2Properties properties = new SearchV2Properties();
    private final SearchPersonService service = new SearchPersonService(repository, properties);

    @Test
    void emailDetectionPrecedesPhoneAndKeepsTheWholeNormalizedValue() {
        var response = service.search(new SearchPersonRequest("0909123456@EXAMPLE.INVALID", null));
        assertThat(response.mode()).isEqualTo(Mode.EMAIL);
        verify(repository).person(Mode.EMAIL, "0909123456@example.invalid", 50);
    }

    @Test
    void phoneDetectionAcceptsOnlyApprovedSeparatorsAndDigitBounds() {
        for (String text :
                new String[] {
                    "12345678",
                    "1234567890123456",
                    "phone 0909123456",
                    "+1 909 123 456",
                    "0909123456/0909123457"
                }) {
            assertThat(service.search(new SearchPersonRequest(text, null)).mode())
                    .isEqualTo(Mode.NAME);
        }
        assertThat(service.search(new SearchPersonRequest("123456789", null)).mode())
                .isEqualTo(Mode.PHONE);
        verify(repository).person(Mode.PHONE, "123456789", 50);
        assertThat(service.search(new SearchPersonRequest("123456789012345", null)).mode())
                .isEqualTo(Mode.PHONE);
        verify(repository).person(Mode.PHONE, "123456789012345", 50);
    }

    @Test
    void forcedNameOverridesAutomaticEmailDetection() {
        assertThat(
                        service.search(
                                        new SearchPersonRequest(
                                                "Synthetic@EXAMPLE.INVALID", Mode.NAME))
                                .mode())
                .isEqualTo(Mode.NAME);
        verify(repository).person(Mode.NAME, "synthetic@example.invalid", 50);
    }

    @Test
    void invalidForcedPhoneNeverQueriesOrEchoesTheInput() {
        String text = "private-invalid-phone";
        assertThatThrownBy(() -> service.search(new SearchPersonRequest(text, Mode.PHONE)))
                .isInstanceOf(SearchFailure.class)
                .hasMessage("VALIDATION_ERROR");
        verifyNoInteractions(repository);
    }
}
