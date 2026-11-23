package com.embeddedt.mcdevmcp.modindex;

/** An expected failure whose message is meant for the model, so it is reported without a stack trace. */
final class ModIndexException extends RuntimeException {
    ModIndexException(String message) {
        super(message);
    }
}
