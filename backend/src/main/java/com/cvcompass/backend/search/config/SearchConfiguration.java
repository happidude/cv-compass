package com.cvcompass.backend.search.config;

import java.time.Clock;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(SearchProperties.class)
@EnableScheduling
public class SearchConfiguration {
    @Bean
    @ConditionalOnMissingBean(Clock.class)
    Clock searchClock() {
        return Clock.systemUTC();
    }
}
