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
    // "scheme:" without slashes (mailto:, tel:, javascript:, data:) unless it is "host:port".
    private static final Pattern SCHEME_ONLY =
            Pattern.compile("^([a-zA-Z][a-zA-Z0-9+.-]*):(?!\\d+(?:[/?#]|$)).*$", Pattern.DOTALL);
    private static final Pattern DIGITS = Pattern.compile("\\d{1,5}");
    private static final String[] HOST_PREFIXES = {"www.", "m.", "mobile."};

    private UrlNormalizer() {}

    public static Optional<String> normalize(String raw) {
        if (raw == null) return Optional.empty();
        String text = raw.strip();
        while (!text.isEmpty() && TRAILING.indexOf(text.charAt(text.length() - 1)) >= 0) {
            text = text.substring(0, text.length() - 1);
        }
        if (text.isEmpty() || text.length() > MAX_LENGTH || containsWhitespace(text))
            return Optional.empty();

        String scheme;
        String rest;
        var slashes = SCHEME_SLASHES.matcher(text);
        if (slashes.matches()) {
            scheme = slashes.group(1).toLowerCase(Locale.ROOT);
            rest = slashes.group(2);
        } else if (SCHEME_ONLY.matcher(text).matches()) {
            return Optional.empty();
        } else {
            scheme = "https";
            rest = text.startsWith("//") ? text.substring(2) : text;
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
        if (host.isEmpty() || host.startsWith(".") || host.endsWith(".")) return Optional.empty();
        if (!port.isEmpty()) {
            if (!DIGITS.matcher(port).matches()) return Optional.empty();
            int number = Integer.parseInt(port);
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

    private static int firstOf(String value, char a, char b) {
        int first = -1;
        for (char c : new char[] {a, b}) {
            int index = value.indexOf(c);
            if (index >= 0 && (first < 0 || index < first)) first = index;
        }
        return first;
    }

    private static boolean containsWhitespace(String value) {
        return value.codePoints().anyMatch(Character::isWhitespace);
    }
}
