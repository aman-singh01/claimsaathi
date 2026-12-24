package com.claimsaathi.jobs;

import java.util.UUID;

/** Work done in the background for one case. May run more than once, so prepare must not change results. */
public interface JobHandler {
    JobType type();

    /**
     * Does the slow work outside any transaction and returns the step that saves it. That step runs
     * in the same transaction that marks the job done, so results are saved exactly once.
     *
     * @throws JobRejectedException when retrying cannot help
     */
    Runnable prepare(UUID caseId) throws Exception;

    /** Called in a transaction once the job is given up. The reason is safe to show to the user. */
    void failed(UUID caseId, String reason);
}
