package com.cvcompass.backend.search.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import com.cvcompass.backend.search.service.SuggestionService;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.scheduling.annotation.ScheduledAnnotationBeanPostProcessor;
import org.springframework.scheduling.config.CronTask;

class SearchV2PropertiesTests {
    private final ApplicationContextRunner context =
            new ApplicationContextRunner().withUserConfiguration(SearchConfiguration.class);

    @Test
    void defaultsKeepSuggestionsDisabled() {
        context.run(
                app -> {
                    assertThat(app).hasNotFailed();
                    var properties = app.getBean(SearchV2Properties.class);
                    assertThat(properties.isEnabled()).isFalse();
                    assertThat(properties.getSuggestLimit()).isEqualTo(8);
                    assertThat(properties.getSuggestMinLength()).isEqualTo(2);
                    assertThat(properties.getSuggestSimilarity()).isEqualByComparingTo("0.3");
                    assertThat(properties.getSuggestionsRefreshCron()).isEqualTo("0 */15 * * * *");
                    assertThat(properties.getMaxChips()).isEqualTo(10);
                    assertThat(properties.getParseMaxLength()).isEqualTo(300);
                    assertThat(properties.getParseMaxPhrases()).isEqualTo(1000);
                    assertThat(properties.getPersonMaxLength()).isEqualTo(100);
                    assertThat(properties.getDefaultLimit()).isEqualTo(30);
                    assertThat(properties.getMaxLimit()).isEqualTo(50);
                    assertThat(properties.getProductSimilarity()).isEqualByComparingTo("0.5");
                    assertThat(properties.getFreeTextSimilarity()).isEqualByComparingTo("0.5");
                    assertThat(properties.getGroupScore()).isEqualByComparingTo("0.7");
                    assertThat(properties.getAboutWeight()).isEqualByComparingTo("0.8");
                    assertThat(properties.getReferenceWeight()).isEqualByComparingTo("0.5");
                    assertThat(properties.getHometownBonus()).isEqualByComparingTo("0.05");
                });
    }

    @Test
    void weightsAndBonusAreConfigurableAndBounded() {
        context.withPropertyValues(
                        "cv.search.v2.about-weight=0.6",
                        "cv.search.v2.reference-weight=0.3",
                        "cv.search.v2.hometown-bonus=0")
                .run(
                        app -> {
                            assertThat(app).hasNotFailed();
                            var properties = app.getBean(SearchV2Properties.class);
                            assertThat(properties.getAboutWeight()).isEqualByComparingTo("0.6");
                            assertThat(properties.getReferenceWeight()).isEqualByComparingTo("0.3");
                            assertThat(properties.getHometownBonus()).isEqualByComparingTo("0");
                        });
        for (String invalid :
                new String[] {
                    "cv.search.v2.about-weight=0",
                    "cv.search.v2.reference-weight=1.1",
                    "cv.search.v2.hometown-bonus=0.6"
                }) {
            context.withPropertyValues(invalid).run(app -> assertThat(app).hasFailed());
        }
    }

    @Test
    void boundsAcceptValidOverrides() {
        for (String[] bounds : new String[][] {{"1", "1", "0.01"}, {"50", "10", "1"}}) {
            context.withPropertyValues(
                            "cv.search.v2.enabled=true",
                            "cv.search.v2.suggest-limit=" + bounds[0],
                            "cv.search.v2.suggest-min-length=" + bounds[1],
                            "cv.search.v2.suggest-similarity=" + bounds[2])
                    .run(
                            app -> {
                                assertThat(app).hasNotFailed();
                                var properties = app.getBean(SearchV2Properties.class);
                                assertThat(properties.isEnabled()).isTrue();
                                assertThat(properties.getSuggestLimit())
                                        .isEqualTo(Integer.parseInt(bounds[0]));
                                assertThat(properties.getSuggestMinLength())
                                        .isEqualTo(Integer.parseInt(bounds[1]));
                                assertThat(properties.getSuggestSimilarity())
                                        .isEqualByComparingTo(bounds[2]);
                            });
        }
    }

