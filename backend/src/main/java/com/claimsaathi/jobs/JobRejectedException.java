package com.claimsaathi.jobs;

/** The input is at fault, so the job must not be retried. The message is shown to the user. */
public class JobRejectedException extends RuntimeException {
    public JobRejectedException(String message) {
        super(message);
    }
}
