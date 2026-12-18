# Engines

An engine is the adapter built with one Forge, packed so an app can download it and run it with a
Java runtime of its own: no git, Maven or Forge checkout on the player's computer. The Engine
workflow (`.github/workflows/engine.yml`) builds one for each push to `main`, with the pinned Forge
(`forge-version.json`), and publishes it as a release of this repository. Run by hand, it builds one
for another Forge: a fork's branch, tag or commit. `scripts/package-engine.mjs` does the work, and
runs the same on any computer.

## Releases

Each engine is a release tagged `engine-<adapter commit, 12>-forge-<Forge version>`, with three files:

| File | What it is |
| --- | --- |
| `<name>.tar.gz` | The engine. About 220 MB packed and 530 MB unpacked. |
| `<name>.tar.gz.sha256` | The archive's SHA-256. |
| `<name>.json` | The engine's `engine.json`, with the archive's `file`, `size` and `sha256`. |

The release notes hold the same JSON in a fenced block, so one call to GitHub's releases API lists
every engine with what it is. `<name>` is `card-forge-adapter-<adapter version>-forge-<Forge version>`.

## What's inside

```
engine.json      what the engine is
host/            forge-adapter.jar and lib/, every jar it needs, Forge's included
res/             Forge's res folder
LICENSE          the adapter's licence (GPL-3.0-or-later)
FORGE-LICENSE    Forge's (GPL-3.0)
```

`engine.json`:

```json
{
  "name": "card-forge-adapter-0.1.0-forge-2.0.17-7a259519f49f",
  "adapter": { "version": "0.1.0-SNAPSHOT", "commit": "…", "protocol": 20 },
  "forge": { "repository": "https://github.com/drowsyprof/forge.git", "branch": "…", "commit": "…", "version": "2.0.17-7a259519f49f" },
  "java": 17,
  "classpath": ["host/forge-adapter.jar", "host/lib/*"],
  "mainClass": "forgeadapter.web.WebHost",
  "adventureMainClass": "forgeadapter.adventure.AdventureMain",
  "jvmArgs": ["--enable-native-access=ALL-UNNAMED", "--add-opens", "java.base/java.util=ALL-UNNAMED", "…"],
  "res": "res",
  "builtAt": "2026-12-17T18:00:00.000Z"
}
```

| Field | What it is |
| --- | --- |
| `adapter.protocol` | The adapter protocol's version ([`adapter-protocol.md`](adapter-protocol.md)). An app takes only an engine whose protocol it speaks. |
| `adapter.commit` | This repository's commit the engine was built from: its source. |
| `forge` | The Forge it holds: repository, branch, commit and the version its modules were built as. Its source is that commit. |
| `java` | The oldest Java it runs on. |
| `classpath` | The class path, relative to the engine's folder, in this order: the adapter's jar carries Adventure's patched Forge classes, which must come before Forge's own. |
| `mainClass`, `adventureMainClass` | The adapter, and Adventure with the adapter inside it. |
| `jvmArgs` | The flags Forge needs on Java 17 and newer: native access for LWJGL, and `java.base` opened to the XStream that reads and writes quests. |

## Running one

Unpack the archive into a folder of its own and start the adapter from it:

```bash
cd <engine>
FORGE_ADAPTER_FORGE_INSTALL="$PWD" PORT=7171 java <jvmArgs> -cp "host/forge-adapter.jar:host/lib/*" forgeadapter.web.WebHost
```

On Windows the class path separator is `;`. `FORGE_ADAPTER_FORGE_INSTALL` names the folder that holds
`res/`; the adapter uses it as it is. An app that adds cards or editions of its own makes its own
install folder (links to the engine's `res/`, with its own files added) and names that instead
([README](../README.md#forges-folders)). Adventure starts the same way with `adventureMainClass`, run
from the install folder, since Forge's launcher looks for `res/` in the working folder.

The adapter's settings are in the protocol's [Settings](adapter-protocol.md#settings).
