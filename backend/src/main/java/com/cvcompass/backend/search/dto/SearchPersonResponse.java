package com.cvcompass.backend.search.dto;

import com.cvcompass.backend.search.dto.SearchPersonRequest.Mode;
import java.util.List;

public record SearchPersonResponse(Mode mode, List<Person> content) {
    public record Person(long id, String fullName, String bestTitle, String bestCompany) {}
}
