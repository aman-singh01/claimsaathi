package com.claimsaathi.shared;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.nio.file.Path;

@ConfigurationProperties("claimsaathi")
public record AppProperties(Path uploadDir, boolean uploadsEnabled, String jwtSecret, boolean secureCookies,
                            boolean workerEnabled, boolean aiEnabled, String aiModel, int authRequestsPerMinute,
                            int requestsPerMinute, String sourceUrl, String ocrCommand) {
}
