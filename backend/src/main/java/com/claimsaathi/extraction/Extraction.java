package com.claimsaathi.extraction;

import com.claimsaathi.audit.AuditContext;

import java.util.List;

/** claim is null when too little could be read to fill in a form. */
public record Extraction(AuditContext claim, List<ReviewNote> notes) {
}
