package com.cvcompass.backend.candidate.mapping;

import java.util.Locale;
import java.util.Optional;
import java.util.regex.Pattern;

/** Deterministic http(s) URL normalization for CANDIDATE.LINKS.URL_NORMALIZED. */
public final class UrlNormalizer {
    static final int MAX_LENGTH = 2048;
    private static final String TRAILING = ".,;:)]}>\"'";
    private static final Pattern SCHEME_SLASHES =
            Pattern.compile("^([a-zA-Z][a-zA-Z0-9+.-]*)://(.*)$", Pattern.DOTALL);
    private static final Pattern DIGITS = Pattern.compile("\\d{1,5}");
    // Unicode letter/digit labels separated by dots, or a bracketed IPv6 literal.
    private static final Pattern HOST =
            Pattern.compile(
                    "(?:[\\p{L}\\p{N}](?:[\\p{L}\\p{N}-]*[\\p{L}\\p{N}])?)(?:\\.[\\p{L}\\p{N}](?:[\\p{L}\\p{N}-]*[\\p{L}\\p{N}])?)*"
                            + "|\\[[0-9a-fA-F:.]+\\]");
    private static final String[] HOST_PREFIXES = {"www.", "m.", "mobile."};

    private UrlNormalizer() {}

    public static Optional<String> normalize(String raw) {
        if (raw == null) return Optional.empty();
        String text = raw.strip();
        while (!text.isEmpty() && TRAILING.indexOf(text.charAt(text.length() - 1)) >= 0) {
            text = text.substring(0, text.length() - 1);
        }
        if (text.isEmpty() || text.length() > MAX_LENGTH || unsafe(text)) return Optional.empty();

        String scheme;
        String rest;
        var slashes = SCHEME_SLASHES.matcher(text);
        if (slashes.matches()) {
            scheme = slashes.group(1).toLowerCase(Locale.ROOT);
            rest = slashes.group(2);
        } else {
            scheme = "https";
            rest = text.startsWith("//") ? text.substring(2) : text;
            if (!schemeless(rest)) return Optional.empty();
        }
        if (!scheme.equals("http") && !scheme.equals("https")) return Optional.empty();

        int fragment = rest.indexOf('#');
        if (fragment >= 0) rest = rest.substring(0, fragment);
        int boundary = firstOf(rest, '/', '?');
        String authority = boundary < 0 ? rest : rest.substring(0, boundary);
        String tail = boundary < 0 ? "" : rest.substring(boundary);
        // Credentials in a URL are never kept.
        if (authority.indexOf('@') >= 0) return Optional.empty();

        String host = authority;
        String port = "";
        int colon = authority.lastIndexOf(':');
        if (colon >= 0 && authority.indexOf(']') < colon) {
            host = authority.substring(0, colon);
            port = authority.substring(colon + 1);
        }
        host = host.toLowerCase(Locale.ROOT);
        boolean stripped = true;
        while (stripped) {
            stripped = false;
            for (String prefix : HOST_PREFIXES) {
                if (host.startsWith(prefix) && host.indexOf('.', prefix.length()) > 0) {
                    host = host.substring(prefix.length());
                    stripped = true;
                }
            }
        }
        if (!HOST.matcher(host).matches()) return Optional.empty();
        if (!port.isEmpty()) {
            if (!DIGITS.matcher(port).matches()) return Optional.empty();
            int number = Integer.parseInt(port);
            if (number < 1 || number > 65535) return Optional.empty();
            if (number == (scheme.equals("https") ? 443 : 80)) port = "";
        }

        int queryStart = tail.indexOf('?');
        String path = queryStart < 0 ? tail : tail.substring(0, queryStart);
        String query = queryStart < 0 ? "" : tail.substring(queryStart + 1);
        while (path.endsWith("/")) path = path.substring(0, path.length() - 1);

        var result = new StringBuilder(scheme).append("://").append(host);
        if (!port.isEmpty()) result.append(':').append(port);
        result.append(path);
        if (!query.isEmpty()) result.append('?').append(query);
        return result.length() > MAX_LENGTH ? Optional.empty() : Optional.of(result.toString());
    }

    // Without "//" a colon only means host:port for dotted hosts, localhost or IP literals;
    // anything else with a colon is a non-http scheme (tel:113, javascript:1, mailto:...).
    private static boolean schemeless(String rest) {
        int end = firstOf(rest, '/', '?');
        String authority = end < 0 ? rest : rest.substring(0, end);
        int hash = authority.indexOf('#');
        if (hash >= 0) authority = authority.substring(0, hash);
        if (authority.startsWith("[")) return true;
        int colon = authority.indexOf(':');
        if (colon < 0) return true;
        String head = authority.substring(0, colon);
        return head.indexOf('.') > 0 || head.equalsIgnoreCase("localhost");
    }

    private static int firstOf(String value, char a, char b) {
        int first = -1;
        for (char c : new char[] {a, b}) {
            int index = value.indexOf(c);
            if (index >= 0 && (first < 0 || index < first)) first = index;
        }
        return first;
    }

    private static boolean unsafe(String value) {
        return value.codePoints()
                .anyMatch(c -> Character.isWhitespace(c) || Character.isISOControl(c) || c == '\\');
    }
}
