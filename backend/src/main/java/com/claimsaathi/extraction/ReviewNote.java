package com.claimsaathi.extraction;

/** Something the user should check. field is a path into the claim, such as items/item-3. */
public record ReviewNote(String field, String message) {
}
