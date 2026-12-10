package com.cvcompass.backend.candidate.mapping;

import java.util.List;
import java.util.Locale;

/** Deterministic LINKS.KIND from the host of an already normalized URL. */
public final class LinkKinds {
    public static final String OTHER = "OTHER";

    private record Rule(String kind, List<String> hosts) {}

    // Order matters: *.github.io is a portfolio before the github.com rule is considered.
    private static final List<Rule> RULES =
            List.of(
                    new Rule("PORTFOLIO", List.of("github.io")),
                    new Rule("LINKEDIN", List.of("linkedin.com", "lnkd.in")),
                    new Rule("GITHUB", List.of("github.com")),
                    new Rule("FACEBOOK", List.of("facebook.com", "fb.com", "fb.me")),
                    new Rule(
                            "PORTFOLIO",
                            List.of(
                                    "behance.net",
                                    "dribbble.com",
                                    "about.me",
                                    "notion.site",
                                    "sites.google.com",
                                    "wixsite.com",
                                    "carrd.co")));

    private LinkKinds() {}

    public static String kind(String normalizedUrl) {
        String host = host(normalizedUrl);
        if (host == null) return OTHER;
        for (var rule : RULES) {
            for (String candidate : rule.hosts()) {
                if (host.equals(candidate) || host.endsWith("." + candidate)) return rule.kind();
            }
        }
        return OTHER;
    }

    private static String host(String url) {
        if (url == null) return null;
        int scheme = url.indexOf("://");
        if (scheme < 0) return null;
        String rest = url.substring(scheme + 3);
        int end = rest.length();
        for (char c : new char[] {'/', '?', '#', ':'}) {
            int index = rest.indexOf(c);
            if (index >= 0 && index < end) end = index;
        }
        String host = rest.substring(0, end).toLowerCase(Locale.ROOT);
        return host.isEmpty() ? null : host;
    }
}
