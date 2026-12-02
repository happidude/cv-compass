package com.cvcompass.backend.mapping.api;

import java.text.Normalizer;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

public final class DomainLabels {
    public static final String OTHER = "OTHER";
    public static final String OTHER_PREFIX = "Khác: ";
    public static final int MAX_OTHER_LABEL = 40;

    private static final Pattern LINE_BREAK = Pattern.compile("\\R");
    private static final List<Entry> ENTRIES =
            List.of(
                    new Entry("BANKING", "Ngân hàng"),
                    new Entry("FINTECH_PAYMENTS", "Fintech / Thanh toán / Ví điện tử"),
                    new Entry("INSURANCE", "Bảo hiểm"),
                    new Entry("SECURITIES_INVESTMENT", "Chứng khoán / Đầu tư"),
                    new Entry("ECOMMERCE_RETAIL", "TMĐT / Bán lẻ"),
                    new Entry("LOGISTICS", "Logistics / Vận tải / Chuỗi cung ứng"),
                    new Entry("ERP", "ERP / Quản trị doanh nghiệp"),
                    new Entry("CRM_MARKETING", "CRM / Bán hàng / Marketing"),
                    new Entry("HRM", "HRM / Nhân sự"),
                    new Entry("EDUCATION", "Giáo dục / EdTech"),
                    new Entry("HEALTHCARE", "Y tế / HealthTech"),
                    new Entry("PHARMA_MEDICAL", "Dược phẩm / Thiết bị y tế"),
                    new Entry("FMCG", "FMCG / Hàng tiêu dùng"),
                    new Entry("FOOD_BEVERAGE", "Thực phẩm & Đồ uống"),
                    new Entry("AGRICULTURE", "Nông nghiệp / Thức ăn chăn nuôi"),
                    new Entry("MANUFACTURING", "Sản xuất công nghiệp"),
                    new Entry("CONSTRUCTION_REAL_ESTATE", "Xây dựng / Bất động sản"),
                    new Entry("ENERGY", "Năng lượng / Dầu khí"),
                    new Entry("TELECOM", "Viễn thông"),
                    new Entry("MEDIA_GAME", "Truyền thông / Giải trí / Game"),
                    new Entry("TRAVEL_HOSPITALITY", "Du lịch / Khách sạn / Hàng không"),
                    new Entry("AUTOMOTIVE", "Ô tô / Xe máy"),
                    new Entry("GOVERNMENT", "Chính phủ / Dịch vụ công"),
                    new Entry("CYBERSECURITY", "An ninh mạng"),
                    new Entry("CLOUD_DEVOPS", "Hạ tầng / Cloud / DevOps"),
                    new Entry("DATA_AI", "Dữ liệu / AI"),
                    new Entry(OTHER, "Khác"));
    private static final Map<String, Entry> BY_LABEL =
            Map.copyOf(
                    ENTRIES.stream().collect(Collectors.toMap(Entry::label, Function.identity())));
    private static final Map<String, Entry> BY_CODE =
            Map.copyOf(
                    ENTRIES.stream().collect(Collectors.toMap(Entry::code, Function.identity())));

    private DomainLabels() {}

    public static Optional<String> codeOf(String nfcLabel) {
        return Optional.ofNullable(nfcLabel == null ? null : BY_LABEL.get(nfcLabel))
                .map(Entry::code);
    }

    public static Optional<String> labelOf(String code) {
        return Optional.ofNullable(code == null ? null : BY_CODE.get(code)).map(Entry::label);
    }

    public static List<Entry> entries() {
        return ENTRIES;
    }

    public static Optional<Domain> parse(String raw) {
        if (raw == null) return Optional.empty();
        String value = Normalizer.normalize(raw, Normalizer.Form.NFC).strip();
        var known = codeOf(value);
        if (known.isPresent()) {
            return known.filter(code -> !OTHER.equals(code)).map(code -> new Domain(code, null));
        }
        String prefix = OTHER_PREFIX.stripTrailing();
        if (!value.startsWith(prefix)) return Optional.empty();
        String label = value.substring(prefix.length()).strip();
        var knownOther = codeOf(label);
        if (knownOther.isPresent()) {
            return knownOther
                    .filter(code -> !OTHER.equals(code))
                    .map(code -> new Domain(code, null));
        }
        int length = label.codePointCount(0, label.length());
        if (length == 0 || length > MAX_OTHER_LABEL || LINE_BREAK.matcher(label).find()) {
            return Optional.empty();
        }
        return Optional.of(new Domain(OTHER, label));
    }

    public record Entry(String code, String label) {}

    public record Domain(String code, String otherLabel) {}
}
