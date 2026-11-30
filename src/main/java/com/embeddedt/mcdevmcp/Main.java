package com.embeddedt.mcdevmcp;

import com.embeddedt.mcdevmcp.external.GetMinecraftSourcesTool;
import com.embeddedt.mcdevmcp.jsonrpc.JsonRpcServer;
import com.embeddedt.mcdevmcp.jsonrpc.ToolDefinition;
import com.embeddedt.mcdevmcp.mappings.SearchMappingsTool;
import com.embeddedt.mcdevmcp.modindex.ModIndexTools;
import com.embeddedt.mcdevmcp.moddex.GetModFilesTool;
import com.embeddedt.mcdevmcp.moddex.GetModProjectInfoTool;
import com.embeddedt.mcdevmcp.moddex.SearchModsTool;
import com.embeddedt.mcdevmcp.mojira.GetMojiraIssueTool;
import com.embeddedt.mcdevmcp.mojira.SearchMojiraTool;
import com.embeddedt.mcdevmcp.primers.ReadPrimerTool;
import com.embeddedt.mcdevmcp.primers.SearchPrimersTool;

import java.nio.charset.StandardCharsets;
import java.util.List;

public class Main {
    private static List<ToolDefinition> buildTools() {
        return List.of(
                GetMinecraftSourcesTool.tool(),
                SearchMappingsTool.tool(),
                SearchMojiraTool.tool(),
                GetMojiraIssueTool.tool(),
                SearchPrimersTool.tool(),
                ReadPrimerTool.tool(),
                ModIndexTools.queryTool(),
                ModIndexTools.schemaTool(),
                SearchModsTool.tool(),
                GetModProjectInfoTool.tool(),
                GetModFilesTool.tool()
        );
    }

    public static void main(String[] args) throws Exception {
        String instructions;
        try (var stream = Main.class.getResourceAsStream("/system-instructions.md")) {
            if (stream == null) {
                throw new IllegalStateException("System instructions missing from resources");
            }
            instructions = new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        }

        System.err.println("Initialized");
        new JsonRpcServer(buildTools(), instructions, "mcdev-mcp", Constants.VERSION).run();
    }
}
