package com.embeddedt.mcdevmcp.moddex;

import java.util.Locale;

public enum ProjectType {
    MOD, MODPACK;

    @Override
    public String toString() {
        return name().toLowerCase(Locale.ROOT);
    }
}
