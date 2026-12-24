package com.claimsaathi.jobs;

import com.claimsaathi.IntegrationTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.List;
import java.util.Optional;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class JobWorkerTest extends IntegrationTest {
    @Autowired JobQueue queue;
    private String me;
    private String url;

    @BeforeEach
    void queuedCase() throws Exception {
        jdbc.sql("DELETE FROM cases").update();
        me = signUp();
        url = uploadedCase(me);
        as(me, post(url + "/process")).andExpect(status().isAccepted());
    }

    private void expireLease() {
        jdbc.sql("UPDATE jobs SET locked_until = now() - interval '1 second' WHERE status = 'RUNNING'").update();
    }

    private String jobStatus() {
        return jdbc.sql("SELECT status FROM jobs").query(String.class).single();
    }

    private void expectCase(String expected) throws Exception {
        as(me, get(url)).andExpect(jsonPath("$.summary.status").value(expected));
    }

    @Test
    void anotherWorkerFinishesTheJobOfOneThatDied() throws Exception {
        JobQueue.Job abandoned = queue.claim().orElseThrow();
        assertThat(worker.runOne()).as("lease still held").isFalse();
        expireLease();
        assertThat(worker.runOne()).isTrue();
        expectCase("NEEDS_REVIEW");

        worker.run(abandoned);
        assertThat(jdbc.sql("SELECT count(*) FROM case_events WHERE status = 'NEEDS_REVIEW'").query(Integer.class).single())
                .as("the late worker must not save again").isEqualTo(1);
        assertThat(jobStatus()).isEqualTo("DONE");
    }

    @Test
    void onlyTheCurrentHolderCanRenewItsLease() {
        JobQueue.Job first = queue.claim().orElseThrow();
        expireLease();
        assertThat(queue.renew(first)).isTrue();
        assertThat(queue.claim()).as("renewed in time").isEmpty();
        expireLease();
        JobQueue.Job second = queue.claim().orElseThrow();
        assertThat(queue.renew(first)).isFalse();
        assertThat(queue.renew(second)).isTrue();
    }

    @Test
    void givesUpWhenTheWorkerDiesEveryTime() throws Exception {
        for (int i = 0; i < JobWorker.MAX_ATTEMPTS; i++) {
            assertThat(queue.claim()).isPresent();
            expireLease();
        }
        assertThat(worker.runOne()).isTrue();
        assertThat(jobStatus()).isEqualTo("DEAD");
        expectCase("FAILED");
        as(me, post(url + "/process")).andExpect(status().isAccepted());
        assertThat(worker.runOne()).isTrue();
        expectCase("NEEDS_REVIEW");
    }

    @Test
    void retriesATemporaryErrorLaterAndThenFails() throws Exception {
        jdbc.sql("UPDATE documents SET storage_key = '00000000-0000-0000-0000-000000000000' WHERE type = 'BILL'").update();
        for (int attempt = 1; attempt <= JobWorker.MAX_ATTEMPTS; attempt++) {
            assertThat(worker.runOne()).isTrue();
            if (attempt < JobWorker.MAX_ATTEMPTS) {
                assertThat(jobStatus()).isEqualTo("QUEUED");
                expectCase("PROCESSING");
                assertThat(worker.runOne()).as("waits before retrying").isFalse();
                jdbc.sql("UPDATE jobs SET run_after = now()").update();
            }
        }
        assertThat(jobStatus()).isEqualTo("DEAD");
        expectCase("FAILED");
    }

    @Test
    void onlyOneOfManyWorkersGetsAJob() throws Exception {
        try (var pool = Executors.newFixedThreadPool(6)) {
            Callable<Optional<JobQueue.Job>> claim = queue::claim;
            long claimed = 0;
            for (var result : pool.invokeAll(List.of(claim, claim, claim, claim, claim, claim))) {
                claimed += result.get().isPresent() ? 1 : 0;
            }
            assertThat(claimed).isEqualTo(1);
        }
    }

    @Test
    void deletingACaseWhileItRunsDropsTheResult() throws Exception {
        JobQueue.Job job = queue.claim().orElseThrow();
        jdbc.sql("DELETE FROM cases").update();
        worker.run(job);
        assertThat(jdbc.sql("SELECT count(*) FROM jobs").query(Integer.class).single()).isZero();
    }
}
