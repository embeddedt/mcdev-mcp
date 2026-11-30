package com.embeddedt.mcdevmcp.moddex;

/** A ModDex failure whose message is meant to be shown to the model as-is. */
public class ModDexException extends RuntimeException {
    public ModDexException(String message) {
        super(message);
    }
}
