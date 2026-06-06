## Finding Minecraft source code

**Before calling `get_minecraft_source_path`, determine the project's actual MC version and loader** — never guess.
Read `gradle.properties` and/or `build.gradle` / `build.gradle.kts` first. Key signals:

- `minecraft_version` / `mc_version` / `minecraftVersion` → the MC version to pass to the tool.
- Presence of `net.minecraftforge` / `forge` (without `neo`) → Forge.
- Presence of `net.neoforged` / `neoforge` → NeoForge (only relevant on 1.20.2+).
- Presence of `fabric-loom` or `fabricmc` → Fabric.

Mods may have many subprojects targeting different Minecraft versions or loaders. Be sure to use the contextually
relevant one for the user's query.

Once you know the loader and MC version, call `get_minecraft_source_path` with those values. This tool handles
deobfuscation, decompilation, and patching and returns a folder you can search and read directly. It is especially
important for code in the `net.minecraft`, `net.minecraftforge`, and `net.neoforged` packages.

**Before writing any code that touches Minecraft classes, methods, fields, events, or registries: verify the exact
signatures against real source code first.** API surfaces change between MC versions and training data is
unreliable — always read the source, never assume.

## Minecraft versioning, mappings and obfuscation

Starting in 2026, Minecraft uses calendar-based versioning: **`YY.release`** on Java Edition, with a patch
suffix when non-zero (e.g. `26.1`, hotfix `26.1.1`). Snapshots follow `YY.release-snapshot-N` (e.g. `26.1-snapshot-1`).
The last Java release under the old `1.x` scheme is `1.21.11`.

**Versions 26.1+ ship unobfuscated — skip mapping lookups entirely for those.**

### Modloader version formats

Use these to extract the target MC version from a modloader version string found in build files.

#### Forge

Pre-1.13: `MAJOR.MINOR.PATCH.BUILD` (e.g. `14.23.5.2860`, the last Forge version for 1.12). Before 1.13, MAJOR was typically bumped with each Minecraft minor release.

1.13+: `MAJOR.MINOR.PATCH` (e.g. `47.3.0`). After 1.13, MAJOR is typically bumped with each Minecraft minor or patch release.

Common and popular majors:

- `10` -> 1.7.10
- `14` -> 1.12.2
- `36` -> 1.16.5
- `40` -> 1.18.2
- `43` -> 1.19.2
- `47` -> 1.20.1

Some modding toolchains expect the Forge version to be prefixed with the MC version followed by a dash (e.g. `1.20.1-47.3.0`).

Forge 1.20.1 was the last popular Forge version. Most mods moved to NeoForge starting in 1.20.2.

#### NeoForge

NeoForge drops the `1.` prefix from the MC version if present and then appends the build number.

Pre-26.1: `MC_MINOR.MC_PATCH.BUILD` (e.g. `21.1.86` → MC `1.21.1`)

26.1+: `MC_YEAR.MC_RELEASE.MC_PATCH.BUILD` (e.g. `26.1.2.73` -> MC `26.1.2`)

NeoForge only exists from MC 1.20.2 onward. Never use the obsolete NeoForge 1.20.1 build - it is an abandoned
Forge fork and is missing nearly all technical improvements.

### Obfuscation layers (pre-26.1)

| Layer            | Who uses it                                                            | Scope                                                                             |
|------------------|------------------------------------------------------------------------|-----------------------------------------------------------------------------------|
| **Mojmap**       | Official Mojang maps; the reference layer everyone writes code against | Classes, fields, methods                                                          |
| **MCP**/**Yarn** | Alternate community-maintained mappings                                | Classes, fields, methods                                                          |
| **SRG**          | Forge intermediary; stable across Minecraft patches                    | Fields and methods only (classes use Mojmap names, NOT the internal C_ srg names) |
| **Intermediary** | Fabric intermediary; stable across patches                             | Classes, fields, methods                                                          |

Modloaders always use an intermediary and layer human-readable mappings (Mojang, MCP, or Yarn) on top.

### Runtime (production) names by loader

- **NeoForge**: Mojmap everywhere.
- **Forge ≤ 1.20.1**: Mojmap class names, **SRG** field/method names.
- **Fabric**: Intermediary names for everything.

### Dev-environment names

NeoForge and Forge projects typically use Mojmap in dev. Fabric projects typically use Yarn or Mojmap.

### Access transformers / wideners

- **Forge/NeoForge AT files**: use **production** names (SRG fields/methods for old Forge; Mojmap for NeoForge), unless the project documents a different convention. Classnames are left human-readable (Mojmap for 1.17 and newer, MCP for 1.16 and older).
- **Fabric access wideners**: use whatever mappings the project is written against.

These are general guidelines and may not apply in projects with bespoke tooling.
