package com.claimsaathi.cases;

public enum DocumentType {
    BILL("hospital bill"), POLICY("insurance policy"), DECISION("claim decision");

    private final String label;

    DocumentType(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }
}
