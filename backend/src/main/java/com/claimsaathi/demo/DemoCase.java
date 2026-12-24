package com.claimsaathi.demo;

import com.claimsaathi.audit.AuditContext;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.io.InputStream;

@Component
public class DemoCase {
    private final AuditContext context;

    DemoCase(JsonMapper mapper) throws IOException {
        try (InputStream in = new ClassPathResource("demo/room-rent-case.json").getInputStream()) {
            this.context = mapper.readValue(in, AuditContext.class);
        }
    }

    public AuditContext context() {
        return context;
    }
}
