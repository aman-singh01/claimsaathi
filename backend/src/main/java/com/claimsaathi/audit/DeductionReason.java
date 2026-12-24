package com.claimsaathi.audit;

public enum DeductionReason {
    /** Room charge above the policy's daily cap. */
    ROOM_RENT_LIMIT,
    /** Other charges scaled down because the room was above the cap. */
    PROPORTIONATE,
    /** Any other reason the insurer gave. */
    OTHER,
    /** The insurer gave no reason. */
    NOT_STATED
}
