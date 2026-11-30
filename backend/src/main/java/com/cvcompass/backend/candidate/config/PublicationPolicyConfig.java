package com.cvcompass.backend.candidate.config;

import com.cvcompass.backend.candidate.dto.PublicationPolicy;
import com.cvcompass.backend.ingestion.candidateapi.DocumentSource;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(PublicationProperties.class)
public class PublicationPolicyConfig {
    /** Reads the properties on each call so a changed policy takes effect without a rebuild. */
    @Bean
    PublicationPolicy publicationPolicy(PublicationProperties properties) {
        return source ->
                (source == DocumentSource.IMPORT
                                ? properties.getPolicy().getImport()
                                : properties.getPolicy().getUpload())
                        == PublicationProperties.Policy.DIRECT;
    }
}
