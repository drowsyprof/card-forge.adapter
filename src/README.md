# src

The adapter's Java code.

| Folder | What it is |
| --- | --- |
| `main/java/forgeadapter/` | Starting Forge without its windows, and small command-line tools. |
| `main/java/forgeadapter/web/` | The adapter itself: the server, games and seats, decks, card images and Forge's modes. Start reading at `WebHost.java`. |
| `main/java/forgeadapter/campaign/` | Reading and writing Forge's Adventure save files. |
| `main/java/forgeadapter/screen/` | Streaming Adventure's screen to the app and taking its input. |
| `main/java/forge/gui/download/` | One class in Forge's own package, to call a Forge method that is package-private. |
| `adventure/java/forgeadapter/adventure/` | Code that runs inside Forge's Adventure app. Built only by `scripts/adventure.mjs`. |
| `test/java/forgeadapter/` | Unit tests. They need no running Forge. |

Classes that depend on Forge's private fields or on how a Forge class works inside say so in their class comment, with the Forge version they were written against.

## How a game is played

1. `HttpServer` takes WebSocket messages and HTTP requests and hands them to `WebHost`.
2. `WebHost` reads a `start` (`SeatPlan`, `SeatStart`), builds the decks (`DeckCatalog`) and starts a Forge match at a `Table`.
3. Each seat the app plays gets a `WebGuiGame`, which is Forge's interface for one player's screen. Forge calls it to show the game and to ask questions.
4. `WebGuiGame` turns the game into JSON for that seat (`ViewJson`, which leaves out what the seat may not see), sends the prompt and questions, and waits for the answer. `Answers` checks an answer's shape before Forge gets it.
5. The app's actions (pass, play a card, attack) come back through `WebHost` to Forge's input for that seat.

## main/java/forgeadapter

| File | What it does |
| --- | --- |
| `ForgeRuntime` | Starts Forge once per process, with no windows. |
| `HeadlessGui` | Forge's platform interface with no windows or sound. Runs one thread in place of Swing's, as Forge's input code expects. |
| `AppDirs` | Builds the copy of Forge's `res/` folder that Forge reads, made of links, or takes an app's own (`FORGE_ADAPTER_FORGE_INSTALL`). |
| `Overlays` | Reads `FORGE_ADAPTER_OVERLAYS`: the folders of cards, editions and pictures an app adds. |
| `SmokeTest` | Plays one game between two Forge AIs (`mvn -q exec:java`). |
| `FindCard` | Says whether Forge knows each named card. |
| `OpenBoosters` | Opens the named special boosters and prints them. |

## main/java/forgeadapter/web

### Server and connections

| File | What it does |
| --- | --- |
| `WebHost` | The center: routes every message, starts games, keeps the tables. |
| `Host` | What `WebHost` offers the other classes, so they don't reach into it. |
| `HttpServer` | The HTTP and WebSocket server (Netty): `/ws`, `/img` and the other routes. |
| `ServerCalls` | Messages on the app's own connection (`hello` with `server`): deck checks, matches, table drafts. |
| `Session` | The connections on one seat. Every one gets the seat's messages and any of them can act. |
| `Table` | One game and its seats. The adapter can run several at once (see `docs/multi-table.md`). |
| `ActionThread` | Which thread runs an app's action, so a question doesn't block Forge's UI loop in Adventure. |
| `SetupFailure` | Tells every seat when a game fails as Forge starts it. |
| `WhileLoading` | Leaves out parts of a message that need Forge's data before Forge has loaded it. |
| `Stubs` | Do-nothing stand-ins for Forge screen interfaces that Forge's mode code expects. |

### Starting a game

| File | What it does |
| --- | --- |
| `SeatPlan` | Reads a `start` message's seats: deck, human or AI, name, time limits, team options. |
| `SeatStart`, `SeatStarts` | Per-seat starting setup (hand size, life, cards in play or in the command zone) and applying it to Forge's player. |
| `LobbyMatch` | Best-of-1, 3 or 5, and sideboarding between games. |
| `MatchTuning` | Starting life, cards and ante that one of Forge's modes sets for its matches. |
| `GameRulesChoice` | Rules Forge keeps as preferences (mulligan rule, undo, AI cheating) for one game. |
| `Variants` | Forge's variants (Archenemy, Planechase, Vanguard, Momir) and which can be combined. |
| `DeckLegality` | Turns Forge's "enforce deck legality" preference off for a match that allows illegal decks. |
| `WatchedMatch` | An AI-only match one connection watches. |
| `AiMatches` | AI-only matches played off-screen, as Forge's match simulator plays them. |
| `DeckMatches` | Matches an app runs for its own events, at tables of their own or off-screen. |
| `MatchScore` | The running score of a match of several games. |

### Playing a seat

