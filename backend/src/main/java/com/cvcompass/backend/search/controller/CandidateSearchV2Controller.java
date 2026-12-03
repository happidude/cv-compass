package com.cvcompass.backend.search.controller;

import com.cvcompass.backend.search.config.SearchV2Properties;
import com.cvcompass.backend.search.dto.CandidateSearchV2Page;
import com.cvcompass.backend.search.dto.CandidateSearchV2Request;
import com.cvcompass.backend.search.dto.SearchOptionsResponse;
import com.cvcompass.backend.search.dto.SearchParseResponse;
import com.cvcompass.backend.search.dto.SearchPersonRequest;
import com.cvcompass.backend.search.dto.SearchPersonResponse;
import com.cvcompass.backend.search.dto.SearchTextRequest;
import com.cvcompass.backend.search.dto.Suggestion;
import com.cvcompass.backend.search.dto.SuggestionRequest;
import com.cvcompass.backend.search.service.CandidateSearchV2Service;
import com.cvcompass.backend.search.service.SearchOptionsService;
import com.cvcompass.backend.search.service.SearchParseService;
import com.cvcompass.backend.search.service.SearchPersonService;
import com.cvcompass.backend.search.service.SuggestionService;
import java.util.List;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.JsonNode;

@RestController
@RequestMapping("/api/candidates/search/v2")
@ConditionalOnProperty(name = "cv.search.v2.enabled", havingValue = "true")
public class CandidateSearchV2Controller {
    private final SuggestionService service;
    private final CandidateSearchV2Service search;
    private final SearchParseService parser;
    private final SearchOptionsService options;
    private final SearchPersonService person;
    private final SearchV2Properties properties;

    public CandidateSearchV2Controller(
            SuggestionService service,
            CandidateSearchV2Service search,
            SearchParseService parser,
            SearchOptionsService options,
            SearchPersonService person,
            SearchV2Properties properties) {
        this.service = service;
        this.search = search;
        this.parser = parser;
        this.options = options;
        this.person = person;
        this.properties = properties;
    }

    @PostMapping
    public CandidateSearchV2Page search(@RequestBody JsonNode body) {
        return search.search(CandidateSearchV2Request.from(body));
    }

    @PostMapping("/suggest")
    public List<Suggestion> suggest(@RequestBody JsonNode body) {
        var request = SuggestionRequest.from(body);
        return service.suggest(request.text(), request.kinds());
    }

    @PostMapping("/parse")
    public SearchParseResponse parse(@RequestBody JsonNode body) {
        return parser.parse(SearchTextRequest.text(body, properties.getParseMaxLength()));
    }

    @GetMapping("/options")
    public SearchOptionsResponse options() {
        return options.options();
    }

    @PostMapping("/person")
    public SearchPersonResponse person(@RequestBody JsonNode body) {
        return person.search(SearchPersonRequest.from(body, properties.getPersonMaxLength()));
    }
}
