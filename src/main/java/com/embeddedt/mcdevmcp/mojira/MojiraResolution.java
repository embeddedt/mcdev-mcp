package com.embeddedt.mcdevmcp.mojira;

public enum MojiraResolution {
    AWAITING_RESPONSE("Awaiting Response"),
    CANNOT_REPRODUCE("Cannot Reproduce"),
    DONE("Done"),
    DUPLICATE("Duplicate"),
    FIXED("Fixed"),
    INCOMPLETE("Incomplete"),
    INVALID("Invalid"),
    UNRESOLVED("Unresolved"),
    WONT_FIX("Won't Fix"),
    WORKS_AS_INTENDED("Works As Intended");

    private final String queryValue;

    MojiraResolution(String queryValue) {
        this.queryValue = queryValue;
    }

    public String queryValue() {
        return queryValue;
    }
}
