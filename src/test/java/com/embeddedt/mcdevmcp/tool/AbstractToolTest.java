package com.embeddedt.mcdevmcp.tool;

import com.embeddedt.mcdevmcp.jsonrpc.ToolCallResult;
import com.embeddedt.mcdevmcp.jsonrpc.ToolDefinition;
import org.junit.jupiter.api.Assertions;

import java.util.Map;

public abstract class AbstractToolTest<T> {
    protected abstract ToolDefinition<T> getToolDefinition();

    protected void assertValid(ToolCallResult result) {
        Assertions.assertFalse(result.isError(), result::toString);
    }

    protected final ToolCallResult execute(T params) {
        var def = getToolDefinition();
        var result = def.execute(params).join();
        assertValid(result);
        return result;
    }

    protected final ToolCallResult execute(Map<String, ?> params) {
        var def = getToolDefinition();
        var result = def.execute(params).join();
        assertValid(result);
        return result;
    }
}
