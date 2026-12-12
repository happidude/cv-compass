package com.cvcompass.backend.search.dto;

import java.util.List;

public record SearchOptionsResponse(
        List<Province> provinces,
        List<Label> languages,
        List<Label> domains,
        List<ProvinceAlias> provinceAliases) {
    /**
     * `code` is the PROVINCE_NAMES key; status is CURRENT or FORMER. `currentName` is the province a
     * FORMER one now belongs to, null for CURRENT.
     */
    public record Province(String code, String name, String status, String currentName) {}

    public record Label(String code, String label) {}

    public record ProvinceAlias(String alias, String code) {}
}
