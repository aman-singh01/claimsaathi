package com.claimsaathi.jobs;

import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** One job at a time, to stay within the memory of a small server. */
@Component
@ConditionalOnBooleanProperty("claimsaathi.worker-enabled")
class JobPoller {
    private final JobWorker worker;

    JobPoller(JobWorker worker) {
        this.worker = worker;
    }

    @Scheduled(fixedDelay = 500)
    void drain() {
        while (!Thread.currentThread().isInterrupted() && worker.runOne()) {
            // keep going until the queue is empty
        }
    }
}
