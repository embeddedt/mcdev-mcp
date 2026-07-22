package com.embeddedt.mcdevmcp.mojira;

import dev.nolij.zson.Zson;
import dev.nolij.zson.ZsonValue;

import java.util.Map;

import static com.embeddedt.mcdevmcp.utils.ZsonValues.mapList;
import static com.embeddedt.mcdevmcp.utils.ZsonValues.str;

/**
 * Extracts plain text from Atlassian Document Format (ADF), the rich-text JSON used by Jira
 * (and thus bugs.mojang.com) for issue descriptions and environment fields. Mirrors mojira.dev's
 * own extractPlainTextFromADFNode in model/adf.go.
 */
public final class AdfText {
    private AdfText() {}

    public static String extractPlainText(String adfJson) {
        if (adfJson == null || adfJson.isBlank()) {
            return "";
        }
        try {
            Map<String, ZsonValue> root = Zson.parseString(adfJson);
            return extractNode(root).strip();
        } catch (Exception e) {
            // Not valid ADF (or not JSON at all) - fall back to the raw text.
            return adfJson;
        }
    }

    private static String extractNode(Map<String, ZsonValue> node) {
        String type = str(node, "type");
        if (type == null) {
            return extractChildren(node);
        }
        return switch (type) {
            case "text" -> {
                String text = str(node, "text");
                yield text != null ? text : "";
            }
            case "hardBreak" -> "\n";
            case "heading", "paragraph" -> extractChildren(node) + "\n";
            default -> extractChildren(node);
        };
    }

    private static String extractChildren(Map<String, ZsonValue> node) {
        StringBuilder sb = new StringBuilder();
        for (Map<String, ZsonValue> child : mapList(node, "content")) {
            sb.append(extractNode(child));
        }
        return sb.toString();
    }
}
