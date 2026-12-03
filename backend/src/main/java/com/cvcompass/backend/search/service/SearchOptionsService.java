package com.cvcompass.backend.search.service;

import com.cvcompass.backend.search.dto.SearchOptionsResponse;
import com.cvcompass.backend.search.repository.SearchInputRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class SearchOptionsService {
    private final SearchInputRepository repository;

    public SearchOptionsService(SearchInputRepository repository) {
        this.repository = repository;
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public SearchOptionsResponse options() {
        return repository.options();
    }
}
