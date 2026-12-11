package com.cvcompass.backend.search.repository;

import com.cvcompass.backend.catalog.api.CatalogText;

/** The single rule turning a CV province name into its CATALOG.PROVINCE_NAMES key. */
public final class ProvinceKeys {
    /** SQL fragment: a name is selectable unless it maps to a deactivated current province. */
    public static final String VISIBLE =
            "(\"CURRENT_CODE\" IS NULL OR EXISTS (SELECT 1 FROM \"CATALOG\".\"PROVINCES\" p"
                    + " WHERE p.\"CODE\"=\"CURRENT_CODE\" AND p.\"ACTIVE\"))";

    private ProvinceKeys() {}

    /** Thừa Thiên Huế is the former name of Huế, so both share the key "hue". */
    public static String key(String provinceName) {
        if (provinceName == null) return null;
        String folded = CatalogText.fold(provinceName);
        return "thua thien hue".equals(folded) ? "hue" : folded;
    }
}
