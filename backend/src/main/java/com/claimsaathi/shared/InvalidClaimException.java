package com.claimsaathi.shared;

/** The submitted claim data is malformed or contradicts itself. The message is safe to show to the user. */
public class InvalidClaimException extends RuntimeException {
    public InvalidClaimException(String message) {
        super(message);
    }
}
