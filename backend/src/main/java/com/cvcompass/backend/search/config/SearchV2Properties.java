package com.cvcompass.backend.search.config;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.math.BigDecimal;
import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

@Getter
@Setter
@Validated
@ConfigurationProperties("cv.search.v2")
public class SearchV2Properties {
    private boolean enabled = false;

    @Min(1)
    private int maxChips = 10;

    @Min(1)
    @Max(300)
    private int parseMaxLength = 300;

    @Min(1)
    @Max(2000)
    private int parseMaxPhrases = 1000;

    @Min(1)
    @Max(100)
    private int personMaxLength = 100;

    @Min(1)
    @Max(50)
    private int defaultLimit = 30;

    @Min(1)
    @Max(50)
    private int maxLimit = 50;

    @NotNull
    @DecimalMin(value = "0", inclusive = false)
    @DecimalMax("1")
    private BigDecimal productSimilarity = new BigDecimal("0.5");

    @NotNull
    @DecimalMin(value = "0", inclusive = false)
    @DecimalMax("1")
    private BigDecimal freeTextSimilarity = new BigDecimal("0.5");

    @NotNull
    @DecimalMin(value = "0", inclusive = false)
    @DecimalMax("1")
    private BigDecimal groupScore = new BigDecimal("0.7");

    // Weights scale a weaker source before it competes with a direct title/company/product match.
    @NotNull
    @DecimalMin(value = "0", inclusive = false)
    @DecimalMax("1")
    private BigDecimal aboutWeight = new BigDecimal("0.8");

    @NotNull
    @DecimalMin(value = "0", inclusive = false)
    @DecimalMax("1")
    private BigDecimal referenceWeight = new BigDecimal("0.5");

    @NotNull
    @DecimalMin("0")
    @DecimalMax("0.5")
    private BigDecimal hometownBonus = new BigDecimal("0.05");

    // Candidates matching only some chip kinds form the PARTIAL group; false restores the old SQL.
    private boolean partialEnabled = true;

    // Generic words that must never pull every company starting with them into a name family.
    private java.util.List<String> companyFamilyStopwords =
            java.util.List.of(
                    "cong ty",
                    "tap doan",
                    "viet",
                    "vietnam",
                    "viet nam",
                    "group",
                    "company",
                    "corporation",
                    "corp",
                    "jsc",
                    "co",
                    "ltd",
                    "tnhh");

    @AssertTrue(message = "defaultLimit must not exceed maxLimit")
    public boolean isLimitRangeValid() {
        return defaultLimit <= maxLimit;
    }

    @Min(1)
    @Max(50)
    private int suggestLimit = 8;

    @Min(1)
    @Max(10)
    private int suggestMinLength = 2;

    @NotNull
    @DecimalMin(value = "0", inclusive = false)
    @DecimalMax("1")
    private BigDecimal suggestSimilarity = new BigDecimal("0.3");

    @NotBlank private String suggestionsRefreshCron = "0 */15 * * * *";
}
