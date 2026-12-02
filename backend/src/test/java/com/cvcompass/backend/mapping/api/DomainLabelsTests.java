package com.cvcompass.backend.mapping.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.cvcompass.backend.mapping.api.DomainLabels.Domain;
import com.cvcompass.backend.mapping.api.DomainLabels.Entry;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class DomainLabelsTests {
    @Test
    void immutableTableHasStableOrderedCodesAndBidirectionalExactLabels() {
        assertThat(DomainLabels.entries())
                .extracting(Entry::code)
                .containsExactly(
                        "BANKING",
                        "FINTECH_PAYMENTS",
                        "INSURANCE",
                        "SECURITIES_INVESTMENT",
                        "ECOMMERCE_RETAIL",
                        "LOGISTICS",
                        "ERP",
                        "CRM_MARKETING",
                        "HRM",
                        "EDUCATION",
                        "HEALTHCARE",
                        "PHARMA_MEDICAL",
                        "FMCG",
                        "FOOD_BEVERAGE",
                        "AGRICULTURE",
                        "MANUFACTURING",
                        "CONSTRUCTION_REAL_ESTATE",
                        "ENERGY",
                        "TELECOM",
                        "MEDIA_GAME",
                        "TRAVEL_HOSPITALITY",
                        "AUTOMOTIVE",
                        "GOVERNMENT",
                        "CYBERSECURITY",
                        "CLOUD_DEVOPS",
                        "DATA_AI",
                        "OTHER");
        assertThat(DomainLabels.OTHER).isEqualTo("OTHER");
        assertThat(DomainLabels.OTHER_PREFIX).isEqualTo("Khác: ");
        assertThat(DomainLabels.MAX_OTHER_LABEL).isEqualTo(40);
        for (var entry : DomainLabels.entries()) {
            assertThat(DomainLabels.codeOf(entry.label())).contains(entry.code());
            assertThat(DomainLabels.labelOf(entry.code())).contains(entry.label());
            if (!DomainLabels.OTHER.equals(entry.code())) {
                assertThat(DomainLabels.parse(entry.label()))
                        .contains(new Domain(entry.code(), null));
                assertThat(DomainLabels.parse(" \t" + entry.label() + "\n"))
                        .contains(new Domain(entry.code(), null));
                assertThat(
                                DomainLabels.parse(
                                        Normalizer.normalize(entry.label(), Normalizer.Form.NFD)))
                        .contains(new Domain(entry.code(), null));
                assertThat(DomainLabels.parse("Khác: " + entry.label()))
                        .contains(new Domain(entry.code(), null));
            }
        }
        assertThat(DomainLabels.entries()).extracting(Entry::label).doesNotHaveDuplicates();
        assertThatThrownBy(() -> DomainLabels.entries().add(new Entry("FAKE", "Mẫu")))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void rejectsOtherWithoutSpecificLabel() {
        assertThat(DomainLabels.parse("Khác")).isEmpty();
        assertThat(DomainLabels.parse("Khác: Khác")).isEmpty();
        assertThat(DomainLabels.parse(" \tKhác\n")).isEmpty();
        assertThat(DomainLabels.parse(Normalizer.normalize("Khác: Khác", Normalizer.Form.NFD)))
                .isEmpty();
    }

    @Test
    void parsedOtherCodeIsPresentExactlyWhenOtherLabelIsPresent() {
        var inputs = new ArrayList<String>();
        for (var entry : DomainLabels.entries()) {
            if (!DomainLabels.OTHER.equals(entry.code())) {
                inputs.add(entry.label());
                inputs.add(" \t" + entry.label() + "\n");
                inputs.add(Normalizer.normalize(entry.label(), Normalizer.Form.NFD));
                inputs.add("Khác: " + entry.label());
            }
        }
        inputs.addAll(
                List.of(
                        " \tKhác:   Vệ Tinh Mẫu  \t",
                        "Khác:Mẫu",
                        Normalizer.normalize("Khác: Đám Mây Mẫu", Normalizer.Form.NFD),
                        "Khác: ngân hàng",
                        "Khác: A  B",
                        "Khác: A",
                        "Khác: " + "a".repeat(40),
                        "Khác: " + "😀".repeat(40),
                        "Khác: " + "e\u0301".repeat(40)));
        for (String input : inputs) {
            assertThat(DomainLabels.parse(input))
                    .hasValueSatisfying(
                            domain ->
                                    assertThat(DomainLabels.OTHER.equals(domain.code()))
                                            .as(input)
                                            .isEqualTo(domain.otherLabel() != null));
        }
    }

    @Test
    void lookupsDoNotGuessNormalizeOrTrim() {
        assertThat(DomainLabels.codeOf(null)).isEmpty();
        assertThat(DomainLabels.labelOf(null)).isEmpty();
        for (String value : List.of("", "BANKING", "ngân hàng", "Ngân hàng ", "Lĩnh vực mẫu")) {
            assertThat(DomainLabels.codeOf(value)).isEmpty();
        }
        for (String value : List.of("", "banking", " BANKING", "Ngân hàng", "FAKE")) {
            assertThat(DomainLabels.labelOf(value)).isEmpty();
        }
        assertThat(DomainLabels.codeOf(Normalizer.normalize("Ngân hàng", Normalizer.Form.NFD)))
                .isEmpty();
    }

    @Test
    void parsesOtherLabelsAfterNfcAndStripWithoutFoldingTheirContents() {
        assertThat(DomainLabels.parse(" \tKhác:   Vệ Tinh Mẫu  \t"))
                .contains(new Domain("OTHER", "Vệ Tinh Mẫu"));
        assertThat(DomainLabels.parse("Khác:Mẫu")).contains(new Domain("OTHER", "Mẫu"));
        assertThat(
                        DomainLabels.parse(
                                Normalizer.normalize("Khác: Đám Mây Mẫu", Normalizer.Form.NFD)))
                .contains(new Domain("OTHER", "Đám Mây Mẫu"));
        assertThat(DomainLabels.parse("Khác: ngân hàng"))
                .contains(new Domain("OTHER", "ngân hàng"));
        assertThat(DomainLabels.parse("Khác: A  B")).contains(new Domain("OTHER", "A  B"));
    }

    @Test
    void measuresOtherLimitInCodePointsAfterNormalization() {
        for (String label : List.of("A", "a".repeat(40), "😀".repeat(40))) {
            assertThat(DomainLabels.parse("Khác: " + label)).contains(new Domain("OTHER", label));
        }
        assertThat(DomainLabels.parse("Khác: " + "a".repeat(41))).isEmpty();
        assertThat(DomainLabels.parse("Khác: " + "😀".repeat(41))).isEmpty();
        assertThat(DomainLabels.parse("Khác: " + "e\u0301".repeat(40)))
                .contains(new Domain("OTHER", "é".repeat(40)));
    }

    @Test
    void rejectsMissingUnknownAndMultilineValues() {
        assertThat(DomainLabels.parse(null)).isEmpty();
        for (String raw :
                List.of(
                        "",
                        " \t\n",
                        "Khác:",
                        "Khác: \t",
                        "BANKING",
                        "ngân hàng",
                        "khác: Mẫu",
                        "Khác : Mẫu",
                        "Lĩnh vực chưa biết")) {
            assertThat(DomainLabels.parse(raw)).as(raw).isEmpty();
        }
        for (String separator :
                List.of("\n", "\r", "\r\n", "\u000B", "\f", "\u0085", "\u2028", "\u2029")) {
            assertThat(DomainLabels.parse("Khác: Mẫu" + separator + "Khác")).isEmpty();
        }
    }
}
