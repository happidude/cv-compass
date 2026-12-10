package com.cvcompass.backend.candidate.mapping;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class LinkKindsTests {
    @Test
    void everyHostInTheTableMapsToItsKindIncludingSubdomains() {
        Map<String, List<String>> hosts =
                Map.of(
                        "LINKEDIN", List.of("linkedin.com", "vn.linkedin.com", "lnkd.in"),
                        "GITHUB", List.of("github.com", "gist.github.com"),
                        "FACEBOOK", List.of("facebook.com", "fb.com", "fb.me", "l.facebook.com"),
                        "PORTFOLIO",
                                List.of(
                                        "an.github.io",
                                        "behance.net",
                                        "dribbble.com",
                                        "about.me",
                                        "an.notion.site",
                                        "sites.google.com",
                                        "an.wixsite.com",
                                        "an.carrd.co",
                                        "x.y.github.io"));
        hosts.forEach(
                (kind, list) ->
                        list.forEach(
                                host -> {
                                    assertThat(LinkKinds.kind("https://" + host + "/an"))
                                            .as(host)
                                            .isEqualTo(kind);
                                    assertThat(LinkKinds.kind("http://" + host))
                                            .as(host)
                                            .isEqualTo(kind);
                                }));
    }

    @Test
    void githubIoIsPortfolioBeforeGithub() {
        assertThat(LinkKinds.kind("https://an.github.io/cv")).isEqualTo("PORTFOLIO");
        assertThat(LinkKinds.kind("https://github.com/an")).isEqualTo("GITHUB");
    }

    @Test
    void hostMatchIsExactOrDotSuffixNotSubstring() {
        for (String url :
                new String[] {
                    "https://notlinkedin.com/x",
                    "https://linkedin.com.example.invalid/x",
                    "https://example.invalid/linkedin.com",
                    "https://example.invalid/x?u=github.com",
                    "https://xgithub.com",
                    "https://fb.com.invalid",
                    "https://example.invalid",
                    "https://xn--unknown.invalid",
                    "https://[::1]/x",
                    "https://hồ-sơ.example.invalid",
                    "https://192.0.2.1/github.com"
                }) {
            assertThat(LinkKinds.kind(url)).as(url).isEqualTo("OTHER");
        }
    }

    @Test
    void portAndCaseDoNotConfuseHostDetectionAndBadInputIsOther() {
        assertThat(LinkKinds.kind("https://GitHub.com:8443/an")).isEqualTo("GITHUB");
        assertThat(LinkKinds.kind("https://linkedin.com?x=1")).isEqualTo("LINKEDIN");
        assertThat(LinkKinds.kind(null)).isEqualTo("OTHER");
        assertThat(LinkKinds.kind("")).isEqualTo("OTHER");
        assertThat(LinkKinds.kind("not a url")).isEqualTo("OTHER");
        assertThat(LinkKinds.kind("https://")).isEqualTo("OTHER");
    }

    @Test
    void worksOnNormalizerOutput() {
        assertThat(UrlNormalizer.normalize("www.linkedin.com/in/an-nguyen/.").map(LinkKinds::kind))
                .contains("LINKEDIN");
        assertThat(UrlNormalizer.normalize("an.github.io").map(LinkKinds::kind))
                .contains("PORTFOLIO");
    }
}
