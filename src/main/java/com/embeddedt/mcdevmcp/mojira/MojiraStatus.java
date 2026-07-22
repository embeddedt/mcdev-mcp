package com.embeddedt.mcdevmcp.mojira;

public enum MojiraStatus {
    OPEN("Open"),
    REOPENED("Reopened"),
    POSTPONED("Postponed"),
    IN_PROGRESS("In Progress"),
    RESOLVED("Resolved"),
    CLOSED("Closed");

    private final String queryValue;

    MojiraStatus(String queryValue) {
        this.queryValue = queryValue;
    }

    public String queryValue() {
        return queryValue;
    }
}
