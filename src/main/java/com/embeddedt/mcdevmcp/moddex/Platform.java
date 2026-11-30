package com.embeddedt.mcdevmcp.moddex;

import java.util.Locale;

public enum Platform {
    CURSEFORGE, MODRINTH;

    @Override
    public String toString() {
        return name().toLowerCase(Locale.ROOT);
    }
}
