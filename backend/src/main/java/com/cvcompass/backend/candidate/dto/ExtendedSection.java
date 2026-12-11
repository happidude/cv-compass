package com.cvcompass.backend.candidate.dto;

import java.util.Arrays;
import java.util.List;
import java.util.Optional;

/** Body section name, table, and the value columns (after the common ones) in parse order. */
public enum ExtendedSection {
    PRODUCTS(
            "products",
            "EXPERIENCE_PRODUCTS",
            "NAME_RAW,NAME_FOLDED,CLIENT_RAW,CLIENT_FOLDED,DOMAIN_CODE,DOMAIN_OTHER_LABEL"),
    SKILLS("skills", "SKILLS", "NAME_RAW,NAME_FOLDED"),
    EDUCATION(
            "education",
            "EDUCATIONS",
            "SCHOOL_RAW,SCHOOL_FOLDED,DEGREE_RAW,DEGREE_LEVEL,MAJOR_RAW,MAJOR_FOLDED,"
                    + "START_DATE,START_PRECISION,END_DATE,END_PRECISION"),
    LANGUAGES("languages", "LANGUAGES", "LANGUAGE_RAW,LANGUAGE_FOLDED,LANGUAGE_CODE,LEVEL_RAW"),
    CERTIFICATES("certificates", "CERTIFICATES", "NAME_RAW,NAME_FOLDED,ISSUER_RAW,YEAR"),
    REFERENCES(
            "references",
            "REFERENCES",
            "NAME_RAW,NAME_FOLDED,TITLE_RAW,TITLE_FOLDED,COMPANY_RAW,COMPANY_FOLDED,"
                    + "RELATION_RAW,RELATION_CODE,EMAIL,PHONE"),
    ACHIEVEMENTS("achievements", "ACHIEVEMENTS", "KIND,NAME_RAW,NAME_FOLDED,ORGANIZATION_RAW,YEAR"),
    SALARIES(
            "salaries",
            "SALARIES",
            "KIND,RAW,MIN_AMOUNT,MAX_AMOUNT,CURRENCY,PERIOD,TAX_BASIS,NEGOTIABLE"),
    LINKS("links", "LINKS", "URL_RAW,URL_NORMALIZED,KIND,SOURCE");

    public final String body;
    public final String table;
    public final List<String> columns;

    ExtendedSection(String body, String table, String columns) {
        this.body = body;
        this.table = table;
        this.columns = Arrays.asList(columns.split(","));
    }

    public static Optional<ExtendedSection> of(String body) {
        return Arrays.stream(values()).filter(s -> s.body.equals(body)).findFirst();
    }
}
