package com.claimsaathi.cases;

import com.claimsaathi.shared.ApiException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.Semaphore;

/**
 * Live progress over server-sent events. Events are read from the database, so they reach the
 * browser whichever server runs the job, and a reconnecting browser misses nothing.
 */
@Component
class CaseEventStream {
    private static final Duration LONGEST = Duration.ofMinutes(2);
    private static final int CHECKS_PER_HEARTBEAT = 15;
    private final Semaphore connections = new Semaphore(100);
    private final CaseService cases;

    CaseEventStream(CaseService cases) {
        this.cases = cases;
    }

    SseEmitter open(UUID userId, UUID caseId, long lastEventId) {
        cases.status(userId, caseId);
        if (!connections.tryAcquire()) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "Too many live connections. Try again shortly.");
        }
        SseEmitter emitter = new SseEmitter(LONGEST.plusSeconds(10).toMillis());
        Thread.startVirtualThread(() -> {
            try {
                send(emitter, userId, caseId, lastEventId);
                emitter.complete();
            } catch (Exception e) {
                emitter.completeWithError(e);
            } finally {
                connections.release();
            }
        });
        return emitter;
    }

    private void send(SseEmitter emitter, UUID userId, UUID caseId, long lastId) throws Exception {
        long end = System.nanoTime() + LONGEST.toNanos();
        for (int check = 1; System.nanoTime() < end; check++) {
            // Status is read first: if the job is over, all of its events are already saved
            boolean busy = cases.status(userId, caseId).busy();
            for (CaseService.CaseEvent event : cases.eventsAfter(caseId, lastId)) {
                emitter.send(SseEmitter.event().id(String.valueOf(event.id())).name("progress").data(event));
                lastId = event.id();
            }
            if (!busy) {
                return;
            }
            if (check % CHECKS_PER_HEARTBEAT == 0) {
                emitter.send(SseEmitter.event().comment("still working"));
            }
            Thread.sleep(700);
        }
    }
}
