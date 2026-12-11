package com.cvcompass.backend.search.dto;

import java.util.List;

public record SearchOptionsResponse(
        List<Province> provinces,
        List<Label> languages,
        List<Label> domains,
        List<ProvinceAlias> provinceAliases) {
    /** `code` is the PROVINCE_NAMES key; status is CURRENT or FORMER. */
    public record Province(String code, String name, String status) {}

    public record Label(String code, String label) {}

    public record ProvinceAlias(String alias, String code) {}
}
