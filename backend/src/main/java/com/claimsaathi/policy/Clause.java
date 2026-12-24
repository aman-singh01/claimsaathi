package com.claimsaathi.policy;

/** A piece of the policy in its own words. section is null and heading empty when the policy shows none. */
public record Clause(int page, String section, String heading, String text) {
}
