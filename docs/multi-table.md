# Several tables on one host

The adapter plays several Forge games at once, each at its own table, with people and Forge's AI: for example every match of an event's round at the same time. Forge's engine has no objection: each game is its own `Game` and `Match`, and the adapter also plays Forge AI matches off-screen beside the game at the table (`AiMatches`). What kept the adapter to one game was its own state, which lives in tables.

## What a table is

`Table` holds what `WebHost` kept for its one game:

| Field | Was |
| --- | --- |
| `games` (a `WebGuiGame` per seat) | `WebHost.games` |
| `plan`, `matchPlan` | `WebHost.plan`, `matchPlan` |
| `match`, `registered` | `WebHost.match`, `registered` |
| `deckNames` | `WebHost.deckNames` |
| `sessions` (a `Session` per seat) | `WebHost.sessions` |
| `art` (`MatchArt`: portraits, backdrop, music, variants, puzzle) | `MatchArt`'s static fields |
| the events that say what its game is made of (`GameEvents`; the app keeps what it wants of them) | `WebHost.recorder` |

The host has a main table, id 0, for everything it did before: lobby games, gauntlets, Quest, Planar Conquest, puzzles, limited events, Adventure's duels. The app's matches (`matchDecks`, `DeckMatches`) open more tables, one per match played at once, and closes them when their matches end. Game numbers stay one count for the whole host, so a `gameNo` still names one game.


## Connections and seats

A connection belongs to one seat of one table at a time: `seatOf` maps it to a `Session`, and each `Session` knows its table. Game actions go to `session.table.games[session.seat]`.

- A page joins the main table as now (`hello` with a seat, a guest with that seat's key).
- When a person's match starts at another table, the host moves their connections to that table's seat for the match and back to their main table seat when it ends (`WebHost.seatAt` and `seatHome`). The page hears it as a `seated` message (`{ "type": "seated", "table": 3, "seat": 1 }`), then that table's `started`, `seats` and game. The host moves people back once every seat's view of the match's last game has finished.
- A connection on another table still gets the host-wide messages: decks and card images.

## Open seats

`GET /seats` lists every table with open seats (`tables`: id, gameNo, seats), the main table's still at the top level. A connection names its table with `table` in `hello` (default 0).

## Forge's UI thread

Every table shares `HeadlessGui`'s one UI thread, as Forge's own client has one. That is enough: Forge's UI calls are short, and the AI thinks on each game's own thread. The flushes that race at a game's end are per game.

## What uses it

The app's matches (`matchDecks`): every match with a person in it plays at its own table at once, and Forge AI matches play off-screen. Everything else plays at the main table.

## Not yet

- Watching another table's game from a page that doesn't play at it.
