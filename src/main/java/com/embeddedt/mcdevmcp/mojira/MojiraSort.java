package com.embeddedt.mcdevmcp.mojira;

public enum MojiraSort {
    CREATED("Created"),
    UPDATED("Updated"),
    RESOLVED("Resolved"),
    PRIORITY("Priority"),
    VOTES("Votes"),
    COMMENTS("Comments"),
    DUPLICATES("Duplicates");

    private final String queryValue;

    MojiraSort(String queryValue) {
        this.queryValue = queryValue;
    }

    public String queryValue() {
        return queryValue;
    }
}
