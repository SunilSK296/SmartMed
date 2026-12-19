package com.smartmed;

import com.smartmed.config.AppProperties;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.scheduling.annotation.EnableScheduling;

/** SmartMed - modular monolith with four engines (E1 OS, E2 DAA, E3 Database, E4 Web). */
@SpringBootApplication
@EnableScheduling
@EnableConfigurationProperties(AppProperties.class)
public class SmartMedApplication {

    public static void main(String[] args) {
        SpringApplication.run(SmartMedApplication.class, args);
    }
}
