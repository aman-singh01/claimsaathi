package com.claimsaathi.cases;

import com.claimsaathi.shared.AppProperties;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;

/** Files on local disk under random names; names given by users never reach the file system. */
@Component
class FileStorage {
    /** Built-in documents are read from the application itself, so demos survive a host that wipes its disk. */
    private static final String DEMO_PREFIX = "demo:";

    record Stored(String key, long size, String sha256) {
    }

    private final Path root;

    FileStorage(AppProperties properties) throws IOException {
        this.root = Files.createDirectories(properties.uploadDir().toAbsolutePath().normalize());
    }

    Stored save(InputStream content) throws IOException {
        String key = UUID.randomUUID().toString();
        Path file = root.resolve(key);
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            long size = Files.copy(new DigestInputStream(content, digest), file);
            return new Stored(key, size, HexFormat.of().formatHex(digest.digest()));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        } catch (IOException e) {
            Files.deleteIfExists(file);
            throw e;
        }
    }

    static Stored demo(String fileName) {
        try (InputStream in = new ClassPathResource("demo/" + fileName).getInputStream()) {
            byte[] content = in.readAllBytes();
            String hash = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(content));
            return new Stored(DEMO_PREFIX + fileName, content.length, hash);
        } catch (IOException | NoSuchAlgorithmException e) {
            throw new IllegalStateException("Missing demo document " + fileName, e);
        }
    }

    /** Copies the document to a path, because PDFBox reads files with far less memory than streams. */
    void copyTo(String key, Path target) throws IOException {
        try (InputStream in = open(key)) {
            Files.copy(in, target, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    private InputStream open(String key) throws IOException {
        return resource(key).getInputStream();
    }

    Resource resource(String key) {
        return key.startsWith(DEMO_PREFIX)
                ? new ClassPathResource("demo/" + key.substring(DEMO_PREFIX.length()))
                : new FileSystemResource(root.resolve(UUID.fromString(key).toString()));
    }

    /** Failures are only logged: the hourly sweep removes whatever is left. */
    void delete(List<String> keys) {
        for (String key : keys) {
            if (!key.startsWith(DEMO_PREFIX)) {
                try {
                    Files.deleteIfExists(root.resolve(UUID.fromString(key).toString()));
                } catch (IOException e) {
                    LoggerFactory.getLogger(FileStorage.class).warn("Could not delete a stored file yet: {}", e.getClass().getSimpleName());
                }
            }
        }
    }

    /** Stored files old enough that no upload can still be in progress for them. */
    List<String> keysOlderThan(Duration age) throws IOException {
        Instant cutoff = Instant.now().minus(age);
        try (Stream<Path> files = Files.list(root)) {
            return files.filter(f -> f.getFileName().toString().matches("[0-9a-f-]{36}"))
                    .filter(f -> f.toFile().lastModified() < cutoff.toEpochMilli())
                    .map(f -> f.getFileName().toString()).toList();
        }
    }
}
