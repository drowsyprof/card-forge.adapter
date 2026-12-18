# Forge adapter

A Java program that runs [Forge](https://github.com/Card-Forge/forge), the open-source Magic: The Gathering rules engine, without Forge's own windows, so that a JavaScript app can use it. The app connects over a WebSocket, starts games, and plays seats by answering the questions Forge asks. Forge's AI plays the other seats. The app draws its own screens.

It is licensed GPL-3.0-or-later, because it links Forge, which is GPL.

## How an app uses it

1. Start the adapter (below). It listens on `127.0.0.1`, port 7171 by default.
2. Connect a WebSocket to `ws://localhost:7171/ws` and send `hello`.
3. Send `start` with the seats and decks. The adapter starts a Forge game.
4. For each seat the app plays, the adapter sends the game `state`, the current `prompt` (pass priority, declare attackers...) and each question Forge asks (`ask`: choose targets, order triggers...). The app sends back actions and answers.

Card images come from `GET /img?key=...`. Every message and route is in [`docs/adapter-protocol.md`](docs/adapter-protocol.md).

A JavaScript and TypeScript app doesn't need to handle these messages: [`js/`](js/README.md) is a library that does, with functions and events for games, seats, questions, cards, decks and settings.

Besides single games, the adapter offers Forge's own modes: Quest, Planar Conquest, gauntlets, puzzles, Sealed and booster drafts, and Adventure.

## Running it

You need a Java 17 or newer JDK, Maven and Node. On macOS: `brew install openjdk@17 maven`.

```bash
npm start
```

The first run downloads and builds Forge, which takes about a minute and a half. Then it starts the adapter on port 7171 (`PORT` changes it). It refuses to start if the port is taken. `FORGE_JAVA_HOME` picks the JDK.

```bash
npm test
```

Runs the tests of the scripts and the Java unit tests. The Java tests compile against Forge, so Forge must be built first; `npm start` does that, and so does `npm run build-forge`.

An app that starts the adapter itself imports `scripts/launch.mjs`, which checks the tools, builds Forge if needed and gives the command to run.

## What is in this folder

| Path | What it is |
| --- | --- |
| [`src/`](src/README.md) | The Java code and its tests. |
| [`scripts/`](scripts/README.md) | Node scripts that build Forge and start the adapter. |
| [`docs/`](docs/README.md) | The protocol, and notes on a few larger features. |
| [`js/`](js/README.md) | The JavaScript and TypeScript library apps use to talk to the adapter (MIT). |
| `forge-version.json` | The Forge commit the adapter is built against. `pom.xml` names the same version. |
| `pom.xml` | The Maven build. |
| `vendor/` | Not in git. Forge's source and builds, made by the scripts. |
| `target/` | Not in git. Maven's output. |

## Which Forge it uses

`forge-version.json` pins one Forge commit. `scripts/build-forge.mjs` checks that commit out into `vendor/forge/` and installs Forge's modules into the local Maven repository (`~/.m2`). To move to another commit, change `forge-version.json` and `forge.version` in `pom.xml` together, then run `npm run build-forge`.

The pin can point at Forge's own repository or at a fork. Use a fork only when the adapter needs an engine change Forge hasn't taken yet, and go back to Forge's repository once it has.

The adapter can also run on a build of another fork, built with `scripts/build-fork.mjs`. See [`docs/forge-forks.md`](docs/forge-forks.md).

Where the adapter reads one of Forge's private fields, or depends on how a Forge class behaves inside, the class comment says so and names the Forge version. Check those when moving the pin.

## Engines

An app that ships the adapter, or lets its players choose a Forge, builds an engine: the adapter compiled against one Forge, with every jar it needs and Forge's `res/`, in one folder that a Java runtime runs with nothing else installed. `npm run build-engine -- --repo <owner/name> --ref <branch, tag or commit>` builds one from any public fork on GitHub, downloading it without git; Maven and a JDK do the rest. See [`docs/engines.md`](docs/engines.md).

## Forge's folders

The adapter uses Forge's own data and cache folders, the same ones a Forge install on the computer uses (`~/Library/Application Support/Forge` and `~/Library/Caches/Forge` on macOS). Preferences, decks, quest and Adventure saves, custom cards and downloaded card images are shared with any Forge install. Don't play the same Adventure save in two programs at once.

Forge reads its game files (cards, editions, block data) from its `res/` folder. The adapter gives Forge a copy of `res/` made of links to Forge's files, built per process under the adapter's cache folder (`~/Library/Caches/Forge Adapter/` on macOS, `%LOCALAPPDATA%\Forge Adapter\Cache` on Windows, `~/.cache/forge-adapter` on Linux). An app that adds its own cards, editions or block data builds its own `res/` (links to Forge's files, with its own added) and sets `FORGE_ADAPTER_FORGE_INSTALL`; the adapter uses that folder as it is. The settings are listed in the protocol's [Settings](docs/adapter-protocol.md#settings).

Forge's `res/` is about 470 MB, most of it Adventure's worlds, the card scripts and translations. An app that ships the adapter ships all of it.

## Card images

`/img` serves pictures from Forge's image cache. A picture that isn't there yet is downloaded by Forge's own image fetcher, from Scryfall, following Forge's preferences. On its first start the adapter downloads Scryfall's card index once (about 75 MB), as Forge offers on its first run, so pictures come from Scryfall's image server instead of its rate-limited API.

## Adventure

Forge's Adventure mode needs a window and OpenGL, so it runs in a process of its own: `npm run adventure`, on port 7181. That process holds Forge's Adventure app and a second adapter. When a fight starts, the duel goes to the connected app as a normal game; when it ends, the result goes back to Adventure. With `FORGE_ADAPTER_ADVENTURE_SCREEN=client`, Adventure's window stays hidden and its screen is streamed to the app, which sends back mouse and keyboard input.

`scripts/adventure.mjs` builds this from Forge's source and patches two of Forge's classes (`DuelScene` and `GameLauncher`) with exact text replacements. If Forge changes those lines, the script stops and names them.

## Tools

These run from this folder with Maven, after Forge is built:

| Command | What it does |
| --- | --- |
| `mvn -q exec:java` | Plays one game between two of Forge's AIs and prints the result. |
| `mvn -q exec:java -Dexec.mainClass=forgeadapter.FindCard -Dexec.args="'Card Name'"` | Says whether Forge knows each card. Arguments ending in `.dck` are read as deck files. |
| `mvn -q exec:java -Dexec.mainClass=forgeadapter.OpenBoosters -Dexec.args="[--block text] [booster name]..."` | Opens the named special boosters and prints their cards; `--block` lists the blocks whose name contains the text. |
