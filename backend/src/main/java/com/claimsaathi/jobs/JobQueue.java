package com.claimsaathi.jobs;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.util.Optional;
import java.util.UUID;

/**
 * A job queue in PostgreSQL. SKIP LOCKED lets several workers claim jobs without waiting for each
 * other. A claim is a lease: if the worker dies, the job can be claimed again once it runs out.
 * The attempt number identifies the claim, so a slow worker whose lease expired cannot save.
 */
@Repository
public class JobQueue {
    public record Job(long id, UUID caseId, JobType type, int attempts) {
    }

    private final JdbcClient jdbc;

    JobQueue(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** Call inside the transaction that changes the case, so neither can exist without the other. */
    public void enqueue(UUID caseId, JobType type) {
        jdbc.sql("INSERT INTO jobs (case_id, type) VALUES (?, ?)").params(caseId, type.name()).update();
    }

    Optional<Job> claim() {
        return jdbc.sql("""
                UPDATE jobs SET status = 'RUNNING', attempts = attempts + 1, locked_until = now() + interval '5 minutes'
                WHERE id = (SELECT id FROM jobs
                            WHERE (status = 'QUEUED' AND run_after <= now())
                               OR (status = 'RUNNING' AND locked_until < now())
                            ORDER BY run_after, id LIMIT 1 FOR UPDATE SKIP LOCKED)
                RETURNING id, case_id, type, attempts""").query(Job.class).optional();
    }

    /** Extends the lease. False when this worker no longer holds the job. */
    boolean renew(Job job) {
        return jdbc.sql("""
                UPDATE jobs SET locked_until = now() + interval '5 minutes'
                WHERE id = ? AND status = 'RUNNING' AND attempts = ?""").params(job.id(), job.attempts()).update() == 1;
    }

    /** False when this worker no longer holds the job. Locks the case first, as every other writer does. */
    boolean finish(Job job, String status, String error) {
        jdbc.sql("SELECT id FROM cases WHERE id = ? FOR UPDATE").param(job.caseId()).query(UUID.class).optional();
        return jdbc.sql("""
                UPDATE jobs SET status = :status, last_error = :error, locked_until = NULL
                WHERE id = :id AND status = 'RUNNING' AND attempts = :attempts""")
                .param("status", status).param("error", error).param("id", job.id()).param("attempts", job.attempts())
                .update() == 1;
    }

    void retry(Job job, String error, int delaySeconds) {
        jdbc.sql("""
                UPDATE jobs SET status = 'QUEUED', last_error = :error, locked_until = NULL,
                                run_after = now() + make_interval(secs => :delay)
                WHERE id = :id AND status = 'RUNNING' AND attempts = :attempts""")
                .param("error", error).param("delay", delaySeconds).param("id", job.id()).param("attempts", job.attempts())
                .update();
    }
}
