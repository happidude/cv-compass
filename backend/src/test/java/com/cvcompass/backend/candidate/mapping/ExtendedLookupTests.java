package com.cvcompass.backend.candidate.mapping;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Arrays;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class ExtendedLookupTests {
    @ParameterizedTest
    @CsvSource(
            delimiter = '|',
            value = {
                "Tiến sĩ Khoa học máy tính|DOCTOR",
                "PhD in Synthetic Studies|DOCTOR",
                "Ph.D.|DOCTOR",
                "Doctorate|DOCTOR",
                "MBA|MBA",
                "Thạc sĩ Quản trị kinh doanh|MBA",
                "Thạc sĩ Kỹ thuật|MASTER",
                "Master of Science|MASTER",
                "MSc|MASTER",
                "M.Sc|MASTER",
                "M.Eng|MASTER",
                "MEng|MASTER",
                "M.A.|MASTER",
                "Kỹ sư phần mềm|ENGINEER",
                "Engineer|ENGINEER",
                "Cử nhân Kinh tế|BACHELOR",
                "Bachelor of Arts|BACHELOR",
                "BSc|BACHELOR",
                "B.Sc|BACHELOR",
                "B.Eng|BACHELOR",
                "BEng|BACHELOR",
                "B.A.|BACHELOR",
                "Đại học Công nghệ|BACHELOR",
                "Associate degree|ASSOCIATE",
                "Cao đẳng Nghề|COLLEGE",
                "Trung cấp|VOCATIONAL",
                "Sơ cấp|VOCATIONAL",
                "Học nghề|VOCATIONAL",
                "Vocational|VOCATIONAL",
                "Chứng nhận khóa học|OTHER",
                "Bachelor and Master of Synthetic Arts|MASTER",
                "Ph.D|DOCTOR",
                "M.A|MASTER",
                "B.A|BACHELOR",
                "B.Sc/M.Sc|MASTER",
                "Masterpiece class|OTHER"
            })
    void degreeLevelFollowsPriorityAndWholeWordMatching(String raw, String expected) {
        assertThat(DegreeLevels.level(raw)).isEqualTo(expected);
    }

    @Test
    void degreeLevelNullStaysNull() {
        assertThat(DegreeLevels.level(null)).isNull();
    }

    @Test
    void languageCodeTableIsComplete() {
        var table =
                Map.ofEntries(
                        Map.entry("en", "anh,anh van,anh ngu,english"),
                        Map.entry("vi", "viet,vietnamese"),
                        Map.entry("ja", "nhat,nhat ngu,japanese"),
                        Map.entry("ko", "han,han quoc,korean"),
                        Map.entry("zh", "trung,trung quoc,hoa,quan thoai,chinese,mandarin"),
                        Map.entry("fr", "phap,french"),
                        Map.entry("de", "duc,german"),
                        Map.entry("ru", "nga,russian"),
                        Map.entry("es", "tay ban nha,spanish"),
                        Map.entry("it", "y,italian"),
                        Map.entry("pt", "bo dao nha,portuguese"),
                        Map.entry("th", "thai"),
                        Map.entry("lo", "lao"),
                        Map.entry("km", "khmer,campuchia"),
                        Map.entry("id", "indonesia,indonesian"),
                        Map.entry("ms", "malaysia,malay"),
                        Map.entry("ar", "a rap,arabic"),
                        Map.entry("hi", "hindi"));
        table.forEach(
                (code, names) ->
                        Arrays.stream(names.split(","))
                                .forEach(
                                        name -> {
                                            assertThat(LanguageCodes.code(name)).isEqualTo(code);
                                            assertThat(LanguageCodes.code("Tiếng " + name))
                                                    .isEqualTo(code);
                                            assertThat(LanguageCodes.code("Ngôn ngữ " + name))
                                                    .isEqualTo(code);
                                        }));
    }

    @Test
    void languageCodeFoldsAccentsAndRejectsUnknownOrPartial() {
        assertThat(LanguageCodes.code("Tiếng Anh")).isEqualTo("en");
        assertThat(LanguageCodes.code("  TIẾNG  Nhật ")).isEqualTo("ja");
        assertThat(LanguageCodes.code("Tiếng Anh giao tiếp")).isNull();
        assertThat(LanguageCodes.code("Klingon")).isNull();
        assertThat(LanguageCodes.code(null)).isNull();
    }
}
