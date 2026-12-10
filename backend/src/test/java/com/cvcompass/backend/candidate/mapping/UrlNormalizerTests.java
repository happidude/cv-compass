package com.cvcompass.backend.candidate.mapping;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Optional;
import org.junit.jupiter.api.Test;

class UrlNormalizerTests {
    private static Optional<String> n(String raw) {
        return UrlNormalizer.normalize(raw);
    }

    @Test
    void addsHttpsAndLowercasesSchemeAndHost() {
        assertThat(n("example.invalid/u/An-Nguyen"))
                .contains("https://example.invalid/u/An-Nguyen");
        assertThat(n("HTTP://Example.INVALID/Path")).contains("http://example.invalid/Path");
        assertThat(n("//example.invalid/x")).contains("https://example.invalid/x");
        assertThat(n("  https://example.invalid  ")).contains("https://example.invalid");
    }

    @Test
    void trimsTrailingPunctuationOnly() {
        for (String tail :
                new String[] {".", ",", ";", ":", ")", "]", "}", ">", "\"", "'", ".),", "\">"}) {
            assertThat(n("https://example.invalid/p" + tail))
                    .as(tail)
                    .contains("https://example.invalid/p");
        }
        assertThat(n("https://example.invalid/p(1)x")).contains("https://example.invalid/p(1)x");
    }

    @Test
    void stripsWwwMobileAndMHostPrefixes() {
        assertThat(n("https://www.example.invalid/a")).contains("https://example.invalid/a");
        assertThat(n("https://m.example.invalid/a")).contains("https://example.invalid/a");
        assertThat(n("https://mobile.example.invalid/a")).contains("https://example.invalid/a");
        assertThat(n("https://www.m.example.invalid")).contains("https://example.invalid");
        // A bare "m." or "www." host label with nothing after is not a prefix to strip.
        assertThat(n("https://m.invalid")).contains("https://m.invalid");
    }

    @Test
    void dropsDefaultPortsFragmentAndTrailingSlashKeepingPathAndQuery() {
        assertThat(n("https://example.invalid:443/a")).contains("https://example.invalid/a");
        assertThat(n("http://example.invalid:80/a")).contains("http://example.invalid/a");
        assertThat(n("https://example.invalid:8443/a")).contains("https://example.invalid:8443/a");
        assertThat(n("http://example.invalid:443/a")).contains("http://example.invalid:443/a");
        assertThat(n("https://example.invalid/a/b/#frag")).contains("https://example.invalid/a/b");
        assertThat(n("https://example.invalid/")).contains("https://example.invalid");
        assertThat(n("https://example.invalid/a/?Q=A%20B&x=1"))
                .contains("https://example.invalid/a?Q=A%20B&x=1");
        assertThat(n("https://example.invalid?x=1#top")).contains("https://example.invalid?x=1");
        assertThat(n("https://example.invalid/a?#f")).contains("https://example.invalid/a");
        assertThat(n("example.invalid:8080/x")).contains("https://example.invalid:8080/x");
    }

    @Test
    void keepsUnicodeHostAndPathAsWritten() {
        assertThat(n("https://hồ-sơ.example.invalid/Việt"))
                .contains("https://hồ-sơ.example.invalid/Việt");
    }

    @Test
    void rejectsNonHttpSchemesBlankHostAndMalformedInput() {
        for (String raw :
                new String[] {
                    "mailto:an@example.invalid",
                    "tel:+840000000",
                    "javascript:alert(1)",
                    "data:text/html,x",
                    "ftp://example.invalid/x",
                    "file:///etc/x",
                    "JAVASCRIPT:void(0)",
                    "https://",
                    "https:///path",
                    "https://:443/x",
                    "https://user@example.invalid/x",
                    "https://example.invalid:abc/x",
                    "https://exa mple.invalid",
                    "https://exa\\mple.invalid/x",
                    "https://exa%41mple.invalid",
                    "https://exa<mple.invalid",
                    "https://example.invalid\u0000/x",
                    "https://example.invalid/a\u0007b",
                    "https://example.invalid/a\\b",
                    "tel:113",
                    "javascript:1",
                    "https://example.invalid:0/x",
                    "https://example.invalid:99999/x",
                    "https://-bad-.invalid",
                    "https://a..invalid",
                    "https://[::zz]/x",
                    "https://.invalid",
                    "",
                    "   ",
                    "...",
                    null
                }) {
            assertThat(n(raw)).as(String.valueOf(raw)).isEmpty();
        }
    }

    @Test
    void acceptsSchemeRelativeIpv6LocalhostAndPorts() {
        assertThat(n("//example.invalid/x")).contains("https://example.invalid/x");
        assertThat(n("[::1]:443")).contains("https://[::1]");
        assertThat(n("http://[::1]:8080/a")).contains("http://[::1]:8080/a");
        assertThat(n("localhost:3000/a")).contains("https://localhost:3000/a");
        assertThat(n("127.0.0.1:8080")).contains("https://127.0.0.1:8080");
        assertThat(n("https://example.invalid:65535")).contains("https://example.invalid:65535");
        assertThat(n("https://example.invalid:1")).contains("https://example.invalid:1");
    }

    @Test
    void rejectsResultsLongerThan2048() {
        String prefix = "https://example.invalid/";
        assertThat(n(prefix + "a".repeat(2048 - prefix.length()))).isPresent();
        assertThat(n(prefix + "a".repeat(2049 - prefix.length()))).isEmpty();
        assertThat(n(prefix + "a".repeat(3000))).isEmpty();
    }
}
