package com.cvcompass.backend.candidate.mapping;

import com.cvcompass.backend.candidate.dto.ParsedSalary;
import com.cvcompass.backend.text.Fold;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Deterministic salary normalization (tf-plan 4.2); never throws, never converts currencies.
 *
 * <p>Conventions: input longer than {@value #MAX_INPUT_LENGTH} characters yields an empty,
 * incomplete result. In a range, a unit written on only one side applies to both: "15 triệu - 18"
 * reads as 15 to 18 million, while a unit on the second side is shared backwards only when the
 * first number runs straight into the range separator ("15-18tr").
 */
public final class SalaryParser {
    private static final int MAX_INPUT_LENGTH = 1000;
    private static final int MAX_NUMBER_LENGTH = 30;
    // numeric(18,2) leaves 16 integer digits.
    private static final BigDecimal LIMIT = BigDecimal.TEN.pow(16);
    // "đô" with its diacritics on raw text, so "độ"/"do" in prose never reads as dollars.
    private static final Pattern DONG_SIGN = Pattern.compile("(?<!\\p{L})[đĐ][ôÔ](?!\\p{L})");
    private static final String AMBIGUOUS = "?";
    // After a "+" that closes a number or unit: nothing, or only a "/period".
    private static final Pattern PLUS_TAIL = Pattern.compile("\\s*(?:/\\s*\\p{L}+\\s*)?");
    private static final Pattern TOKEN = Pattern.compile("\\d+(?:[.,]\\d+)*|[a-z]+|-|/");
    private static final Pattern NUMBER = Pattern.compile("\\d.*");

    private static final Map<String, BigDecimal> UNITS =
            Map.ofEntries(
                    Map.entry("trieu", BigDecimal.valueOf(1_000_000)),
                    Map.entry("tr", BigDecimal.valueOf(1_000_000)),
                    Map.entry("m", BigDecimal.valueOf(1_000_000)),
                    Map.entry("million", BigDecimal.valueOf(1_000_000)),
                    Map.entry("mil", BigDecimal.valueOf(1_000_000)),
                    Map.entry("nghin", BigDecimal.valueOf(1_000)),
                    Map.entry("ngan", BigDecimal.valueOf(1_000)),
                    Map.entry("k", BigDecimal.valueOf(1_000)),
                    Map.entry("ty", BigDecimal.valueOf(1_000_000_000)),
                    Map.entry("ti", BigDecimal.valueOf(1_000_000_000)),
                    Map.entry("billion", BigDecimal.valueOf(1_000_000_000)),
                    Map.entry("bn", BigDecimal.valueOf(1_000_000_000)));
    private static final Set<String> VND_UNITS = Set.of("trieu", "tr", "nghin", "ngan", "ty", "ti");
    private static final Map<String, String> CURRENCY_WORDS =
            Map.ofEntries(
                    Map.entry("vnd", "VND"),
                    Map.entry("d", "VND"),
                    Map.entry("dong", "VND"),
                    Map.entry("usd", "USD"),
                    Map.entry("dollar", "USD"),
                    Map.entry("eur", "EUR"),
                    Map.entry("euro", "EUR"),
                    Map.entry("jpy", "JPY"),
                    Map.entry("yen", "JPY"),
                    Map.entry("sgd", "SGD"),
                    Map.entry("yensym", AMBIGUOUS));
    private static final Map<String, String> PERIOD_WORDS =
            Map.ofEntries(
                    Map.entry("thang", "MONTH"),
                    Map.entry("month", "MONTH"),
                    Map.entry("monthly", "MONTH"),
                    Map.entry("th", "MONTH"),
                    Map.entry("nam", "YEAR"),
                    Map.entry("year", "YEAR"),
                    Map.entry("annual", "YEAR"),
                    Map.entry("yearly", "YEAR"),
                    Map.entry("yr", "YEAR"),
                    Map.entry("gio", "HOUR"),
                    Map.entry("hour", "HOUR"),
                    Map.entry("hourly", "HOUR"),
                    Map.entry("h", "HOUR"));

    private SalaryParser() {}

    public static ParsedSalary parse(String raw) {
        if (raw == null || raw.isBlank())
            return new ParsedSalary(null, null, null, null, null, false, false);
        if (raw.length() > MAX_INPUT_LENGTH)
            return new ParsedSalary(null, null, null, null, null, false, false);
        try {
            return doParse(raw);
        } catch (RuntimeException e) {
            return new ParsedSalary(null, null, null, null, null, false, false);
        }
    }

    private static ParsedSalary doParse(String raw) {
        List<String> tokens = tokenize(raw);
        boolean negotiable =
                has(tokens, "thoa", "thuan")
                        || has(tokens, "thuong", "luong")
                        || has(tokens, "negotiable")
                        || has(tokens, "deal");

        List<Integer> numberIdx = new ArrayList<>();
        for (int i = 0; i < tokens.size(); i++) {
            if (NUMBER.matcher(tokens.get(i)).matches()) numberIdx.add(i);
        }

        boolean complete = true;
        Set<String> units = new LinkedHashSet<>();
        for (int i : numberIdx) {
            if (i + 1 < tokens.size() && UNITS.containsKey(tokens.get(i + 1)))
                units.add(tokens.get(i + 1));
        }

        String currency = currency(tokens, units);
        boolean explicitOrImplied = currency != null;
        String period = period(tokens);
        String taxBasis = taxBasis(tokens);
        boolean taxConflict = has(tokens, "gross") && isNet(tokens);

        BigDecimal min = null;
        BigDecimal max = null;
        if (numberIdx.isEmpty()) {
            complete = negotiable;
        } else {
            BigDecimal[] bounds = bounds(tokens, numberIdx);
            if (bounds == null) {
                complete = false;
            } else {
                min = bounds[0];
                max = bounds[1];
            }
            if (!explicitOrImplied || period == null) complete = false;
        }
        if (detachedFrom(tokens)) complete = false;
        // A "+" inside the text adds something unknown (bonus, allowance, phone prefix).
        if (taxConflict || tokens.contains("plusmark")) complete = false;
        // Only the part before an inner "+" is certain; the upper bound is unknown.
        if (tokens.contains("plusmark")) max = null;
        return new ParsedSalary(min, max, currency, period, taxBasis, negotiable, complete);
    }

    private static List<String> tokenize(String raw) {
        String s =
                DONG_SIGN
                        .matcher(lowerBounds(Normalizer.normalize(raw, Normalizer.Form.NFC)))
                        .replaceAll(" usd ")
                        .replace(">=", " atleast ")
                        .replace(">", " atleast ")
                        .replace("<=", " upto ")
                        .replace("<", " upto ")
                        .replace("≥", " atleast ")
                        .replace("≤", " upto ")
                        .replace("$", " usd ")
                        .replace("€", " eur ")
                        .replace("円", " jpy ")
                        .replace("¥", " yensym ")
                        .replace("￥", " yensym ")
                        .replace("月", " month ")
                        .replace("~", " - ")
                        .replace("–", " - ")
                        .replace("—", " - ")
                        .replace("−", " - ")
                        .replace("‐", " - ")
                        .replace("‑", " - ");
        var matcher = TOKEN.matcher(Fold.fold(s));
        List<String> tokens = new ArrayList<>();
        while (matcher.find()) tokens.add(matcher.group());
        return tokens;
    }

    /** Turns a "+" that closes a number or unit and ends the text into the "atleast" word. */
    private static String lowerBounds(String text) {
        var out = new StringBuilder();
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c != '+') {
                out.append(c);
                continue;
            }
            int before = out.length() - 1;
            while (before >= 0 && Character.isWhitespace(out.charAt(before))) before--;
            boolean attached = before >= 0 && Character.isLetterOrDigit(out.charAt(before));
            boolean last = PLUS_TAIL.matcher(text.substring(i + 1)).matches();
            out.append(attached && last ? " atleast " : " plusmark ");
        }
        return out.toString();
    }

    private static boolean has(List<String> tokens, String... seq) {
        for (int i = 0; i + seq.length <= tokens.size(); i++) {
            if (tokens.subList(i, i + seq.length).equals(List.of(seq))) return true;
        }
        return false;
    }

    private static String single(List<String> tokens, Map<String, String> words) {
        Set<String> found = new LinkedHashSet<>();
        for (String t : tokens) {
            String v = words.get(t);
            if (v != null) found.add(v);
        }
        return found.size() == 1 ? found.iterator().next() : null;
    }

    /** "nam" is a year only as a period marker ("/nam", "moi nam", "15tr nam"), never in place names. */
    private static String period(List<String> tokens) {
        Set<String> found = new LinkedHashSet<>();
        for (int i = 0; i < tokens.size(); i++) {
            String t = tokens.get(i);
            String v = PERIOD_WORDS.get(t);
            if (v == null) continue;
            if (t.equals("nam") && !yearMarker(tokens, i)) continue;
            found.add(v);
        }
        return found.size() == 1 ? found.iterator().next() : null;
    }

    private static boolean yearMarker(List<String> tokens, int i) {
        if (i == 0) return false;
        String prev = tokens.get(i - 1);
        return prev.equals("/")
                || prev.equals("moi")
                || prev.equals("per")
                || prev.equals("mot")
                || prev.equals("1")
                || NUMBER.matcher(prev).matches()
                || UNITS.containsKey(prev)
                || CURRENCY_WORDS.containsKey(prev);
    }

    /** "tu muc 15tr": "from" separated from the number by one filler word; only a floor, not exact. */
    private static boolean detachedFrom(List<String> tokens) {
        for (int i = 0; i + 2 < tokens.size(); i++) {
            if (tokens.get(i).equals("tu")
                    && (tokens.get(i + 1).equals("muc") || tokens.get(i + 1).equals("khoang"))
                    && NUMBER.matcher(tokens.get(i + 2)).matches()) return true;
        }
        return false;
    }

    /** "tu" means "from" only right before a number. */
    private static boolean startsRange(List<String> tokens) {
        for (int i = 0; i + 1 < tokens.size(); i++) {
            if (tokens.get(i).equals("tu") && NUMBER.matcher(tokens.get(i + 1)).matches())
                return true;
        }
        return false;
    }

    private static String currency(List<String> tokens, Set<String> units) {
        Set<String> found = new LinkedHashSet<>();
        for (String t : tokens) {
            String v = CURRENCY_WORDS.get(t);
            if (v != null) found.add(v);
        }
        if (has(tokens, "do", "la")) found.add("USD");
        if (units.stream().anyMatch(VND_UNITS::contains)) {
            // Vietnamese units next to a non-VND currency are contradictory, not VND by default.
            if (found.isEmpty()) found.add("VND");
            else if (!found.equals(Set.of("VND"))) return null;
        }
        if (found.size() != 1) return null;
        String only = found.iterator().next();
        return AMBIGUOUS.equals(only) ? null : only;
    }

    private static String taxBasis(List<String> tokens) {
        boolean gross = has(tokens, "gross");
        boolean net = isNet(tokens);
        if (gross == net) return null;
        return gross ? "GROSS" : "NET";
    }

    private static boolean isRangeSeparator(String t) {
        return t.equals("-") || t.equals("den") || t.equals("to");
    }

    private static boolean isNet(List<String> tokens) {
        return has(tokens, "net") || has(tokens, "thuc", "nhan") || has(tokens, "thuc", "linh");
    }

    /** Returns {min, max} or null when uncertain. */
    private static BigDecimal[] bounds(List<String> tokens, List<Integer> numberIdx) {
        if (numberIdx.size() > 2) return null;
        String[] unitWords = new String[numberIdx.size()];
        for (int n = 0; n < unitWords.length; n++) {
            int i = numberIdx.get(n);
            if (i + 1 < tokens.size() && UNITS.containsKey(tokens.get(i + 1)))
                unitWords[n] = tokens.get(i + 1);
        }
        if (unitWords.length == 2) {
            // Share a trailing unit only when the first number runs straight into the range
            // separator.
            int next = numberIdx.get(0) + 1;
            boolean directRange = next < tokens.size() && isRangeSeparator(tokens.get(next));
            if (unitWords[0] == null) unitWords[0] = directRange ? unitWords[1] : null;
            else if (unitWords[1] == null) unitWords[1] = unitWords[0];
        }
        BigDecimal[] values = new BigDecimal[numberIdx.size()];
        for (int n = 0; n < values.length; n++) {
            BigDecimal base = parseNumber(tokens.get(numberIdx.get(n)), unitWords[n] != null);
            if (base == null) return null;
            BigDecimal value = unitWords[n] == null ? base : base.multiply(UNITS.get(unitWords[n]));
            if (value.abs().compareTo(LIMIT) >= 0) return null;
            values[n] = value.setScale(2, RoundingMode.HALF_UP);
        }
        if (values.length == 2) {
            boolean range = false;
            for (int i = numberIdx.get(0) + 1; i < numberIdx.get(1); i++) {
                String t = tokens.get(i);
                if (isRangeSeparator(t)) range = true;
            }
            if (!range || values[0].compareTo(values[1]) > 0) return null;
            return new BigDecimal[] {values[0], values[1]};
        }
        boolean atLeast =
                has(tokens, "tren")
                        || startsRange(tokens)
                        || has(tokens, "toi", "thieu")
                        || has(tokens, "from")
                        || has(tokens, "at", "least")
                        || has(tokens, "atleast");
        boolean atMost =
                has(tokens, "toi", "da")
                        || has(tokens, "duoi")
                        || has(tokens, "up", "to")
                        || has(tokens, "upto")
                        || has(tokens, "den");
        if (atLeast && atMost) return null;
        // A detached "tu" ("tu muc 15tr") still says "from", so no ceiling is invented.
        if (atLeast || detachedFrom(tokens)) return new BigDecimal[] {values[0], null};
        if (atMost) return new BigDecimal[] {null, values[0]};
        return new BigDecimal[] {values[0], values[0]};
    }

    private static BigDecimal parseNumber(String s, boolean hasUnit) {
        if (s.length() > MAX_NUMBER_LENGTH) return null;
        String[] parts = s.split("[.,]", -1);
        if (parts.length == 1) return new BigDecimal(s);
        List<Character> seps = new ArrayList<>();
        for (char c : s.toCharArray()) if (c == '.' || c == ',') seps.add(c);
        char last = seps.get(seps.size() - 1);
        boolean allSame = seps.stream().allMatch(c -> c == last);
        if (allSame) {
            if (thousands(parts, parts.length)) {
                if (seps.size() > 1 || parts[parts.length - 1].length() == 3) {
                    return new BigDecimal(String.join("", parts));
                }
            }
            if (seps.size() == 1 && hasUnit && parts[1].length() <= 2) {
                return new BigDecimal(parts[0] + "." + parts[1]);
            }
            return null;
        }
        // Mixed separators: earlier ones group thousands, the last one is the decimal point.
        char first = seps.get(0);
        boolean earlierSame = seps.subList(0, seps.size() - 1).stream().allMatch(c -> c == first);
        String fraction = parts[parts.length - 1];
        if (earlierSame && thousands(parts, parts.length - 1) && fraction.length() <= 2) {
            String integer = String.join("", java.util.Arrays.copyOf(parts, parts.length - 1));
            return new BigDecimal(integer + "." + fraction);
        }
        return null;
    }

    private static boolean thousands(String[] parts, int count) {
        if (parts[0].length() > 3 || parts[0].equals("0")) return false;
        for (int i = 1; i < count; i++) if (parts[i].length() != 3) return false;
        return true;
    }
}
