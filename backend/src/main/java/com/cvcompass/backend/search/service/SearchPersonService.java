package com.cvcompass.backend.search.service;

import com.cvcompass.backend.search.config.SearchV2Properties;
import com.cvcompass.backend.search.dto.SearchPersonRequest;
import com.cvcompass.backend.search.dto.SearchPersonRequest.Mode;
import com.cvcompass.backend.search.dto.SearchPersonResponse;
import com.cvcompass.backend.search.exception.SearchFailure;
import com.cvcompass.backend.search.repository.SearchInputRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class SearchPersonService {
    private final SearchInputRepository repository;
    private final SearchV2Properties properties;

    public SearchPersonService(SearchInputRepository repository, SearchV2Properties properties) {
        this.repository = repository;
        this.properties = properties;
    }

    @Transactional(readOnly = true)
    public SearchPersonResponse search(SearchPersonRequest request) {
        String text = request.text();
        boolean phone =
                text.replaceAll("[\\p{javaWhitespace}.()\\-]", "").matches("(?:\\+84)?[0-9]{9,15}");
        Mode mode =
                request.mode() != null
                        ? request.mode()
                        : text.contains("@") ? Mode.EMAIL : phone ? Mode.PHONE : Mode.NAME;
        String normalized =
                switch (mode) {
                    case EMAIL -> PersonFields.email(text);
                    case PHONE -> phone ? PersonFields.phone(text) : null;
                    case NAME -> PersonFields.name(text);
                };
        if (normalized == null || normalized.isEmpty()) {
            throw new SearchFailure("text", "invalid value for the selected mode");
        }
        return new SearchPersonResponse(
                mode, repository.person(mode, normalized, properties.getMaxLimit()));
    }
}
