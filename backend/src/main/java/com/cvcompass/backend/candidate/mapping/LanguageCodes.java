package com.cvcompass.backend.candidate.mapping;

import com.cvcompass.backend.text.Fold;
import java.util.HashMap;
import java.util.Map;

/** Deterministic ISO 639-1 lookup over the folded language name; unknown names yield null. */
public final class LanguageCodes {
    private static final Map<String, String> CODES = new HashMap<>();

    static {
        add("en", "anh", "anh van", "anh ngu", "english");
        add("vi", "viet", "vietnamese");
        add("ja", "nhat", "nhat ngu", "japanese");
        add("ko", "han", "han quoc", "korean");
        add("zh", "trung", "trung quoc", "hoa", "quan thoai", "chinese", "mandarin");
        add("fr", "phap", "french");
        add("de", "duc", "german");
        add("ru", "nga", "russian");
        add("es", "tay ban nha", "spanish");
        add("it", "y", "italian");
        add("pt", "bo dao nha", "portuguese");
        add("th", "thai");
        add("lo", "lao");
        add("km", "khmer", "campuchia");
        add("id", "indonesia", "indonesian");
        add("ms", "malaysia", "malay");
        add("ar", "a rap", "arabic");
        add("hi", "hindi");
    }

    private LanguageCodes() {}

    public static String code(String languageRaw) {
        if (languageRaw == null) return null;
        var name = Fold.fold(languageRaw);
        for (var prefix : new String[] {"tieng ", "ngon ngu "}) {
            if (name.startsWith(prefix)) {
                name = name.substring(prefix.length()).trim();
                break;
            }
        }
        return CODES.get(name);
    }

    private static void add(String code, String... names) {
        for (var name : names) CODES.put(name, code);
    }
}
