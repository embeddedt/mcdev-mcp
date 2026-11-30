# mcdev-mcp

A purpose-built Model Context Protocol (MCP) server for Minecraft mod development.

## Frequently Asked Questions

See [FAQ.md](FAQ.md).

## Setup

1. Build the JAR: `./gradlew shadowJar`, produces `build/libs/mcdev-mcp.jar` as output
2. Add it as a local MCP server to your favorite agentic harness using a command like
   `java -Xms16M -Xmx512M -jar <path-to-jar>`.
3. If your harness has a permissions system, whitelist reading from `/tmp/mcdev-mcp` folder and all tools from mcdev-mcp to
   avoid nuisance permission prompts. For Claude Code, this can be done with a block like the following in `~/.claude/settings.json`:
   ```json
   "permissions": {
     "allow": [
       "Read(//tmp/mcdev-mcp/**)",
       "mcp__mcdev-mcp"
     ]
   }
   ```

4. Optionally, set `WAIFU_AUTH` to raise the rate limit of the mod index tools (`query_mod_index`), which use
   NeoForged's [WhatAmIForgingUp](https://waifu.neoforged.net) index. Anonymous access allows about one request per
   minute. Either sign in on the site and set it to `Discord <token>`, where `<token>` is the value of its
   `discord-token` cookie (these expire after about a week), or set it to an API token issued by the WAIFU
   maintainers.

## System requirements

The MCP server assumes that `java` is available on the PATH and can be used to run other subprocesses like the decompiler.

## Credits

`mcdev-mcp` uses code from or otherwise directly depends on several other projects:

- [NeoFormRuntime](https://github.com/neoforged/NeoFormRuntime/) for obtaining source code of modern Minecraft versions (>=1.17)
- [ZSON](https://github.com/Nolij/ZSON) for JSON parsing and serialization
- [WhatAmIForgingUp](https://github.com/neoforged/WhatAmIForgingUp) for the mod index and its GraphQL schema (MIT)
- [graphql-java](https://github.com/graphql-java/graphql-java) for parsing and validating mod index queries
- [ModDex](https://moddex.gg) for mod search and project details (`search_mods`, `get_mod_project_info`, `get_mod_files`), through its [public API](https://moddex.gg/api/docs)

## License

`mcdev-mcp` is distributed under the OSL-3.0 license.