    @Test
    void invalidPropertiesFailStartup() {
        for (String property :
                new String[] {
                    "suggest-limit=0",
                    "suggest-limit=51",
                    "suggest-min-length=0",
                    "suggest-min-length=11",
                    "suggest-similarity=0",
                    "suggest-similarity=-0.1",
                    "suggest-similarity=1.1",
                    "suggestions-refresh-cron=",
                    "suggestions-refresh-cron=   "
                }) {
            context.withPropertyValues("cv.search.v2." + property)
                    .run(app -> assertThat(app).as(property).hasFailed());
        }
    }

    @Test
    void invalidSearchPropertiesFailStartup() {
        for (String property :
                new String[] {
                    "max-chips=0",
                    "parse-max-length=0",
                    "parse-max-length=301",
                    "parse-max-phrases=0",
                    "parse-max-phrases=2001",
                    "person-max-length=0",
                    "person-max-length=101",
                    "default-limit=0",
                    "default-limit=51",
                    "max-limit=0",
                    "max-limit=51",
                    "product-similarity=0",
                    "product-similarity=1.1",
                    "free-text-similarity=-0.1",
                    "free-text-similarity=1.1",
                    "group-score=0",
                    "group-score=1.1"
                }) {
            context.withPropertyValues("cv.search.v2." + property)
                    .run(app -> assertThat(app).as(property).hasFailed());
        }
        context.withPropertyValues("cv.search.v2.default-limit=30", "cv.search.v2.max-limit=20")
                .run(app -> assertThat(app).hasFailed());
    }

    @Test
    void enabledJobUsesConfiguredCronAndCallsRefresh() {
        var service = mock(SuggestionService.class);
        String cron = "0 7 * * * *";
        context.withUserConfiguration(SuggestionsRefreshJob.class)
                .withBean(SuggestionService.class, () -> service)
                .withPropertyValues(
                        "cv.search.v2.enabled=true",
                        "cv.search.v2.suggestions-refresh-cron=" + cron)
                .run(
                        app -> {
                            assertThat(app)
                                    .hasNotFailed()
                                    .hasSingleBean(SuggestionsRefreshJob.class);
                            assertThat(
                                            app.getBean(ScheduledAnnotationBeanPostProcessor.class)
                                                    .getScheduledTasks())
                                    .extracting(task -> ((CronTask) task.getTask()).getExpression())
                                    .containsExactly(cron);
                            app.getBean(SuggestionsRefreshJob.class).refresh();
                            verify(service).refresh();
                        });
    }

    @Test
    void disabledFeatureDoesNotCreateJobAndDisabledCronDoesNotScheduleIt() {
        var service = mock(SuggestionService.class);
        context.withUserConfiguration(SuggestionsRefreshJob.class)
                .withBean(SuggestionService.class, () -> service)
                .run(
                        app -> {
                            assertThat(app)
                                    .hasNotFailed()
                                    .doesNotHaveBean(SuggestionsRefreshJob.class);
                            assertThat(
                                            app.getBean(ScheduledAnnotationBeanPostProcessor.class)
                                                    .getScheduledTasks())
                                    .isEmpty();
                        });
        context.withUserConfiguration(SuggestionsRefreshJob.class)
                .withBean(SuggestionService.class, () -> service)
                .withPropertyValues(
                        "cv.search.v2.enabled=true", "cv.search.v2.suggestions-refresh-cron=-")
                .run(
                        app -> {
                            assertThat(app)
                                    .hasNotFailed()
                                    .hasSingleBean(SuggestionsRefreshJob.class);
                            assertThat(
                                            app.getBean(ScheduledAnnotationBeanPostProcessor.class)
                                                    .getScheduledTasks())
                                    .isEmpty();
                        });
        verifyNoInteractions(service);
    }
}