| File | What it does |
| --- | --- |
| `WebGuiGame` | Forge's interface for one player's screen. Sends state, prompts and questions, and waits for answers. |
| `ViewJson` | Turns Forge's view of the game into JSON for one seat, hiding what that seat may not see. |
| `Answers` | Checks an answer's shape (indexes, counts, numbers in range) and gives Forge's default answer for a seat out of time. |
| `SetupAsker` | Sends the questions Forge asks while setting up a mode (pick a block, a packet) to the app. |
| `Waiting` | What a seat is doing, as the other players may see it (choosing blockers, paying a cost...). |
| `DecisionEnded` | Tells a seat its decision is over when Forge doesn't. |
| `Mulligans` | What keeping the hand leaves the player with, under each mulligan rule. |
| `ManaToPay` | The most mana a seat can pay right now for the number Forge asks for. |
| `DiceRolls` | Who rolled which dice. |
| `ExileStatus` | Why an exiled card is waiting to be played or to come back. |
| `LibraryTop` | The top card of a library, when the seat may see it. |
| `Yields` | The `yield` action: pass until end of turn, until the stack is empty, or until a step. |
| `SeatYieldPrefs` | Forge yield settings fixed for every seat, so Forge doesn't pass on its own. |
| `SeatPrompts` | Each seat's own prompt settings (what ends a yield, when to order cards going to the graveyard). |
| `HostPrefs` | Forge preference changes kept in memory only, never written to Forge's file. |
| `GameEvents` | A game's record as events for the app: seats, boards, result and Forge's log. |

### Decks

| File | What it does |
| --- | --- |
| `DeckCatalog` | The deck list: Forge's preconstructed decks, the player's decks, table draft and campaign decks. Picks random decks. |
| `DeckEditing` | The deck editor's messages: card search, opening, checking, saving and deleting decks. |
| `DeckFiles` | Where the player's decks live in Forge's decks folder, and their ids. |
| `DeckFormats` | Forge's formats a deck can be checked against, and the game type each plays as. |
| `DeckFacts` | A deck's facts for an app's own rules: kind, tags, Forge's checks and its cards. |
| `CardFacts` | A card's facts in Forge's terms: types, keywords, legality, printings. |
| `CardQuery` | What the card list (`/cards.json`) says of each card. |
| `DeckSections` | Checks the shape of a deck's sections as the app sends them. |
| `DeckText` | Decklists as text, through Forge's own importer and export. |
| `DeckLines` | Command-line tool: every deck in a folder, line by line, as JSON. |

### Card and other pictures

| File | What it does |
| --- | --- |
| `CardImages` | Serves `/img` from Forge's image cache and has Forge's fetcher download what is missing. |
| `ForgeImageFiles` | Where Forge's download saves a picture, and which URLs it tries. |
| `PackImages` | Booster pack pictures from Forge's list. |
| `TokenImages`, `TokenArt` | Token printings and pictures, and the printing a deck chose for each token. |
| `ImageDownloads`, `ImageScope` | Forge's "Download card images", run for the app. |
| `Portraits` | Forge's player avatars, cut from its skin's sprite sheet. |
| `Backdrop`, `Music` | Adventure's backdrops and music tracks, served for an app's own use. |
| `MatchArt` | The pictures and music the game state carries. |
| `DuelPictureUrls` | URLs for an Adventure duel's pictures. |

### Forge's modes

| File | What it does |
| --- | --- |
| `Quest`, `QuestRunner`, `QuestOptions`, `QuestMatch`, `QuestBracket` | Forge's Quest mode, on Forge's own quest saves. |
| `Conquest`, `ConquestRunner`, `ConquestRules` | Forge's Planar Conquest, on Forge's own conquest saves. |
| `Gauntlets`, `GauntletRunner`, `GauntletProgress` | Forge's gauntlets. |
| `Limited`, `LimitedRunner`, `LimitedRun`, `LimitedPool` | Forge's Sealed, booster draft and Winston draft events, and playing their rounds. |
| `SealedRunner` | Sealed and Jumpstart games dealt by Forge's Sealed generator. |
| `PuzzleFiles`, `PuzzleRunner` | Forge's puzzles. |
| `TableDraft`, `TableDraftRunner`, `ForgePod`, `DraftPlan`, `DraftChoices`, `DraftPass` | A booster draft with several people at once, on Forge's `BoosterDraft`. |
| `Boosters` | Opening boosters as Forge's draft opens them. |
| `Campaign` | The decks in the player's Adventure saves, read and written outside Adventure. |
| `AdventureLauncher` | Starts Adventure in its own process when the app asks. |

### Settings

| File | What it does |
| --- | --- |
| `HostOptions` | Forge preferences the app's options screen sets (ante, card art, image language). |

## main/java/forgeadapter/campaign

Forge's Adventure save format, read without Forge's Adventure classes or libGDX. Only the player's data is decoded; the rest of the file is written back unchanged.

| File | What it does |
| --- | --- |
| `AdventureSaveFile` | Reads and writes one save file. |
| `SaveStreams`, `SaveData`, `SaveHeader` | Stand-ins for Forge's serialized classes. |
| `AdventureOpen` | Whether the adapter's Adventure is running, so a save isn't written under it. |
| `Ownership` | Whether a deck uses only cards the character owns. |
| `AvatarAtlas` | Adventure's portrait sheet. |

## main/java/forgeadapter/screen

| File | What it does |
| --- | --- |
| `Frames` | Encodes frames as an MJPEG stream. |
| `ScreenInput` | Turns the app's mouse and key events into the window events libGDX expects. |
| `IdlePacing` | When the stream lets Forge stop drawing. |

## adventure/java/forgeadapter/adventure

| File | What it does |
| --- | --- |
| `AdventureMain` | Starts Forge's Adventure app with an adapter in the same process. |
| `DuelBridge` | Hands a duel's human seat to the app; called from the patched `DuelScene`. |
| `DuelArt` | The duel's backdrop and portraits, served at `/adventure/art`. |
| `ScreenStream` | Hides Adventure's window and streams its screen at `/adventure/screen`. |
| `SaveAndQuit` | Saves the open game and quits, when the main adapter asks. |
