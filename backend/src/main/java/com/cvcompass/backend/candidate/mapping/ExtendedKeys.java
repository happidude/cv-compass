package com.cvcompass.backend.candidate.mapping;

/** Normalized merge/dedup keys of extended items; shared by the read merge and publication. */
public final class ExtendedKeys {
    private ExtendedKeys() {}

    /** Skills and certificates: the folded name. */
    public static String name(String nameFolded) {
        return nz(nameFolded);
    }

    /** LANGUAGE_CODE when known (so "Tiếng Anh" and "English" merge), else the folded name. */
    public static String language(String code, String languageFolded) {
        return code != null ? code : nz(languageFolded);
    }

    public static String education(
            String schoolFolded, String degreeLevel, String majorFolded, String start, String end) {
        return String.join(
                "|", nz(schoolFolded), nz(degreeLevel), nz(majorFolded), nz(start), nz(end));
    }

    public static String reference(String nameFolded, String titleFolded, String companyFolded) {
        return String.join("|", nz(nameFolded), nz(titleFolded), nz(companyFolded));
    }

    public static String achievement(String kind, String nameFolded) {
        return kind + "|" + nz(nameFolded);
    }

    /** A salary is identified by its kind (CURRENT/EXPECTED); a link by its normalized URL. */
    public static String single(String value) {
        return nz(value);
    }

    /** A product is identified within its position (or merged position group). */
    public static String product(Object position, String nameFolded) {
        return position + "|" + nz(nameFolded);
    }

    private static String nz(String value) {
        return value == null ? "" : value;
    }
}
