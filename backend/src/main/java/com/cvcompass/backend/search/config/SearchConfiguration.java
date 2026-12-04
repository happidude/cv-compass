package com.cvcompass.backend.search.config;

import java.time.Clock;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties({SearchProperties.class, SearchV2Properties.class})
@EnableScheduling
public class SearchConfiguration {
    @Bean
    SearchClock searchClock() {
        return new SearchClock(Clock.systemUTC());
    }
}
