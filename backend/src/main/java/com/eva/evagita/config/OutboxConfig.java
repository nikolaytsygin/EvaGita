package com.eva.evagita.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.json.JsonMapper;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class OutboxConfig {
    @Bean
    ObjectMapper outboxObjectMapper() {
        return JsonMapper.builder().findAndAddModules().build();
    }
}
