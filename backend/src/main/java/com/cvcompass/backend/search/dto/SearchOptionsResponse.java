package com.cvcompass.backend.search.dto;

import java.util.List;

public record SearchOptionsResponse(
        List<Province> provinces,
        List<Label> languages,
        List<Label> domains,
        List<ProvinceAlias> provinceAliases) {
    public record Province(String code, String name) {}

    public record Label(String code, String label) {}

    public record ProvinceAlias(String alias, String code) {}
}
