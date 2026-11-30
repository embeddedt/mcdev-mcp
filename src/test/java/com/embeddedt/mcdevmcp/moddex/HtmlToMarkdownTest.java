package com.embeddedt.mcdevmcp.moddex;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class HtmlToMarkdownTest {
    private static String convert(String html) {
        return HtmlToMarkdown.convert(html, "https://www.curseforge.com");
    }

    @Test
    void headingsParagraphsAndInlineFormatting() {
        assertEquals("""
                ## Features

                A **fast** mod with *optional* `config`.

                Second line
                after a break.""", convert("""
                <h2>Features</h2>
                <p>A <strong>fast</strong> mod with <em>optional</em> <code>config</code>.</p>
                <p>Second line<br>after a break.</p>"""));
    }

    @Test
    void links() {
        assertEquals("See [the wiki](https://example.com/wiki) or [Chunks](https://www.curseforge.com/minecraft/mc-mods/ftb-chunks).",
                convert("<p>See <a href=\"https://example.com/wiki\">the wiki</a> or "
                        + "<a href=\"/minecraft/mc-mods/ftb-chunks\">Chunks</a>.</p>"));
    }

    @Test
    void imagesAndImageOnlyLinksAreDropped() {
        assertEquals("Text", convert("<p><a href=\"https://example.com\"><img src=\"badge.png\"></a>Text</p>"));
    }

    @Test
    void nestedLists() {
        assertEquals("""
                Intro

                - One
                - Two
                  1. Two A
                  2. Two B
                - Three

                Outro""", convert("""
                <p>Intro</p>
                <ul><li>One</li><li><p>Two</p><ol><li>Two A</li><li>Two B</li></ol></li><li>Three</li></ul>
                <p>Outro</p>"""));
    }

    @Test
    void codeBlocksKeepTheirText() {
        assertEquals("""
                Add:

                ```
                implementation "a:b:1.0"
                  indented
                ```""", convert("<p>Add:</p><pre><code>implementation \"a:b:1.0\"\n  indented\n</code></pre>"));
    }
}
