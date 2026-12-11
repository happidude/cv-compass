package com.cvcompass.backend;

import static org.assertj.core.api.Assertions.*;

import com.cvcompass.backend.ingestion.config.*;
import jakarta.validation.Validation;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

class OcrIntegrationConfigurationTests {
    @Test
    void integrationDefaultsOffAndIndependentOfDbSeam() {
        new ApplicationContextRunner()
                .withUserConfiguration(OcrJobConfiguration.class, OcrIntegrationConfiguration.class)
                .run(
                        context -> {
                            assertThat(context).hasNotFailed();
                            assertThat(context.getBean(OcrIntegrationProperties.class).isEnabled())
                                    .isFalse();
                        });
    }

    @Test
    void enabledWithoutEnrollmentIsRejected() {
        new ApplicationContextRunner()
                .withUserConfiguration(OcrJobConfiguration.class, OcrIntegrationConfiguration.class)
                .withPropertyValues("cv.ocr.enabled=true", "cv.ocr.integration.enabled=true")
                .run(context -> assertThat(context).hasFailed());
    }

    @Test
    void profileResultVersionAcceptsV1V2V21AndRejectsOthers() {
        try (var factory = Validation.buildDefaultValidatorFactory()) {
            var validator = factory.getValidator();
            for (String version :
                    java.util.List.of(
                            "cv-compass.ocr/1.0", "cv-compass.ocr/2.0", "cv-compass.ocr/2.1")) {
                var profile = new OcrIntegrationProperties.Profile();
                profile.setResultVersion(version);
                assertThat(validator.validateProperty(profile, "resultVersion")).isEmpty();
            }
            for (String version : java.util.List.of("cv-compass.ocr/2.2", "cv-compass.ocr/3.0")) {
                var profile = new OcrIntegrationProperties.Profile();
                profile.setResultVersion(version);
                assertThat(validator.validateProperty(profile, "resultVersion")).hasSize(1);
            }
            assertThat(new OcrIntegrationProperties.Profile().getResultVersion())
                    .isEqualTo("cv-compass.ocr/1.0");
        }
    }

    @Test
    void bodyCeilingAndTimingCannotBeBypassed() {
        try (var factory = Validation.buildDefaultValidatorFactory()) {
            var properties = new OcrIntegrationProperties();
            properties.setControlBodyBytes(16385);
            properties.setDownloadTimeout(java.time.Duration.ZERO);
            assertThat(factory.getValidator().validate(properties)).hasSize(2);
        }
    }
}
