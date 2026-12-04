package com.cvcompass.backend.search.controller;

import com.cvcompass.backend.search.dto.CandidateSearchV2Page;
import com.cvcompass.backend.search.dto.CandidateSearchV2Request;
import com.cvcompass.backend.search.dto.Suggestion;
import com.cvcompass.backend.search.dto.SuggestionRequest;
import com.cvcompass.backend.search.service.CandidateSearchV2Service;
import com.cvcompass.backend.search.service.SuggestionService;
import java.util.List;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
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

    public CandidateSearchV2Controller(SuggestionService service, CandidateSearchV2Service search) {
        this.service = service;
        this.search = search;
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
}
