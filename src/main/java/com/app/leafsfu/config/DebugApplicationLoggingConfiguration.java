package com.app.leafsfu.config;

import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.logging.LogLevel;
import org.springframework.boot.logging.LoggingSystem;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
@ConditionalOnProperty(name = "debug", havingValue = "true")
public class DebugApplicationLoggingConfiguration {

    @Bean
    ApplicationRunner enableSfuDebugLogging(LoggingSystem loggingSystem) {
        return args -> loggingSystem.setLogLevel("com.app.leafsfu", LogLevel.DEBUG);
    }
}
