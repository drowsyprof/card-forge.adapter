# What this is

`forge-adapter-client` lets a JavaScript or TypeScript program play Magic: The Gathering on [Forge](https://github.com/Card-Forge/forge), the open-source rules engine. Your program starts games, plays seats, and answers the questions Forge asks. Forge decides the rules and plays its AI in the other seats. Your program draws its own screens, or none at all.

## How it fits together

```
your app
   │  imports
   ▼
forge-adapter-client      functions and events
   │  WebSocket and HTTP
   ▼
the Forge adapter         a Java program running Forge, without Forge's windows
```

Forge is written in Java and keeps its own windows. The **Forge adapter** runs Forge without them and offers it over a WebSocket. This library talks to the adapter for you: you call functions, get promises and listen to events, and never handle the adapter's messages yourself.

The adapter is one process. It can play many games at once, each at its own table, with any number of seats played by programs. It uses Forge's own data folder, so decks, saves and settings are shared with any Forge installed on the same computer.

## What you can do

- **Play games:** any number at once, with up to six seats each, in any of Forge's formats and variants (Commander, Brawl, Two-Headed Giant, Planechase, Archenemy...). See [Starting games](./games) and [Playing a seat](./seats).
- **Read and check decks:** Forge's preconstructed decks, the player's own decks, Forge's deck checks, import and export of decklists. See [Cards and decks](./cards-and-decks).
- **Use Forge's modes:** Quest, Planar Conquest, gauntlets, puzzles, Sealed and draft events, drafts with several people, and Adventure. See [The player seat](./modes).

## What it doesn't do

It doesn't draw anything. It gives you the game as data, as each seat may see it; how it looks is your app's.

It doesn't add rules of its own. Every card, every prompt and every check is Forge's. A rule your app wants on top of Forge's (a house format, a time limit) is your app's to apply.

## Requirements

- The Forge adapter, running. It needs a Java 17 or newer JDK and Maven. See [Getting started](./getting-started).
- Node 22 or newer, or a browser. The library has no dependencies; it uses the platform's `WebSocket` and `fetch`.
