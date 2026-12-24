package com.claimsaathi.cases;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;

/** Removes expired cases, demo users and sign-ins, then any stored file no case refers to. */
@Component
class ExpiryCleanup {
    private final JdbcClient jdbc;
    private final FileStorage files;

    ExpiryCleanup(JdbcClient jdbc, FileStorage files) {
        this.jdbc = jdbc;
        this.files = files;
    }

    @Scheduled(fixedDelay = 3_600_000, initialDelay = 60_000)
    void run() throws IOException {
        jdbc.sql("DELETE FROM cases WHERE expires_at < now()").update();
        jdbc.sql("DELETE FROM users WHERE expires_at < now()").update();
        jdbc.sql("DELETE FROM refresh_tokens WHERE expires_at < now()").update();
        // Files are listed before documents, so a file saved in between is never mistaken for an orphan
        List<String> orphans = new ArrayList<>(files.keysOlderThan(Duration.ofHours(1)));
        orphans.removeAll(new HashSet<>(jdbc.sql("SELECT storage_key FROM documents").query(String.class).list()));
        files.delete(orphans);
    }
}
