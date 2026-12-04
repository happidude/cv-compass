package com.cvcompass.backend.search.service;

import com.cvcompass.backend.catalog.api.CatalogText;
import java.time.Clock;
import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.Year;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.time.format.ResolverStyle;
import java.util.Locale;

/** Conservative personal field normalization for the search projection. */
public final class PersonFields {
    private static final DateTimeFormatter SLASH_DATE =
            DateTimeFormatter.ofPattern("dd/MM/uuuu").withResolverStyle(ResolverStyle.STRICT);

    private PersonFields() {}

    public static String gender(String raw) {
        String folded = CatalogText.fold(raw);
        if (folded == null) return null;
        return switch (folded) {
            case "male", "nam" -> "MALE";
            case "female", "nu" -> "FEMALE";
            default -> null;
        };
    }

    public static Integer birthYear(String raw, Clock clock) {
        if (raw == null) return null;
        String value = raw.trim();
        try {
            int year;
            if (value.matches("[0-9]{4}")) year = Integer.parseInt(value);
            else if (value.matches("[0-9]{4}-[0-9]{2}")) year = YearMonth.parse(value).getYear();
            else if (value.matches("[0-9]{4}-[0-9]{2}-[0-9]{2}"))
                year = LocalDate.parse(value).getYear();
            else if (value.matches("[0-9]{2}/[0-9]{2}/[0-9]{4}"))
                year = LocalDate.parse(value, SLASH_DATE).getYear();
            else return null;
            // V19 also bounds the stored year, even if the clock advances beyond 2100.
            return year >= 1900 && year <= Math.min(Year.now(clock).getValue(), 2100) ? year : null;
        } catch (DateTimeException | NumberFormatException error) {
            return null;
        }
    }

    public static String email(String raw) {
        return raw == null ? null : nonEmpty(raw.trim().toLowerCase(Locale.ROOT));
    }

    public static String phone(String raw) {
        if (raw == null) return null;
        String value = raw.split("[/,;]", -1)[0].replaceAll("[^0-9]", "");
        if (value.startsWith("84")) value = "0" + value.substring(2);
        return value.length() >= 9 && value.length() <= 15 ? value : null;
    }

    public static String name(String raw) {
        return CatalogText.fold(raw);
    }

    public static String nonEmpty(String value) {
        return value == null || value.isEmpty() ? null : value;
    }
}
