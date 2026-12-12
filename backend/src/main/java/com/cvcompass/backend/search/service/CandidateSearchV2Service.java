package com.cvcompass.backend.search.service;

import com.cvcompass.backend.catalog.api.CatalogLookup;
import com.cvcompass.backend.search.config.SearchClock;
import com.cvcompass.backend.search.config.SearchV2Properties;
import com.cvcompass.backend.search.dto.CandidateSearchV2Page;
import com.cvcompass.backend.search.dto.CandidateSearchV2Request;
import com.cvcompass.backend.search.dto.SearchV2Cursor;
import com.cvcompass.backend.search.exception.SearchFailure;
import com.cvcompass.backend.search.repository.CandidateSearchV2Repository;
import java.time.Year;
import java.util.List;
import java.util.Set;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class CandidateSearchV2Service {
    private final CatalogLookup catalog;
    private final CandidateSearchV2Repository repository;
    private final SearchV2Properties properties;
    private final SearchClock clock;

    public CandidateSearchV2Service(
            CatalogLookup catalog,
            CandidateSearchV2Repository repository,
            SearchV2Properties properties,
            SearchClock clock) {
        this.catalog = catalog;
        this.repository = repository;
        this.properties = properties;
        this.clock = clock;
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public CandidateSearchV2Page search(CandidateSearchV2Request request) {
        int limit = validate(request);
        SearchV2Cursor.decode(request);
        var rows = repository.search(request, properties, limit);
        var page = rows.subList(0, Math.min(rows.size(), limit));
        String nextCursor = null;
        if (rows.size() > limit) {
            var last = page.getLast();
            nextCursor =
                    new SearchV2Cursor(
                                    last.rank(),
                                    last.result().viaReference(),
                                    last.kinds(),
                                    last.groupKinds(),
                                    last.result().score(),
                                    last.result().id(),
                                    SearchV2Cursor.fingerprint(request))
                            .encode();
        }
        return new CandidateSearchV2Page(
                repository.results(request, properties, page), nextCursor, rows.size() > limit);
    }

    private int validate(CandidateSearchV2Request r) {
        var p = r.position();
        var f = r.filters();
        if (p.chips() == 0 && !f.present())
            throw new SearchFailure("body", "at least one condition is required");
        if (p.chips() > properties.getMaxChips())
            throw new SearchFailure("position", "too many chips");
        requireIds(
                p.titles().ids(), catalog.titles(p.titles().ids()).keySet(), "position.titles.ids");
        requireIds(
                p.companies().ids(),
                catalog.companies(p.companies().ids()).keySet(),
                "position.companies.ids");
        requireCodes(
                p.products().domains(), repository.activeDomains(), "position.products.domains");
        requireCodes(f.provinces(), repository.activeProvinces(), "filters.provinces");
        if (f.birthYear() != null) {
            var y = f.birthYear();
            if (y.from() == null && y.to() == null)
                throw new SearchFailure("filters.birthYear", "at least one bound is required");
            int year = Year.now(clock.clock()).getValue();
            if (y.from() != null && (y.from() < 1900 || y.from() > year))
                throw new SearchFailure(
                        "filters.birthYear.from", "must be between 1900 and the current year");
            if (y.to() != null && (y.to() < 1900 || y.to() > year))
                throw new SearchFailure(
                        "filters.birthYear.to", "must be between 1900 and the current year");
            if (y.from() != null && y.to() != null && y.from() > y.to())
                throw new SearchFailure("filters.birthYear", "from must not exceed to");
        }
        if (f.gender() != null && !List.of("MALE", "FEMALE").contains(f.gender()))
            throw new SearchFailure("filters.gender", "must be MALE or FEMALE");
        if (f.languages().size() > 10)
            throw new SearchFailure("filters.languages", "must contain at most 10 languages");
        for (int i = 0; i < f.languages().size(); i++) {
            if (!f.languages().get(i).matches("^[a-z]{2}$"))
                throw new SearchFailure(
                        "filters.languages[" + i + "]", "must be a two-letter lowercase code");
        }
        int limit = r.limit() == null ? properties.getDefaultLimit() : r.limit();
        if (limit < 1 || limit > properties.getMaxLimit())
            throw new SearchFailure("limit", "outside the configured range");
        return limit;
    }

    private static void requireIds(List<Long> ids, Set<Long> known, String field) {
        for (int i = 0; i < ids.size(); i++) {
            if (!known.contains(ids.get(i)))
                throw new SearchFailure(
                        field + "[" + i + "]", "ID must exist with the requested kind");
        }
    }

    private static void requireCodes(List<String> codes, List<String> known, String field) {
        for (int i = 0; i < codes.size(); i++) {
            if (!known.contains(codes.get(i)))
                throw new SearchFailure(field + "[" + i + "]", "must be an active code");
        }
    }
}
