package com.claimsaathi.jobs;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

@Component
public class JobWorker {
    static final int MAX_ATTEMPTS = 3;
    private static final Duration RENEW_EVERY = Duration.ofMinutes(1);
    private static final String GAVE_UP = "Something went wrong on our side. Please try again.";
    private static final Logger log = LoggerFactory.getLogger(JobWorker.class);

    private static final class LeaseLostException extends RuntimeException {
    }

    private final JobQueue queue;
    private final TransactionTemplate transaction;
    private final Map<JobType, JobHandler> handlers = new EnumMap<>(JobType.class);

    JobWorker(JobQueue queue, TransactionTemplate transaction, List<JobHandler> handlers) {
        this.queue = queue;
        this.transaction = transaction;
        handlers.forEach(h -> this.handlers.put(h.type(), h));
    }

    /** Runs the next due job. Returns false when there is none. */
    public boolean runOne() {
        Optional<JobQueue.Job> next = queue.claim();
        next.ifPresent(this::run);
        return next.isPresent();
    }

    void run(JobQueue.Job job) {
        JobHandler handler = handlers.get(job.type());
        if (job.attempts() > MAX_ATTEMPTS) {
            giveUp(job, handler, GAVE_UP, "worker stopped during every attempt");
            return;
        }
        try {
            Runnable save = prepareWithLease(job, handler);
            transaction.executeWithoutResult(tx -> {
                if (!queue.finish(job, "DONE", null)) {
                    throw new LeaseLostException();
                }
                save.run();
            });
        } catch (LeaseLostException e) {
            log.warn("Job {} was taken over or its case deleted; result dropped", job.id());
        } catch (JobRejectedException e) {
            giveUp(job, handler, e.getMessage(), "rejected");
        } catch (Exception | StackOverflowError e) {
            // Only the type is kept: messages can quote the user's document
            String error = e.getClass().getSimpleName();
            log.error("Job {} attempt {} failed: {}", job.id(), job.attempts(), error);
            if (job.attempts() >= MAX_ATTEMPTS) {
                giveUp(job, handler, GAVE_UP, error);
            } else {
                queue.retry(job, error, 5 * job.attempts() * job.attempts());
            }
        }
    }

    /** Reading with a local model can outlast the lease, so it is renewed until the work ends or the process dies. */
    private Runnable prepareWithLease(JobQueue.Job job, JobHandler handler) throws Exception {
        Thread renewal = Thread.startVirtualThread(() -> {
            try {
                do {
                    Thread.sleep(RENEW_EVERY);
                } while (renewQuietly(job));
            } catch (InterruptedException e) {
                // the work has ended
            }
        });
        try {
            return handler.prepare(job.caseId());
        } finally {
            renewal.interrupt();
        }
    }

    /** A failed renewal is tried again: the lease outlasts several of them. */
    private boolean renewQuietly(JobQueue.Job job) {
        try {
            return queue.renew(job);
        } catch (RuntimeException e) {
            log.warn("Could not renew job {}: {}", job.id(), e.getClass().getSimpleName());
            return true;
        }
    }

    private void giveUp(JobQueue.Job job, JobHandler handler, String reason, String error) {
        transaction.executeWithoutResult(tx -> {
            if (queue.finish(job, "DEAD", error)) {
                handler.failed(job.caseId(), reason);
            }
        });
    }
}
