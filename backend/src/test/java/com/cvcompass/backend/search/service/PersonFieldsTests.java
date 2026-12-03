package com.cvcompass.backend.search.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;

class PersonFieldsTests {
    private static final Clock CLOCK =
            Clock.fixed(Instant.parse("2026-12-02T00:00:00Z"), ZoneOffset.UTC);

    @Test
    void genderOnlyAcceptsExplicitFoldedValues() {
        for (String raw : new String[] {"MALE", " nam "})
            assertThat(PersonFields.gender(raw)).isEqualTo("MALE");
        for (String raw : new String[] {"Female", " NỮ "})
            assertThat(PersonFields.gender(raw)).isEqualTo("FEMALE");
        for (String raw : new String[] {null, "", "unknown", "man", "nam/nữ"})
            assertThat(PersonFields.gender(raw)).isNull();
    }

    @Test
    void birthYearValidatesCompleteAndPartialDatesWithoutInferringAge() {
        for (String raw : new String[] {"2000", "2000-02", "2000-02-29", "29/02/2000"})
            assertThat(PersonFields.birthYear(raw, CLOCK)).isEqualTo(2000);
        for (String raw :
                new String[] {
                    null,
                    "",
                    "26 tuổi",
                    "1899",
                    "2027",
                    "2001-02-29",
                    "2000-13",
                    "31/04/2000",
                    "1/2/2000",
                    "2000-1",
                    "2000-01-01 extra"
                }) assertThat(PersonFields.birthYear(raw, CLOCK)).isNull();
        assertThat(PersonFields.birthYear("1900", CLOCK)).isEqualTo(1900);
        assertThat(PersonFields.birthYear("2026", CLOCK)).isEqualTo(2026);
        var future = Clock.fixed(Instant.parse("2200-01-01T00:00:00Z"), ZoneOffset.UTC);
        assertThat(PersonFields.birthYear("2100", future)).isEqualTo(2100);
        assertThat(PersonFields.birthYear("2101", future)).isNull();
    }

    @Test
    void emailTrimsAndLowercasesTheWholeValue() {
        assertThat(PersonFields.email(" Synthetic.User@EXAMPLE.COM "))
                .isEqualTo("synthetic.user@example.com");
        assertThat(PersonFields.email(null)).isNull();
        assertThat(PersonFields.email("  ")).isNull();
    }

    @Test
    void phoneUsesOnlyTheFirstNumberAndAsciiDigitsWithinBounds() {
        for (String raw :
                new String[] {
                    "+84 (912) 345-678 / 0999999999",
                    "84912345678,0999999999",
                    "0912.345.678;0999999999"
                }) assertThat(PersonFields.phone(raw)).isEqualTo("0912345678");
        assertThat(PersonFields.phone("123456789")).isEqualTo("123456789");
        assertThat(PersonFields.phone("123456789012345")).isEqualTo("123456789012345");
        for (String raw :
                new String[] {
                    null,
                    "",
                    "12345678",
                    "1234567890123456",
                    "/0912345678",
                    "invalid;0912345678",
                    "１２３４５６７８９"
                }) assertThat(PersonFields.phone(raw)).isNull();
    }

    @Test
    void nameUsesCatalogFolding() {
        assertThat(PersonFields.name("  Synthetic Nguyễn ĐỖ  ")).isEqualTo("synthetic nguyen do");
        assertThat(PersonFields.name(null)).isNull();
        assertThat(PersonFields.name("  ")).isEmpty();
    }
}
