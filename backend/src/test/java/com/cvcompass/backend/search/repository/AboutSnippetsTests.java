package com.cvcompass.backend.search.repository;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class AboutSnippetsTests {
    @Test
    void picksTheSourceWithTheMostSimilarWordAndHandlesTypos() {
        var snippet =
                AboutSnippets.pick("Budget planning.", "Seeking logistics work.", "logistcs", 0.5);
        assertThat(snippet.kind()).isEqualTo("OBJECTIVE");
        assertThat(snippet.snippet()).contains("logistics");
    }

    @Test
    void dropsTheMatchWhenNoWordIsSimilarEnough() {
        assertThat(AboutSnippets.pick("Budget planning.", "Other text.", "zorblaxium", 0.5))
                .isNull();
        assertThat(AboutSnippets.pick(null, "  ", "anything", 0.5)).isNull();
    }

    @Test
    void longTextIsCutAtWordBoundariesWithinTheLimit() {
        String text = "alpha beta gamma ".repeat(30) + "needle " + "delta epsilon ".repeat(30);
        var snippet = AboutSnippets.pick(text, null, "needle", 0.5).snippet();
        assertThat(snippet.length()).isLessThanOrEqualTo(AboutSnippets.MAX_LENGTH);
        assertThat(snippet).contains("needle");
        for (String word : snippet.split(" "))
            assertThat(java.util.Set.of("alpha", "beta", "gamma", "needle", "delta", "epsilon"))
                    .contains(word);
    }
}
