package com.cvcompass.backend.search.config;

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
