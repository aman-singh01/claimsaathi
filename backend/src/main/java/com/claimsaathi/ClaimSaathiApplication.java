package com.claimsaathi;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;
import org.springframework.scheduling.annotation.EnableScheduling;

import java.util.TimeZone;

@SpringBootApplication
@ConfigurationPropertiesScan
@EnableScheduling
public class ClaimSaathiApplication {
    public static void main(String[] args) {
        // Also avoids zone names PostgreSQL may not know, such as Windows' Asia/Calcutta
        TimeZone.setDefault(TimeZone.getTimeZone("UTC"));
        SpringApplication.run(ClaimSaathiApplication.class, args);
    }
}
