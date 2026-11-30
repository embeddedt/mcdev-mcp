package com.embeddedt.mcdevmcp.moddex;

import org.jsoup.Jsoup;
import org.jsoup.nodes.Element;
import org.jsoup.nodes.Node;
import org.jsoup.nodes.TextNode;

/** Converts the sanitized description HTML ModDex serves into Markdown. Images are dropped. */
final class HtmlToMarkdown {
    private HtmlToMarkdown() {}

    static String convert(String html, String baseUri) {
        StringBuilder sb = new StringBuilder();
        children(Jsoup.parse(html, baseUri).body(), sb, 0);
        return sb.toString()
                .replaceAll("[ \\t\\u00A0]+\\n", "\n")
                .replaceAll("\\n{3,}", "\n\n")
                .strip();
    }

    private static void children(Element element, StringBuilder sb, int listDepth) {
        for (Node child : element.childNodes()) {
            node(child, sb, listDepth);
        }
    }

    private static String inline(Element element, int listDepth) {
        StringBuilder sb = new StringBuilder();
        children(element, sb, listDepth);
        return sb.toString().strip();
    }

    private static void node(Node node, StringBuilder sb, int listDepth) {
        if (node instanceof TextNode text) {
            String s = text.text();
            if (sb.isEmpty() || sb.charAt(sb.length() - 1) == '\n') s = s.stripLeading();
            sb.append(s);
            return;
        }
        if (!(node instanceof Element el)) return;

        switch (el.normalName()) {
            case "img", "script", "style" -> {}
            case "br" -> sb.append('\n');
            case "h1", "h2", "h3", "h4", "h5", "h6" -> {
                String text = inline(el, listDepth);
                if (!text.isEmpty()) {
                    block(sb).append("#".repeat(el.normalName().charAt(1) - '0')).append(' ').append(text);
                    block(sb);
                }
            }
            case "p", "div", "section", "article", "center" -> {
                if (listDepth > 0) {
                    children(el, sb, listDepth);
                } else {
                    block(sb);
                    children(el, sb, listDepth);
                    block(sb);
                }
            }
            case "hr" -> block(sb);
            case "ul", "ol" -> {
                if (listDepth == 0) block(sb);
                int index = 1;
                for (Element item : el.children()) {
                    if (!item.normalName().equals("li")) continue;
                    String marker = el.normalName().equals("ol") ? (index++) + ". " : "- ";
                    line(sb).append("  ".repeat(listDepth)).append(marker);
                    children(item, sb, listDepth + 1);
                }
                if (listDepth == 0) block(sb);
                else line(sb);
            }
            case "li" -> {
                line(sb).append("  ".repeat(Math.max(0, listDepth - 1))).append("- ");
                children(el, sb, listDepth);
            }
            case "pre" -> block(sb).append("```\n").append(el.wholeText().strip()).append("\n```").append("\n\n");
            case "code" -> wrap(sb, "`", el.text());
            case "strong", "b" -> wrap(sb, "**", inline(el, listDepth));
            case "em", "i" -> wrap(sb, "*", inline(el, listDepth));
            case "a" -> {
                String text = inline(el, listDepth);
                String href = el.absUrl("href");
                if (text.isEmpty()) return;
                if (href.isEmpty() || href.startsWith("#")) sb.append(text);
                else sb.append('[').append(text).append("](").append(href).append(')');
            }
            case "blockquote" -> {
                String text = inline(el, listDepth);
                if (!text.isEmpty()) {
                    block(sb).append("> ").append(text.replace("\n", "\n> "));
                    block(sb);
                }
            }
            case "tr" -> {
                line(sb);
                sb.append(String.join(" | ", el.children().stream().map(cell -> inline(cell, listDepth)).toList()));
                line(sb);
            }
            default -> children(el, sb, listDepth);
        }
    }

    private static void wrap(StringBuilder sb, String marker, String text) {
        if (!text.isBlank()) sb.append(marker).append(text.strip()).append(marker);
    }

    private static StringBuilder line(StringBuilder sb) {
        if (!sb.isEmpty() && sb.charAt(sb.length() - 1) != '\n') sb.append('\n');
        return sb;
    }

    private static StringBuilder block(StringBuilder sb) {
        if (sb.isEmpty()) return sb;
        line(sb);
        if (sb.length() < 2 || sb.charAt(sb.length() - 2) != '\n') sb.append('\n');
        return sb;
    }
}
