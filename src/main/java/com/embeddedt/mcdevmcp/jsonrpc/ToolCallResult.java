package com.embeddedt.mcdevmcp.jsonrpc;

import com.embeddedt.mcdevmcp.utils.TextSanitizer;
import org.jetbrains.annotations.NotNull;

import java.util.List;

public record ToolCallResult(List<ContentItem> content, boolean isError) {
    public record ContentItem(String type, String text) {}

    public static ToolCallResult text(String text) {
        return new ToolCallResult(List.of(new ContentItem("text", TextSanitizer.stripAnsiAndControlChars(text))), false);
    }

    public static ToolCallResult error(String text) {
        return new ToolCallResult(List.of(new ContentItem("text", TextSanitizer.stripAnsiAndControlChars(text))), true);
    }

    @NotNull
    @Override
    public String toString() {
        StringBuilder sb = new StringBuilder();
        if (content.size() == 1) {
            sb.append(content.get(0).text);
        } else {
            for (var item : content) {
                sb.append(" - ").append(item.text).append('\n');
            }
        }
        return sb.toString();
    }
}
