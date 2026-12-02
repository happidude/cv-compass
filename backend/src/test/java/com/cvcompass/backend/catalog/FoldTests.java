package com.cvcompass.backend.catalog;

import static org.assertj.core.api.Assertions.assertThat;

import java.text.Normalizer;
import java.util.Arrays;
import org.junit.jupiter.api.Test;

class FoldTests {
    @Test
    void delegatesToSharedTextNormalizationForSyntheticValues() {
        for (String value :
                Arrays.asList(
                        null,
                        "",
                        " \t\n",
                        "Đám Mây Tổng Hợp",
                        "\u00a0ĐỎ\u2003XANH",
                        Normalizer.normalize("Kỹ Năng Mẫu", Normalizer.Form.NFD),
                        "Cloud / AI 😀")) {
            assertThat(Fold.fold(value)).isEqualTo(com.cvcompass.backend.text.Fold.fold(value));
        }
    }

    @Test
    void foldsVietnameseComposedAndDecomposedTextAndWhitespace() {
        assertThat(Fold.fold("Đặng Thị Ánh")).isEqualTo("dang thi anh");
        assertThat(Fold.fold(Normalizer.normalize("Đặng Thị Ánh", Normalizer.Form.NFD)))
                .isEqualTo("dang thi anh");
        assertThat(Fold.fold(" \tĐẶNG\n Thị\r\nÁnh  ")).isEqualTo("dang thi anh");
        assertThat(Fold.fold("\u00a0Đỗ\u2003Đạt\u00a0")).isEqualTo("do dat");
        assertThat(Fold.fold(Fold.fold("Đặng Thị Ánh"))).isEqualTo("dang thi anh");
    }

    @Test
    void keepsNullAndFoldsEmptyValues() {
        assertThat(Fold.fold(null)).isNull();
        assertThat(Fold.fold("")).isEmpty();
        assertThat(Fold.fold("\t\n  ")).isEmpty();
    }
}
