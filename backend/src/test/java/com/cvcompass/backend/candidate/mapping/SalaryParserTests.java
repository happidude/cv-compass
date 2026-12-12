package com.cvcompass.backend.candidate.mapping;

import static org.assertj.core.api.Assertions.assertThat;

import com.cvcompass.backend.candidate.dto.ParsedSalary;
import java.math.BigDecimal;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class SalaryParserTests {
    // raw | min | max | currency | period | taxBasis | negotiable | complete ; '-' = null
    @ParameterizedTest(name = "{0}")
    @CsvSource(
            delimiter = '|',
            nullValues = "-",
            value = {
                "15-18tr net/tháng|15000000|18000000|VND|MONTH|NET|false|true",
                "$1,200/month gross|1200|1200|USD|MONTH|GROSS|false|true",
                "Thỏa thuận|-|-|-|-|-|true|true",
                "Thương lượng|-|-|-|-|-|true|true",
                "1,5 tỷ/năm|1500000000|1500000000|VND|YEAR|-|false|true",
                "trên 20 triệu/tháng|20000000|-|VND|MONTH|-|false|true",
                "up to 3000 USD per month|-|3000|USD|MONTH|-|false|true",
                "15.000.000 VNĐ/tháng|15000000|15000000|VND|MONTH|-|false|true",
                "20M gross|20000000|20000000|-|-|GROSS|false|false",
                "20M USD/month gross|20000000|20000000|USD|MONTH|GROSS|false|true",
                "Negotiable|-|-|-|-|-|true|true",
                "12-15 triệu (thỏa thuận)|12000000|15000000|VND|-|-|true|false",
                "12-15 triệu/tháng (thỏa thuận)|12000000|15000000|VND|MONTH|-|true|true",
                "¥300,000/月|300000|300000|-|MONTH|-|false|false",
                "300,000 円/月|300000|300000|JPY|MONTH|-|false|true",
                "15,5|-|-|-|-|-|false|false",
                "15.5|-|-|-|-|-|false|false",
                "1,5 triệu/tháng|1500000|1500000|VND|MONTH|-|false|true",
                "1.5M USD/year|1500000|1500000|USD|YEAR|-|false|true",
                "15 triệu - 10 triệu /tháng|-|-|VND|MONTH|-|false|false",
                "from 2000 to 1000 USD monthly|-|-|USD|MONTH|-|false|false",
                "15tr USD/month|15000000|15000000|-|MONTH|-|false|false",
                "4.000 – 6,000 USD|4000|6000|USD|-|-|false|false",
                "4.000 — 6,000 USD|4000|6000|USD|-|-|false|false",
                "15 – 20 triệu|15000000|20000000|VND|-|-|false|false",
                "15 — 20 triệu|15000000|20000000|VND|-|-|false|false",
                "1000 USD - 20 triệu VND /tháng|1000|20000000|-|MONTH|-|false|false",
                "1000 USD - 20 triệu/tháng|1000|20000000|-|MONTH|-|false|false",
                "500 usd eur month|500|500|-|MONTH|-|false|false",
                "1200 USD|1200|1200|USD|-|-|false|false",
                "1200 /month|1200|1200|-|MONTH|-|false|false",
                "từ 15 đến 18 triệu một tháng|15000000|18000000|VND|MONTH|-|false|true",
                "từ 15 triệu/tháng|15000000|-|VND|MONTH|-|false|true",
                "20 triệu/tháng (làm việc tại Việt Nam)|20000000|20000000|VND|MONTH|-|false|true",
                "Hà Nam 15 triệu/tháng|15000000|15000000|VND|MONTH|-|false|true",
                "từ 15 triệu|15000000|-|VND|-|-|false|false",
                "từ mức 15 triệu/tháng|15000000|-|VND|MONTH|-|false|false",
                "từ khoảng 15tr/tháng|15000000|-|VND|MONTH|-|false|false",
                "Tư vấn viên 15 triệu/tháng|15000000|15000000|VND|MONTH|-|false|true",
                "tư vấn, tối đa 20 triệu/tháng|-|20000000|VND|MONTH|-|false|true",
                "Tư vấn: 15 - 20 triệu/tháng|15000000|20000000|VND|MONTH|-|false|true",
                "15tr/năm|15000000|15000000|VND|YEAR|-|false|true",
                "mỗi năm 200 triệu|200000000|200000000|VND|YEAR|-|false|true",
                "15 – 18 triệu /tháng|15000000|18000000|VND|MONTH|-|false|true",
                "15 ~ 18 triệu /tháng|15000000|18000000|VND|MONTH|-|false|true",
                "1000 to 1500 USD/month|1000|1500|USD|MONTH|-|false|true",
                "≥ 2000 USD/month|2000|-|USD|MONTH|-|false|true",
                ">= 2000 USD/month|2000|-|USD|MONTH|-|false|true",
                "≤ 3000 USD/month|-|3000|USD|MONTH|-|false|true",
                "at least 2,000 USD/month|2000|-|USD|MONTH|-|false|true",
                "tối đa 30 triệu/tháng|-|30000000|VND|MONTH|-|false|true",
                "dưới 10 triệu/tháng|-|10000000|VND|MONTH|-|false|true",
                "€4,000 per year|4000|4000|EUR|YEAR|-|false|true",
                "$1,200.50/hour|1200.50|1200.50|USD|HOUR|-|false|true",
                "25 usd/h|25|25|USD|HOUR|-|false|true",
                "50 SGD/hourly|50|50|SGD|HOUR|-|false|true",
                "20 đô la/giờ|20|20|USD|HOUR|-|false|true",
                "10 triệu thực nhận/tháng|10000000|10000000|VND|MONTH|NET|false|true",
                "10 triệu gross net/tháng|10000000|10000000|VND|MONTH|-|false|false",
                "10 triệu gross net|10000000|10000000|VND|-|-|false|false",
                "10 triệu/tháng/năm|10000000|10000000|VND|-|-|false|false",
                "15k usd/year|15000|15000|USD|YEAR|-|false|true",
                "3.000.000 đồng/tháng|3000000|3000000|VND|MONTH|-|false|true",
                "99999999999999999999999999 VND/month|-|-|VND|MONTH|-|false|false",
                "50000000 ty VND/month|-|-|VND|MONTH|-|false|false",
                "abc xyz|-|-|-|-|-|false|false",
                "10-20-30 triệu/tháng|-|-|VND|MONTH|-|false|false",
                "độ 15 triệu/tháng|15000000|15000000|VND|MONTH|-|false|true",
                "15 triệu do công ty trả/tháng|15000000|15000000|VND|MONTH|-|false|true",
                "20 đô/giờ|20|20|USD|HOUR|-|false|true",
                "20 do la/gio|20|20|USD|HOUR|-|false|true",
                "20 dollar/hour|20|20|USD|HOUR|-|false|true",
                "> 2000 USD/month|2000|-|USD|MONTH|-|false|true",
                "< 2000 USD/month|-|2000|USD|MONTH|-|false|true",
                "20tr+/tháng|20000000|-|VND|MONTH|-|false|true",
                "15 triệu + thưởng/tháng|15000000|-|VND|MONTH|-|false|false",
                "15tr + phụ cấp|15000000|-|VND|-|-|false|false",
                "20 triệu+|20000000|-|VND|-|-|false|false",
                "20 triệu + /tháng|20000000|-|VND|MONTH|-|false|true",
                "contact +84901234567 15 triệu/tháng|-|-|VND|MONTH|-|false|false",
                "từ 15 đến|-|-|-|-|-|false|false",
                "20 \u0111o\u0302/gi\u1edd|20|20|USD|HOUR|-|false|true",
                "20 đổ/giờ|20|20|-|HOUR|-|false|false",
                "20 đỗ/giờ|20|20|-|HOUR|-|false|false",
                "đến 20 triệu/tháng|-|20000000|VND|MONTH|-|false|true",
                "15 triệu - 18/tháng|15000000|18000000|VND|MONTH|-|false|true",
                "15−18 triệu/tháng|15000000|18000000|VND|MONTH|-|false|true",
                "15—18 triệu/tháng|15000000|18000000|VND|MONTH|-|false|true",
                "1.500 triệu/năm|1500000000|1500000000|VND|YEAR|-|false|true",
                "Thỏa thuận/tháng|-|-|-|MONTH|-|true|true",
                "deal|-|-|-|-|-|true|true",
                "2 bn USD/year|2000000000|2000000000|USD|YEAR|-|false|true",
                "1 billion USD annual|1000000000|1000000000|USD|YEAR|-|false|true",
                "500 ngàn/giờ|500000|500000|VND|HOUR|-|false|true",
                "1.200,50 EUR/month|1200.50|1200.50|EUR|MONTH|-|false|true",
                "60000 USD per year|60000|60000|USD|YEAR|-|false|true",
            })
    void parsesTable(
            String raw,
            BigDecimal min,
            BigDecimal max,
            String currency,
            String period,
            String taxBasis,
            boolean negotiable,
            boolean complete) {
        var parsed = SalaryParser.parse(raw);
        assertThat(parsed)
                .as(raw)
                .extracting(
                        p -> scaled(p.min()),
                        p -> scaled(p.max()),
                        ParsedSalary::currency,
                        ParsedSalary::period,
                        ParsedSalary::taxBasis,
                        ParsedSalary::negotiable,
                        ParsedSalary::complete)
                .containsExactly(
                        scaled(min), scaled(max), currency, period, taxBasis, negotiable, complete);
    }

    private static String scaled(BigDecimal value) {
        return value == null ? null : value.setScale(2).toPlainString();
    }

    @Test
    void nullAndBlankGiveEmptyIncomplete() {
        var empty = new ParsedSalary(null, null, null, null, null, false, false);
        assertThat(SalaryParser.parse(null)).isEqualTo(empty);
        assertThat(SalaryParser.parse("   ")).isEqualTo(empty);
    }

    @Test
    void neverThrowsOnHostileInput() {
        assertThat(SalaryParser.parse("9".repeat(10_000)).complete()).isFalse();
        assertThat(SalaryParser.parse("1,".repeat(5_000)).complete()).isFalse();
        assertThat(SalaryParser.parse("\u0000😀 ¤ ٣٤ ,.,. -- ~").complete()).isFalse();
        assertThat(SalaryParser.parse("1".repeat(40) + " tr").min()).isNull();
    }

    @Test
    void overlongInputIsEmptyEvenWithNegotiableText() {
        var parsed = SalaryParser.parse("thỏa thuận " + "x".repeat(1_100));
        assertThat(parsed).isEqualTo(new ParsedSalary(null, null, null, null, null, false, false));
    }

    @Test
    void valuesCarryScaleTwo() {
        assertThat(SalaryParser.parse("1.5M USD/month").min())
                .isEqualTo(new BigDecimal("1500000.00"));
    }
}
