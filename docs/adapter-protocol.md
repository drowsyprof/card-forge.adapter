# Forge adapter protocol

The messages between the Forge adapter and the one JavaScript app it serves. The adapter runs Forge's rules engine and AI headless and offers Forge's games, modes, decks, settings and pictures over a WebSocket and plain HTTP. The app builds its own screens, seats and rules on top: which connection may act for a seat, lobbies, invitations, chat and events are the app's. Version 20.

The version number is `PROTOCOL` in `WebHost.java`. A change that an app built for the old version can't use raises it. Change this document in the same commit as any message or field.

## Changes from version 19

- A `hello` with another protocol version gets the error code `protocol`, with the adapter's `protocol`.
- Seats have no `librarySVars` or `libraryToHand`. The app's connection changes a running game with `zoneCards`, `setSVar`, `moveCard` and `setHandSize` ([Changing a game](#changing-a-game)), and every card has `rarity`.
- `FORGE_ADAPTER_OVERLAYS` is gone. An app that adds cards, editions or block data builds its own `res/` and names its folder in `FORGE_ADAPTER_FORGE_INSTALL`. The card list has every card Forge loads, and no command zone card is a `rules` piece. `OpenBoosters` takes the boosters to open as arguments.
- Choosing a fork of Forge is the app's launcher's: `forks`, `forkBuild`, `forkCancel`, `forkUse`, `forkRemove`, the welcome's `fork` and the fork settings (`FORGE_ADAPTER_FORGE_FORK`, `FORGE_ADAPTER_FORGE_PIN`, `FORGE_ADAPTER_FORK_COMMAND`, `FORGE_ADAPTER_RESTART_CODE`) are gone. `scripts/build-fork.mjs` builds a fork and `launch.mjs` `adapterCommand` starts the adapter on a build ([docs/forge-forks.md](forge-forks.md)).
- A game's backdrop and music are the app's: starts and the mode messages take no `background` or `music`, `setBackground` and `setMusic` are gone, and the state has `background` only in an Adventure duel and no `music`. `welcome.scenes`, `/backdrop` and `/music` stay.
- Paying X by tapping first is the app's: `xManual`, `xPick`, `xManualPay`, `xManualCancel` and the X question's `manual` and `{ "manual": true }` are gone, and a picked X is no longer paid with Auto by the adapter. The X question has `byPlayer` when cancelling it gives the cast back to the player.
- Token art is the app's: seats have no `tokenArt`, starts no `deckTokenArt`, `getDeck` takes no `tokenArt`, and there is no overlay `tokenArt`. A token's `img` is Forge's own printing; `tokens` give each token's default picture. Every card has `owner`.
- Seats have no `librarySize` or `replaceCards`: an app sends the library it wants as a decklist.
- `importDeck` reads `text` as Forge's importer does; it no longer rewrites Archidekt's export.
- Seats have no `thinkSeconds` or `turnSeconds`, and `waiting` no `left`: time limits are the app's. An answer of `"default"` gives a question Forge's default.
- `firstSeat`, `extraLife`, `ruledSeats` and `decideGame` are gone. A seat goes first with Forge's Power Play in its `commandCards`, starts with more life with `startingLife`, and leaves the game with `concede`; `endGame` ends it.
- `aiAttacks`, `appQuestion` and `appAnswer` are gone. An app that wants to choose a seat's attacks plays the seat as a connection's seat.
- Team priority is gone: shared team turns use Forge's own rotating priority. Seats have no `teamPrompts`, and prompts no `team`.
- `forgePrefs` and `setForgePrefs` have `recordReplays`, Forge's own Record replays preference.
- The app's own connection starts games at tables of their own (`startGame`, `nextGame`, `endGame`, `closeGame`: [Games at tables of their own](#games-at-tables-of-their-own)), takes every message a seat's connection takes that isn't about a seat, and its `welcome` carries what a seat's says of Forge (`forge`, `aiProfiles`, `vanguards`, `portraits`).
- A seat's `welcome` at another table carries that table's `gameId`.
- The debug page, its `calls` count and the `statePushes` and `stateBytes` of `gameover` are gone.
- No app deck folders: `FORGE_ADAPTER_DECK_FOLDERS` is gone, and with it the extra `random` folders, `groups` (a listed deck's `group`), the writable folder and subfolder `kinds`. `decks` lists Forge's precons and Commander precons, the player's own decks (`mine:`), a table draft's decks and campaign decks. `random` picks only from Forge's precons.
- No app deck kinds: `FORGE_ADAPTER_DECK_KINDS` is gone. The player's own decks are the kinds of Forge's own deck folders.
- No app formats: `FORGE_ADAPTER_FORMATS` is gone, with its `appRules` and `life`. A format code, a start's `mode` and `broughtDeck`'s `filter` are Forge's own formats only; an unknown `filter` gets `deckFailed`.
- No deck verdicts: the `deckVerdicts` message is gone, and so is a start's decklist `verdict`. A listed deck's `legal` is where Forge's own checks pass, `formats` its folder's kind (else its own) and `valid` empty; `getDeck` has no `defaultFormats`. `deckFacts` still goes to the app's own connection ([Deck facts](#deck-facts)).
- No `saveAppDeck`, `appDeckSaved` or the app connection's `deckLines` call. `checkDeck` with `lines: true` still gives a deck's lines.
- `getDeck` takes `deck`, a decklist, in place of `id` ([Opening a deck](#opening-a-deck)).

## Changes from version 18

- Each card in `GET /cards.json` has `f` in place of `r`: its facts in Forge's words (`CardFacts`), with `printings`, each `[set, rarity, online]`. A version 18 app finds no rarity facts.

## Transport

- The adapter listens on `127.0.0.1` only, on `PORT` (default 7171). It opens no other listener.
- WebSocket at `/ws`. Every message is a JSON object. The app's messages have `t`; the adapter's have `type`.
- Connections are of two kinds. A seat's connection plays or watches one seat of one table, as below. The app's own connection (`hello` with `server: true`) has no seat; the app makes calls on it and hears events ([The app's own connection](#the-apps-own-connection)).
- The adapter keeps the latest message for each `key`, for each seat, and sends them again when a connection joins the seat, so a reconnect resumes the game.
- Several connections can be on one seat. Each sees that seat and can act for it: the adapter sends each of the seat's messages to all of them, and one that joins or reconnects gets the seat's latest state, prompt and open questions. Each seat sees only what its player may see; another seat's hand stays hidden. Which connection may act for a seat is the app's to decide.
- Files over plain HTTP: card images (`/img`), the card list (`/cards.json`), backdrops (`/backdrop`), music (`/music`), portraits (`/portrait`, `/campaign/portrait`), Adventure's pictures and screen (`/adventure/art`, `/adventure/screen`) and the seats (`/seats`). Any other path is not found.
- `GET /img?key={image key}` returns the card's image (JPEG), and `&crop=1` returns the art alone. The key is a card's `img` field, or `c:{name}|{set}` for a card known only by name and set. 404 when there's no image. The same route serves booster pack pictures, by Forge's booster image key with the file's extension (`b:KTK_1.jpg`); the adapter sends these as whole URLs in a `pack` or `image` field (`boosterSets`, `draftChoices`, `questShop`), only for pictures in Forge's list of them (`res/lists/booster-images.txt`). A picture not in Forge's image cache is fetched by Forge's own `ImageFetcher`, once per adapter session, and stays in the cache; see [Card images](../README.md#card-images) and [Downloading card images](#downloading-card-images).

## Connecting

App → adapter, on a seat's connection:

```json
{ "t": "hello", "protocol": 20, "seat": 1 }
{ "t": "hello", "protocol": 20, "seat": 0, "table": 3 }
```

`seat` is the seat to join, numbered from 0 in the order of the game's seats; without it the connection joins seat 0. `table` is the table, for a seat at one of the tables a match opened ([Tables](#tables)); without it, the main table, 0. A connection's messages before its `hello` are taken as seat 0's. Sending `hello` again moves the connection to another seat. A seat outside 0 to 5 gets `badMessage`, a table that doesn't exist `noGame`. A `protocol` other than the adapter's gets an `error` with no code.

Adapter → app:

```json
{ "type": "welcome", "protocol": 20, "forge": "2.0.17-e474f0f93ce5", "seat": 1, "inGame": true, "gameNo": 4, "gameId": "20261125-143012-4",
  "aiProfiles": ["Default", "Cautious", "Reckless", "Experimental", "Hard", "Hardest"], "vanguards": [ { "name": "Akroma, Angel of Wrath Avatar", "noAi": true } ],
  "portraits": [ { "index": 0, "url": "/portrait?i=0" } ],
  "scenes": { "backdrops": ["plains", "island"], "music": { "match": ["match/match1", "match/match2"] } } }
```

| Field | Meaning |
| --- | --- |
| `forge` | The Forge version the adapter runs. |
| `seat` | The seat joined. |
| `inGame`, `gameNo`, `gameId` | Whether the seat's table has a game running, its game number, and its id as in [A game's events](#a-games-events). |
| `aiProfiles` | Forge's AI profiles (`res/ai`), for a Forge AI seat's `aiProfile`. Left out while Forge is still loading. |
| `vanguards` | Forge's Vanguard avatars; `noAi` marks the ones Forge's AI can't play well. Left out while Forge is still loading. |
| `portraits` | Forge's player avatars ([Names and portraits](#names-and-portraits)). Left out while Forge is still loading, and when Forge's sprite sheet can't be read. |
| `scenes` | Forge's Adventure backdrops and music tracks, for an app that shows them in its own games: each backdrop at `/backdrop?name=<name>` (Forge's `adv_bg_<name>.jpg` in its default skin) and each track, by Adventure's playlists (Forge's `MusicPlaylist` folders), at `/music?name=<playlist>/<track>`. |
| `startsAdventure` | The adapter can start Forge's Adventure ([Starting Adventure](#starting-adventure)). |
| `host` | `adventure` on the adapter that runs inside Forge's Adventure ([Adventure's screen](#adventures-screen)). |
| `adventureScreen` | That adapter streams Adventure's screen. |

A connection at another table also gets `seated` ([Tables](#tables)).

`GET /seats` returns the main table's game and its seats without a connection: `{ "inGame": true, "gameNo": 4, "seats": [ ... ] }`, each seat as in the [`seats`](#starting-a-game) message. The other tables' games are under `tables`, each `{ "table": 3, "inGame": true, "gameNo": 9, "seats": [ ... ] }`.
## Starting a game

App → adapter:

```json
{ "t": "listDecks" }
```

Adapter → app:

```json
{ "type": "decks", "decks": [
  { "id": "precon:Abzan Siege", "name": "Abzan Siege", "source": "Forge precons", "format": "constructed", "legal": ["constructed", "legacy", "vintage"], "formats": ["constructed"], "valid": [], "colors": "WBG", "cards": 60,
    "keyCard": { "name": "Anafenza, the Foremost", "set": "KTK" } },
  { "id": "commander:Abzan Armor [TDC] [2025]", "name": "Abzan Armor [TDC] [2025]", "source": "Forge Commander precons", "format": "commander", "legal": [], "formats": ["commander"], "valid": [],
    "commanders": ["Felothar the Steadfast"], "colors": "WBG", "cards": 100, "keyCard": { "name": "Felothar the Steadfast", "set": "TDC" } }
] }
```

`source` groups decks: Forge's precons and Forge's Commander precons. The player's own decks come first of all, with `source` `My decks`, ids `mine:<folder>/<name>`, `editable: true` and `modified`, when the file was last written (milliseconds since 1970); see [Making and editing decks](#making-and-editing-decks). A table draft's decks are `table:<lobby seat>`, source `Table draft`, format `draft`; an Adventure character's are `campaign:` ([Campaign decks](#campaign-decks)). `format` is `commander` for decks with a commander and `constructed` otherwise. `keyCard` is the card to show for the deck: the commander when there is one. `legal` lists the codes of the [formats](#formats) the deck is legal in, after `constructed` for a constructed deck that meets Constructed's own deck rules (60 cards or more, four copies at most). `legal` is Forge's own checks alone; an app with rules of its own applies them to the deck's facts ([Deck facts](#deck-facts)). `formats` lists the formats the deck is for: its folder's kind for the player's own decks, else its `format`. `valid` is empty: which formats a deck passes beyond `legal` is the app's to work out. `tags` and `comment` are the deck file's own. The adapter sends `decks` to every connection again after a deck is saved or deleted.

App → adapter:

```json
{ "t": "start", "seats": [
  { "deck": "mine:constructed/Elves", "player": "human", "name": "Ann", "portrait": 3 },
  { "deck": { "name": "Burn", "sections": { "Main": [ { "name": "Lightning Bolt", "set": "M10", "count": 4 }, { "name": "Mountain", "count": 20 } ] } }, "player": "human", "nameDefault": "Visitor" },
  { "deck": "random", "player": "ai", "aiProfile": "Hard" }
] }
{ "t": "start", "mode": "commander", "games": 3, "seats": [ ... ] }
```

`seats` lists the seats in order, one to six. Each has:

| Field | Meaning |
| --- | --- |
| `deck` | A deck id from `decks`; or a decklist, `{ "name", "sections" }` with sections as `saveDeck`'s, each card found in Forge's card database (a printing it doesn't have becomes another of the same card; a card it doesn't have fails the start); or `"random"`: a random one of Forge's precons in the mode's format; in a [format](#formats) with deck rules, one legal in it. For a Forge AI seat with automatic AI deck choice on (`forgePrefs.autoAiDecks`), the adapter prefers a precon with no cards Forge marks as ones the AI plays badly. Or one of Forge's own random decks, as Forge's lobby offers them (its `RandomDeckGenerator`), in a game with no format deck rules: `random:generated` (a deck Forge builds for the game type), `random:user` (one of the player's own decks) or `random:favorite` (one the player starred in Forge's own deck manager). `none` gives the seat no deck at all. |
| `player` | `human` (a seat Forge treats as a human player, answered by the connections on it) or `ai` (Forge's AI, the default). |
| `name` | Optional. The player's name in the game. Without one, the adapter names the seat once the decks are known: Forge's AI takes its deck's commander's name up to the first comma (`Fred Butts, Lord of Farts` is `Fred Butts`), else `Forge`; a human seat takes `nameDefault` the same way, else `You` for the only human seat, otherwise `Player 1`, `Player 2`... by seat. A default another seat has gets a number: `Forge`, `Forge 2`. Two seats can't be given the same name. At most 40 characters. |
| `nameDefault`, `avatar` | Optional, human seats: the name the seat takes when it has no commander and no `name`, and a card whose art is the seat's picture when it has no commander. |
| `portrait` | Optional, human seats: the player's portrait, a Forge avatar index from `welcome.portraits`. A seat without a commander shows it as its [player](#player) `avatar`. An index Forge doesn't have gets `setupFailed`. |
| `aiProfile` | Optional, Forge AI seats: how Forge's AI plays, one of `welcome.aiProfiles` or `random`. Without it the AI takes Forge's own preference (`UI_CURRENT_AI_PROFILE`). An unknown profile gets `setupFailed`. |
| `sideboarding` | Whether Forge asks the seat to sideboard between a match's games (default true). |
| `data` | The app's own object for the seat, at most 4,096 characters of JSON. The adapter keeps it and repeats it in `seats`, `gameStarted` and a table draft's events; `changeSeat` may replace it. |
| `startingHand`, `startingLife` | The seat's opening hand size (0 for none) and starting life, in place of the game type's. |
| `commandCards`, `battlefieldCards` | Cards the seat starts with in its command zone or on the battlefield, each `"Name"` or `"Name|SET"`. A card put onto the battlefield enters with its counters (a planeswalker's loyalty). Forge's variant cards (Power Play) are found too. |
| `checked` | `false` keeps the seat's deck out of the mode's deck check. |

The start itself takes:

| Field | Meaning |
| --- | --- |
| `mode` | `constructed` (default), `commander`, `draft`, `commanderDraft` or a [format](#formats) code. Forge sets life totals and puts commanders in the command zone. Without `allowIllegal`, a deck that breaks the mode's deck rules gets `illegalDeck`, and a `random` deck is one legal in the format. |
| `allowIllegal` | Start even if a deck breaks the mode's deck rules. |
| `twoHeadedGiant` | Two-Headed Giant: exactly four seats; the first two are a team, the last two the other. Shared life and turns. Combines with `constructed` and `commander`, as Forge's lobby allows; not with the other commander formats. |
| `teams` | One team number per seat, in seat order, for team games with separate life (for example `[0, 0, 1, 1]`). |
| `sharedTeamTurns` | With `teams`: each team shares its life and turns by Forge's Two-Headed Giant team rules, for teams of any size (CR 805, 810). |
| `variants`, `archenemy`, `avatars` | Forge's variants on top of the mode ([Variants](#variants)). |
| `games` | A match: the best of `1` (the default), `3` or `5` games, first to more than half (Forge's `GameRules.setGamesPerMatch`). After a game of a match that isn't over, `nextGame` starts the next. A table with no human seats plays one game. |
| `sideboarding` | With `games` over 1: whether players sideboard between games (default true). Forge asks only where its game type allows sideboarding (Constructed does; Commander doesn't). |
| `rules` | Optional: the game's rules, any of `mulligan`, `undo`, `filteredHands`, `aiSideboarding`, `aiCheats` and `aiTimeout` ([Forge's settings](#forges-settings)). What it leaves out is Options' (`forgePrefs.rules`). A value Forge hasn't got gets `setupFailed`. |

The older form still works, with a human seat first and Forge's AI in the others:

```json
{ "t": "start", "deck": "precon:Abzan Siege", "opponents": ["precon:Air Forces", "random"] }
```

```json
{ "t": "nextGame" }
```

The next game of the match the last `start` began (`games` over 1), once a game of it is over and the match isn't: Forge's Continue (`HostedMatch.continueMatch`), with the same seats and decks. Each game gets its own game number and `started`. Forge asks each human seat to sideboard first (the `sideboard` question) where the match allows it. With Forge's "enforce deck legality" preference on, Forge asks again while the main deck is under its minimum or the sideboard over 15 cards; a match started with `allowIllegal` turns that off for the match, in memory only (`DeckLegality`). With no match to continue, `setupFailed`. Another `start`, a gauntlet, quest, puzzle or limited game ends the match.

Without `allowIllegal`, a deck that breaks the mode's rules gets `{ "type": "error", "code": "illegalDeck", "message": "..." }` and no game starts. Any other start that fails gets `setupFailed`. Errors go to the connection that asked. A game that fails as Forge starts it, after `started` (a card or seat Forge refuses), gets `setupFailed` on every seat instead. Starting a game while one is running concedes the old one for every human seat, then ends it for everyone left in it (as `endGame` does), so Forge's AIs don't play it on; the new game starts once Forge reports the old one finished. A message from a game another has replaced goes to no one.

When the game starts, every seat gets `started`:

```json
{ "type": "started", "gameNo": 3, "gameId": "20261125-143012-3" }
```

Every game message (`state`, `prompt`, `ask`, `toast`, `dice`, `gameover`) carries the same `gameNo`; an app drops messages from any other game. `gameId` names the game in [A game's events](#a-games-events). Then every seat gets `seats` (key `seats`), and the app's own connection `gameStarted` with the same seats and the `table`:

```json
{ "type": "seats", "key": "seats", "seats": [
  { "seat": 0, "name": "Ann", "player": "human", "deck": "Elves", "connected": true },
  { "seat": 1, "name": "Visitor", "player": "human", "deck": "Burn", "connected": false, "data": { } },
  { "seat": 2, "name": "Forge", "player": "ai", "deck": "Abzan Siege", "aiProfile": "Hard" }
] }
```

`connected` says whether a connection is on a human seat. The adapter sends `seats` again whenever a connection joins or leaves. A game waits on a human seat with no connection, as it waits on any player, until one joins and answers.

Forge orders the seats itself, human seats before Forge's AI (except in games with shared team turns), and decides who goes first.

### Watching from the first seat

The first seat may be Forge's AI. Its connections then watch the game: the adapter gives the seat a view of its own, which plays no player, and its `state` has the first seat's player as `me`, so the board is drawn from that seat. OK and Cancel on that view are Forge's spectator buttons (`WatchLocalGame`): in an AI-only game, pause or resume Forge's playback.

- With a human seat elsewhere, the view is added as a spectator to the game Forge plays as usual (`HostedMatch.registerSpectator`).
- With no human seat, Forge plays the game AI against AI, as its own client does when no player is human: it asks for the view to watch with, and pauses between the AI's moves (`FControlGamePlayback`) so they can be followed. The game is a match of one game.

Its `gameover` says whether the first seat's player won (`won`) and names the `winner`.

### Formats

A format code names a format with deck rules beyond its kind of deck. Forge decides each of its own: a commander format by its GameType's deck rules and then each card against the format's card pool, a constructed format by Constructed's deck rules (60 cards or more, four copies at most) and then the card pool and ban list of Forge's format of that name (`res/formats`). The deck list's `legal`, `start`'s `mode` and `broughtDeck`'s `filter` use the codes.

| Code | Format | Decks | Forge's rules |
| --- | --- | --- | --- |
| `brawl` | Brawl | `commander` | GameType Brawl, and its card pool |
| `oathbreaker` | Oathbreaker | `commander` | GameType Oathbreaker, and its card pool |
| `tinyleaders` | Tiny Leaders | `commander` | GameType TinyLeaders, and its card pool |
| `duelcommander` | Duel Commander | `commander` | GameType DuelCommander: its deck rules and ban list, 20 life, no commander damage, and only the first of two commanders cast from the command zone can be cast from there |
| `predh` | PreDH | `commander` | GameType Commander, and the card pool of the GameFormat PreDH |
| `standard`, `pioneer`, `historic`, `modern`, `premodern`, `legacy`, `vintage`, `pauper` | Standard, Pioneer, Historic, Modern, Premodern, Legacy, Vintage, Pauper | `constructed` | Constructed, and the GameFormat of that name |

Forge's reader moves a card from a deck file's Commander section to its main deck when it can't be a commander by Forge's rules; the adapter moves the cards the file lists under `[Commander]` back after reading it, so a deck file keeps the commanders it lists.

### Variants

`variants` adds Forge's own variants to a game, as the variant boxes in Forge's lobby do. The adapter builds each seat as Forge's lobby does (`GameLobby.startGame`):

| Code | Forge's variant | What each seat gets |
| --- | --- | --- |
| `archenemy` | Archenemy | The seat named by `archenemy` plays a scheme deck and starts at 40 life (CR 904.5); everyone else is one team against it. Not with `teams` or `twoHeadedGiant`. |
| `rumble` | Archenemy Rumble | Every seat plays a scheme deck and starts at 40 life. |
| `planechase` | Planechase | Every seat plays a planar deck. Each player has the planar die in their command zone: clicking it rolls it: a special action at sorcery speed, free the first time each turn and {1} more each time after (CR 901.9). |
| `vanguard` | Vanguard | Every seat plays a Vanguard avatar, which changes its life and hand size. |
| `momir` | Momir Basic | Forge deals every seat 60 basic lands (12 of each) and Momir Vig's avatar. The seats' `deck` is ignored. |
| `mojhosto` | MoJhoSto | As Momir Basic, with Jhoira's and Stonehewer Giant's avatars too. |

A seat's scheme deck, planar deck and avatar are its deck's own (its `Schemes`, `Planes` and `Avatar` sections) when it has them. Otherwise Forge makes one as its lobby's random choice does: 20 random schemes, a random planar deck with at most two phenomena (`DeckgenUtil`), a random avatar that Forge doesn't mark as unfit for random decks (or, on a Forge AI seat, for the AI). The variants Forge's lobby won't tick together get `setupFailed`: Archenemy with Archenemy Rumble, Two-Headed Giant with Archenemy, Archenemy Rumble, Planechase, Vanguard or a commander format, Vanguard with Momir Basic or MoJhoSto, Momir Basic with MoJhoSto, and either of those with a commander format.

`welcome.vanguards` lists every avatar as `{ "name": "Akroma, Angel of Wrath Avatar", "noAi": true }`; `noAi` marks the ones Forge's AI can't play well.

### Names and portraits

Each human seat may play under a portrait: one of Forge's player avatars, the pictures Forge's lobby offers each player. The `welcome` lists them:

```json
"portraits": [ { "index": 0, "url": "/portrait?i=0" }, { "index": 1, "url": "/portrait?i=1" } ]
```

`GET /portrait?i=<index>` is that avatar, a 100 by 100 PNG. The adapter cuts them from Forge's default skin's `sprite_avatars.png` and numbers them as Forge's skin does (row by row in cells of 100, skipping the first cell and any cell transparent at its centre), so an index is Forge's own avatar index with its default skin. A start gives each seat's in its `portrait`.

### Changing a seat during the game

App → adapter, to change one seat of the main table for the rest of the game:

```json
{ "t": "changeSeat", "seat": 2, "name": "Sam", "player": "human" }
{ "t": "changeSeat", "seat": 1, "player": "ai" }
```

The message has the fields of a [`start`](#starting-a-game) seat except `deck` and the start fields (`startingHand` to `checked`), which can't change. A `name` left out or blank keeps the seat's name. The seat keeps its `data` unless the message gives one. Going to Forge's AI keeps the seat's other options too; otherwise a field left out means none.

- **Forge's AI** takes a seat over as Forge's own server does when a player doesn't come back (`FServerManager.convertToAI`). The player gets a new AI controller, and the seat's waiting input is cleared. An open question gets Forge's default answer. The seat's connections go on watching the board.
- **A seat Forge's AI plays** keeps it for the rest of the game, because Forge never hands a seat back. Only its name can change.

The adapter renames the player in Forge (the log's earlier lines keep the old name) and sends `seats` again. A change it can't make gets `{ "type": "error", "code": "changeFailed", "message": "..." }`: no game, an unknown seat, a deck, a name another seat has or longer than 40 characters, Forge's AI given to someone else, or a field a `start` seat couldn't have.

## Tables

The adapter plays one game per table ([`multi-table.md`](multi-table.md)). Its main table, `0`, plays everything a seat's connection starts. The app's matches (`tableMatch`, below) open another table each, and close it when the match is over. Game numbers are one count for the whole adapter, so a `gameNo` names one game at any table.

When a match starts at another table, the adapter moves the connections of the main table seats named in its `people` to their seats there, and sends each:

```json
{ "type": "seated", "table": 3, "seat": 1 }
```

then that table's `started`, `seats` and game. A connection at another table still gets the adapter-wide messages (decks, card image downloads). Its home seat stays the main table's: a connection that says `hello` with its main table seat is put back at the table it plays at, with `seated`. The adapter moves the connections back, with another `seated`, once every seat's view of the match's last game has finished.

## The app's own connection

App → adapter:

```json
{ "t": "hello", "protocol": 20, "server": true }
```

makes the connection the app's own (`ServerCalls`). It has no seat. The adapter answers:

```json
{ "type": "welcome", "server": true, "protocol": 20, "routes": ["/backdrop", "/cards.json", "/img"],
  "forge": "2.0.17-e474f0f93ce5", "aiProfiles": [ ... ], "vanguards": [ ... ], "portraits": [ ... ],
  "scenes": { ... }, "forgeUserDir": "/Users/ann/Library/Application Support/Forge", "forgeCacheDir": "/Users/ann/Library/Caches/Forge" }
```

`routes` are the adapter's HTTP routes. `forge`, `aiProfiles`, `vanguards`, `portraits`, `scenes`, `startsAdventure` and `host` are as in a seat's `welcome`. `forgeUserDir` and `forgeCacheDir` are Forge's own data and cache folders, where an app may keep files beside Forge's. Then the adapter sends `deckFacts` for every listed deck ([Deck facts](#deck-facts)).

A call on this connection may carry `ref`, any value, which its answer repeats. A call that fails gets `{ "type": "error", "code": "badMessage", "message": "...", "ref": ... }` (`deckFailed` for `broughtDeck`).

Besides the calls below, the app's connection takes every message a seat's connection takes that isn't about a seat (the deck editor's messages, Forge's settings, card printings, Forge's modes), and the answer comes to it alone. A deck editor message's answer repeats its `ref`. The adapter's messages to every connection (`decks`, card image downloads) come to it too.

### Games at tables of their own

The app's connection starts games at tables of their own, any number at once. Each seat is then joined with `hello` with its `table` and `seat`.

| Call | Answer |
| --- | --- |
| `startGame`, with `start`'s fields | Opens a table and starts a game there, as `start` does at the main table. `gameStarted` with `table`, `gameNo`, `gameId` and `seats` (as the `seats` message lists them). `illegalDeck` or `setupFailed` when it can't start. |
| `nextGame` with `table` | The next game of the table's match (`games` over 1), once a game of it is over and the match isn't. `started` with `table`, `gameNo`, `gameId`. |
| `endGame` with `table` | Ends the table's game for everyone still in it, as a draw. `gameEnded` with `table`; `noGame` when none is running. |
| `closeGame` with `table` | Ends the table's game if it runs and closes the table. `gameClosed` with `table`. The main table can't be closed. |

#### Changing a game

The app's connection can change a running game at any table, the main one included, as Forge's own Dev Mode does (`PlayerControllerHuman.DevModeCheats`): each change runs in Forge's game thread, then every seat at the table gets the game again. An app uses these for rules of its own that Forge has no setting for. Players are named by id and cards by id, as the game state names them; a zone is `Library`, `Hand`, `Battlefield`, `Graveyard`, `Exile` or `Command`. A table with no game running answers `noGame`; a player, card, zone or value that isn't one answers `badMessage`.

| Call | Answer |
| --- | --- |
| `zoneCards` with `table`, `player`, `zone` | `zoneCards` with `table`, `player`, `zone` and `cards`: the player's cards in that zone, in Forge's order (a library's top first), every card's face shown whatever the zone. |
| `setSVar` with `table`, `card`, `svar`, `value` | `setSVar` with `table`. Sets a script variable on the card (Forge's `Card.setSVar`; `value` defaults to `True`). A card script can test for it (`Card.HasSVar <name>`) or use it, so an app's own rules cards can tell cards apart by something scripts can't test, such as rarity. The name is a letter, then letters and digits, at most 40. |
| `moveCard` with `table`, `card`, `zone` | `moveCard` with `table`. Moves the card to the zone of its owner, as Forge's game action does (`GameAction.moveTo`; the top of a library). |
| `setHandSize` with `table`, `player`, `max`, `starting` | `setHandSize` with `table`. The player's maximum hand size (`max`) and the size Forge puts the maximum back to when an effect on it ends (`starting`; Forge sets both from the opening hand). Either may be left out. |

### Calls

| Call | Answer |
| --- | --- |
| `listDecks` | `decks`, as on a seat's connection. |
| `unknownCards` with `names` | `unknownCards` with `unknown`: the names Forge has no card of. |
| `lobbyRules` with `rules` | `lobbyRules` with `rules`: Options' rules with these changes, every rule given ([Forge's settings](#forges-settings)). |
| `broughtDeck` with `name`, `sections`, `filter`, `anyDeck` | `broughtDeck`: a deck someone brings, checked with Forge. Each card must be one of Forge's (a printing Forge doesn't have becomes another of the same card), and without `anyDeck` the deck must keep to Forge's rules for its kind (cards in `Commander`: a commander deck) and, with `filter`, be legal in that [format](#formats). At most 1000 cards. The answer has `name`, `kind`, `problem` when Forge refuses it, `look` (what a deck list shows of it: `colors`, `cards`, `commanders`, `keyCard`) and `deck` (its facts, as in `deckFacts`). The adapter keeps nothing: the app passes the deck to `start` or `matchDecks` as a list. |
| `matchDecks` with `seats` (as `start`'s), `decks`, `random`, or `draft: true` | `matchDecks`: each player's deck as `.dck` text (`dck`) with its `name`, and Forge's own player name (`you`, `GamePlayerUtil.getGuiPlayer`); for `draft` the last table draft's pod: its `players` (`kind` `ai`, or `seat` with the lobby `seat`, and `data` for a seat that joined later) and its `format`. `illegalDeck` for a deck its format refuses. |
| `tableMatch` with `id`, two `seats` (as `start`'s, `deck` as `.dck` text), `people` (`{ home, at }`: a main table seat and the match seat its connections move to), `format`, `gamesPerMatch` | `tableMatch`: its `table` and first `gameNo`. After each game, the event `tableMatchGame`: `id`, `wins0`, `wins1`, `draws`, `over`. An over match's table closes once its seats' games have finished, its connections back at their main table seats. |
| `tableMatchNext` with `id` | The event `tableMatchStarted` (`id`, `gameNo`), or `tableMatchFailed` with a `message`. |
| `tableMatchStop` with `id` | Stops the match and closes its table. |
| `aiMatch` with `id`, `decks`, `names`, `format`, `gamesPerMatch`, `needWinner` | A match between two of Forge's AIs, off-screen (`AiMatches`). After each game the event `aiMatchGame`; when it is over, `aiMatch` with `winsA`, `winsB`, `draws`. |
| `deckValues` with `decks` | `deckValues`: each deck's value as Forge rates a limited deck (`LimitedDeckEvaluator`). |
| `podAdvance`, `podPick`, `podStop` | A table draft's pod ([Table drafts](#table-drafts)). |

Messages with no answer:

| Message | Effect |
| --- | --- |

### Events

| Event | Fields | When |
| --- | --- | --- |
| `gameStarted` | `table`, `seats` (as the `seats` message lists them) | A table's game started. |
| `deckFacts` | `decks` | Listed decks' facts the app hasn't had ([Deck facts](#deck-facts)). |
| `tableMatchGame`, `tableMatchStarted`, `tableMatchFailed`, `aiMatchGame`, `aiMatch` | | The app's matches, above. |
| `tableDraftReady`, `tableDraftDone` | | A table draft ([Table drafts](#table-drafts)). |
| `recordStart`, `recordState`, `recordSeatCards`, `recordEnd`, `recordAbandon` | | [A game's events](#a-games-events). |

### A game's events

The adapter tells the app what each game is made of (`GameEvents`), each event with `table`:

- `recordStart`: `info`, the game's `id` (`20261125-143012-3`: when it started and its game number, so ids sort by time), `gameNo`, `mode`, `format`, `twoHeadedGiant`, `variants`, `puzzle` (`id`, `name`) and `seats`, as the `seats` message lists them with each seat's `team` and its deck list (`cards`, by section).
- `recordState`: `id` and `game`, the board with every card shown (the [game state](#game-state)'s `game` as a watcher of every seat sees it), with the newest six log lines (`log`) and `logLength`.
- `recordSeatCards`: `seat` and `cards`, a deck as sideboarded between a match's games.
- `recordEnd`: `id`, `result` and `log`, Forge's game log, oldest first.
- `recordAbandon`: the game was cut off before its end (a failed start).

What the app keeps of them is its own.

## Sealed and Jumpstart

App → adapter:

```json
{ "t": "listBlocks" }
```

Adapter → app:

```json
{ "type": "blocks",
  "sets": [ { "set": "example-box", "name": "Example Box", "packetsPerDeck": 2, "opposeGroups": true,
              "blocks": [ { "name": "Example Box - Heroes", "group": "Heroes", "packets": [ { "id": "EX-H1", "name": "Vanguard", "color": "W" } ] } ] } ],
  "forge": [ { "name": "Jumpstart 2025", "packs": 2, "packets": 119, "missingPackets": 2 } ] }
```

`forge` are the Jumpstart-style blocks Forge can deal: those of the `res/` it runs on, an app's own included (`FORGE_ADAPTER_FORGE_INSTALL`). `sets` is always empty: an app lists its own boxes of packets there if it wants.

App → adapter:

```json
{ "t": "startSealed", "block": "Example Box - Heroes", "opponents": ["Example Box - Villains"] }
```

Forge's Sealed generator deals each player from their block. Its packet choices arrive as `ask` messages with `"setup": true` and negative ids, before the game starts; answer them like other questions. They go to seat 0's connections. Opponents' packets are chosen at random. A Sealed game seats you in seat 0 and Forge's AI in the others.

App → adapter, to give up a setup that is waiting on a packet choice:

```json
{ "t": "cancelSetup" }
```

The adapter drops the open question (`answered`) and starts no game. A `start` or `startSealed` sent while a setup is waiting cancels it the same way.

## Puzzles

Forge's puzzles: a board set up from a file in Forge's `res/puzzle/` folder and a goal to reach, such as winning this turn, against Forge's AI.

App → adapter:

```json
{ "t": "listPuzzles" }
```

Adapter → app (to the asking connection):

```json
{ "type": "puzzles",
  "puzzles": [ { "id": "PS_GRN3", "name": "Possibility Storm - Guilds of Ravnica #03", "goal": "win", "goalText": "Win", "turns": 1,
                 "difficulty": "Uncommon", "description": "Win this turn.\nYour opponent has no cards in hand.", "url": "https://www.possibilitystorm.com/...",
                 "completed": false, "cards": [ { "name": "Justice Strike" }, { "name": "Boros Guildgate", "set": "GRN" } ] } ] }
```

Each puzzle is a `.pzl` file's `[metadata]`, read as Forge's `Puzzle` reads it:

| Field | |
| --- | --- |
| `id` | The file's name without `.pzl`. `startPuzzle` takes it. |
| `name` | Forge's `Name`, or `Unnamed Puzzle`. |
| `goal` | A code for Forge's goal, by the cases of `Puzzle.addGoalEnforcement`: `win` (win by the end of the turn limit), `survive` (still be in the game when the turn after the limit begins), `destroy` (get the specified permanents off the battlefield), `play` (put the specified permanent onto the battlefield), `control` (gain control of the specified permanents), `winBeforeOpponentsTurn` (win before the opponent's next turn begins). A goal Forge has no case for plays as `win`, and is `win`. |
| `goalText` | Forge's own words for the goal (`Goal`), to show. |
| `turns` | Forge's turn limit (`Turns`): the turn number on which the goal's deadline falls, as Forge's goal card says it. |
| `difficulty` | Forge's `Difficulty` (`Common`, `Uncommon`, `Rare`, `Mythic`, `Special`), absent when the file has none. |
| `description` | Forge's `Description`, with its line breaks as `\n`; absent when the file has none. |
| `url` | Where the puzzle comes from, when the file says. |
| `humanControl` | `true` for a puzzle Forge's AI doesn't play: the player makes every decision for the opponent too (Forge's `HumanControl`). |
| `completed` | Forge has saved the puzzle as solved (a `.complete` file in Forge's user `puzzle` folder, as Forge's own puzzle mode keeps it). |
| `cards` | Up to six cards the puzzle's `[state]` names, each `{ name, set? }` (`set` when the file asks for an edition with `Set:`), for the app to show as the puzzle's art: your hand first, then your battlefield and command zone, then the opponent's battlefield and command zone, each name once. Tokens and basic lands are left out. Absent when there are none. Read from the file as Forge's `GameState` reads it; Forge still sets up the board. |

The list is in Forge's order: unsolved puzzles first, then by name.

App → adapter:

```json
{ "t": "startPuzzle", "puzzle": "PS_GRN3" }
```

The adapter starts the puzzle as Forge's own puzzle mode does (`PuzzleScreen`): you in seat 0 and Forge's AI in seat 1, with empty decks and no opening hands, in one game of Forge's `Puzzle` game type. As the game starts, Forge's `Puzzle` puts its board in place and adds its goal: a `Puzzle Goal` effect in your command zone that wins or loses the game when the goal is met or missed. Forge decides the result. There is no mulligan, and you take the first turn as the puzzle sets it. A win is saved as solved, as Forge saves it, and the next `puzzles` says `completed`. An unknown id gets `setupFailed`.

In the game state, `game.puzzle` is the puzzle the game plays, with the fields above, and absent in any other game. The app shows its goal from these fields; the goal card in the command zone has Forge's text for it.

## Limited events

Forge's Sealed, booster drafts and Winston drafts. Forge keeps each event as a deck group in its decks folder (`decks/sealed/`, `decks/draft/`, `decks/winston/`): the player's deck and the AI players' decks. Events made here show in Forge's own client and the other way round. The player's deck holds the whole pool: the deck in `Main` (and a commander draft's commander in `Commander`), the rest in `Sideboard`.

Making one:

```json
{ "t": "startLimited", "kind": "booster", "pool": "Block" }
```

`kind` is `sealed`, `booster` or `winston`; `pool` is Forge's pool type (`LimitedPoolType`): `Full`, `Block`, `Prerelease` (Sealed only), `FantasyBlock`, `Custom` (Forge's cubes and custom drafts), `Chaos` (drafts only) or `Import` (a cube from CubeCobra). Forge's own setup then runs, and asks its questions as setup `ask` messages: which block, which packs, which cube; `block`, when given, answers the question of which block by its name (`"block": "Magic 2015 Prerelease"`), and the rest are asked; a cube's CubeCobra id comes as `kind: "input"`, which takes a text answer. A Commander draft is a booster draft of a Commander set (Commander Legends, Baldur's Gate), chosen under `Block`. Sealed makes the event at once; Forge builds seven AI decks from pools of their own. A draft sends each pick:

```json
{ "type": "draft", "key": "draft", "draft": "booster", "product": "Core Set 2020 (M20)", "round": 1, "rounds": 3, "pick": 4, "pass": "left", "players": 8,
  "pack": [ { "i": 0, "name": "Shock", "set": "M20", "img": "c:Shock|M20|1", "type": "Instant", "cost": "{R}", "mv": 1, ... } ],
  "picked": { "Commander": [], "Main": [], "Sideboard": [ { "name": "Pacifism", "count": 1, ... } ] } }
```

and the player answers `{ "t": "draftPick", "i": 2 }`. Forge's AI drafters pick in between, as in Forge. `pass` is the way this round's packs go, `left` or `right`, as Forge passes them (left in the first and third rounds, right in the second); `players` is the number of drafters, the player included. `log` is the draft's log so far, oldest first: Forge's own lines for what the draft-matters cards (Conspiracy) did, such as reveals, cards removed and extra picks; it is shown, not read. `notes` is what the player has noted with those cards, `{ "Paliano Vanguard": ["Elf"] }`. Each drafter's notes are kept in their deck when the draft ends, and saving the deck keeps them, as in Forge, because cards such as Paliano, the High City read them in games. Forge's questions during the draft (Cogwork Librarian, Whispergear Sneak and the like) come as setup questions. In a Winston draft (`"draft": "winston"`), `pack` is the pile the player looks at, with `pile`, `piles` and `deckLeft`, and the answer is `{ "t": "draftPick", "take": true }` to take it or `false` to pass; passing the last pile takes the top card of the deck. A pick that isn't one of the pack's gets the same message again with `error`. `cancelSetup` stops a draft. When the event is made, the adapter sends `limitedEvent` with `"new": true`, and `limitedEvents`. A setup that was cancelled gets `error` with code `setupCancelled`; one that failed, `setupFailed`.

What a draft can be: a seat's connection sendsWhat a lobby can choose: the app sends `{ "t": "draftChoices" }` and gets, on that connection,

```json
{ "type": "draftChoices",
  "blocks": [ { "name": "Amonkhet", "packs": 3, "date": "2017-07-14", "kind": "EXPANSION", "icon": "akh",
                "sets": [ { "code": "HOU", "name": "Hour of Devastation", "icon": "hou" }, { "code": "AKH", "name": "Amonkhet", "icon": "akh" } ],
                "combos": [ "HOU/HOU/HOU", "HOU/HOU/AKH", "HOU/AKH/AKH", "AKH/HOU/HOU", "AKH/AKH/HOU", "AKH/AKH/AKH" ] },
              { "name": "Bloomburrow", "packs": 3, "date": "2024-08-02", "kind": "EXPANSION", "icon": "blb", "setPicks": "NEVER",
                "sets": [ { "code": "BLB", "name": "Bloomburrow", "icon": "blb" } ] } ],
  "fantasy": [ ... ],
  "cubes": [ { "name": "Vintage Cube", "packs": 3, "players": 8, "singleton": true } ],
  "chaos": [ { "name": "Ravnica", "tag": "RAV" } ],
  "lastCube": "thepaupercube" }
```

`blocks` and `fantasy` are the blocks and sets Forge's Block and Fantasy block questions list (those with booster drafts; Conspiracy's left out): `packs`, how many each drafter opens; `sets`, the set codes Forge offers for the packs, in its order (a meta set's `name` is its code); `combos`, Forge's set combinations when it offers them (three packs from two or three sets), else each pack's set is chosen from `sets`; `date`, the newest set's release date; `kind`, the first set's edition type (Forge's `CardEdition.Type`: `EXPANSION`, `CORE`, `DRAFT`, `REPRINT`, `ONLINE`...); `icon`, its Scryfall set code, for the set symbol; `pack`, the URL of a picture of that set's booster, on the block and on each set, left out where Forge has none (see `GET /img`); `setPicks`, a single set's own `DoublePick` rule. `cubes` are Forge's cubes and custom drafts, by name; `chaos` its chaos themes, in Forge's order; `lastCube` the last CubeCobra id Forge imported.

The events:

```json
{ "t": "limitedEvents" }
{ "type": "limitedEvents", "events": [ { "kind": "draft", "name": "Core Set 2020 (M20) 2026-11-26 21.21", "opponents": 7, "deck": 40, "pool": 62, "sets": ["M20"], "product": "Core Set 2020 (M20)", "problem": "..." } ] }
{ "t": "getLimited", "kind": "draft", "name": "Core Set 2020 (M20) 2026-11-26 21.21" }
{ "type": "limitedEvent", "kind": "draft", "name": "...", "sections": { "Commander": [], "Main": [ ... ], "Sideboard": [ ... ] },
  "opponents": [ { "name": "...", "colors": "WG" } ], "problem": "..." }
```

`kind` is the event's folder: `sealed`, `draft` or `winston` (and `questDraft` for the current quest's tournament deck, see [Quest](#quest)). `sets` are the edition codes of the pool's cards, basic lands aside, in order; `product` is what Forge opened or drafted it from (its product name, kept as the player's deck's `limitedProduct` tag), absent for events made before version 16. A seat's deck in `start` can be an event's player deck, `limited:<kind>/<event name>`: its main deck (and commander). `problem` is Forge's limited deck rules' complaint about the player's deck, when it has one (fewer than 40 cards). `commander: true` marks a deck with a commander. `mainMin` is the fewest cards the main deck may have under the event's rules (Forge's deck format: 40, or 59 for a Commander draft). A Commander draft (an edition Forge drafts as Commander, such as Commander Legends) has `commanderDraft: true` and `commanders`, the cards it may take as commander, as Forge's CommanderDraftDeckBuilder gathers them: the pool's cards that can be commanders, then the free ones (`free: true`: the free commander of each edition the pool comes from, such as Commander Legends' The Prismatic Piper, when the pool lacks it; Forge's `DeckFormat.getFreeCommanders`). A card with `partner: true` may take a second commander from `partners`, the ones it can be paired with under Forge's Commander draft rule (`CardRules.canBePartnerCommanders`, with the partnership some editions imply for monocoloured commanders). A free commander may be the commander without being in the pool, and never goes in the main deck; such an event's games and deck checks follow Forge's Commander draft rules even before a commander is chosen. Saving the deck:

```json
{ "t": "saveLimited", "kind": "draft", "name": "...", "main": [ { "name": "Shock", "count": 2 }, { "name": "Mountain", "count": 8 } ], "commander": [] }
```

The deck may take each card as many times as the pool has it, and any number of basic lands (Plains, Island, Swamp, Mountain, Forest, Wastes), as Forge's limited deck editor allows; the rest of the pool goes to the sideboard. Each card keeps its printing from the pool. The adapter answers with `limitedEvent` and `limitedEvents`, or `error` with code `limitedFailed`. `{ "t": "deleteLimited", "kind", "name" }` deletes an event, Forge's copy with it.

Playing:

```json
{ "t": "playLimited", "kind": "draft", "name": "...", "opponent": 2 }
{ "t": "playLimited", "kind": "draft", "name": "...", "rounds": 3 }
```

As Forge's GauntletMini plays an event: one game, against the AI deck `opponent` (0-based) or a random one without it; or a run of `rounds` games against the AI decks in order, never one twice. Forge plays them as Draft, Sealed or Winston games (a deck with a commander as a commander draft, with Commander's rules). Without `allowIllegal`, a deck Forge's limited rules refuse gets `illegalDeck`. The adapter sends the run to every connection, and again after each game:

```json
{ "type": "limitedRun", "key": "limitedRun", "kind": "draft", "event": "...", "round": 1, "rounds": 3, "wins": 0, "losses": 1, "opponent": 0, "opponents": [0, 1, 2], "played": true, "over": false }
```

`played` is true once the round's game has ended; a draw counts as neither a win nor a loss. `{ "t": "limitedNext" }` starts the next round, and `{ "t": "limitedQuit" }` ends the run; any other game started ends it too.

## Table drafts

A booster draft with other drafters at the table, as Forge's network draft runs one (its `BoosterDraftHost`). Forge's side is the adapter's: the setup (Forge's own questions), Forge's `BoosterDraft` as the table's pod (`ForgePod`: the packs, the picks and Forge's AI drafters), and the events it saves (`TableDraftRunner`). The table is the app's: its seats, the pick clock, grace for a dropped connection and what each drafter sees.

A seat's connection starts one:

```json
{ "t": "startTableDraft", "pool": "Block", "seats": [ { "seat": 0 }, { "ai": true }, { "seat": 1 }, { "seat": 2, "joinsLater": true, "build": true, "data": { } } ],
  "names": { "0": "Ann", "1": "Sam" }, "here": [0, 1],
  "setup": { "product": "Amonkhet", "packs": ["AKH", "AKH", "HOU"], "picks": "SET", "pickSeconds": 60, "graceSeconds": 120 } }
```

`pool` is Forge's pool type, as in `startLimited` (not `Prerelease`). `seats` is the table in passing order, two to eight places (Forge's most): each a lobby seat of the app's (`seat`) or Forge's AI drafter (`ai: true`). `here` are the lobby seats with someone on them; a seat not here must say `joinsLater: true`. `build: true` has Forge build the seat's main deck from its picks when the draft ends, as it builds a Sealed deck from a pool (`SealedDeckBuilder`); the rest stay in its sideboard. `data` is the app's own, as on a start's seat. `names` are the names the other drafters see, by lobby seat. A table that can't be seated gets `setupFailed` with the reason. Without `seats`, the drafters are `here`, Forge asks how many drafters, and they are spread at random among Forge's AI.

`setup` answers Forge's setup questions, so the draft starts without asking any:

- `product`: what the pool's question offers, by the name it offers it under: a block's or set's `name` for `Block` and `FantasyBlock`, a cube's `name` for `Custom`, a chaos theme's `name` for `Chaos`, and a CubeCobra cube's id for `Import`. Left out for `Full` (every card), which asks nothing.
- `packs`: for a block of more than one set, each pack's set code in the order they are opened, one of the block's `combos` when it has them. Left out, Forge's first.
- `picks`: how many cards from each pack, Forge's `DoublePick`: `NEVER` (one), `FIRST_PICK` (two from your first pack of each round), `ALWAYS` (two from every pack), or `SET` (the set's own rule at this table's size; the default).
- `pickSeconds` and `graceSeconds`: the pick timer, and the grace for a drafter whose connection drops; seconds, 0 for none, an hour at most; 60 and 120 when left out. The adapter passes them on; the app keeps the clock.

The adapter answers Forge's own questions (`BoosterDraft.generateProduct`) with these, in the order Forge asks them (`DraftPlan`). A choice Forge doesn't offer, a question `setup` doesn't answer, or Forge's own message (no custom drafts found, a cube that didn't import) gets `setupFailed` with the reason. Without `setup`, Forge asks its questions as setup `ask` messages on the connection that started it: the pool's own, then how many cards from each pack, then the pick timer and the grace.

Conspiracy's sets are left out, as in Forge's network draft, and Conspiracy's draft-matters cards (those with draft actions, such as Cogwork Librarian) are taken out of every pack as its round opens.

When the pod is ready, the app's own connection gets `tableDraftReady`: its `id`, each pod seat's lobby seat (`seats`, -1 for Forge's AI), `names`, `product`, `pickSeconds`, `graceSeconds`, `joining` (the seats that join once the draft starts, by lobby seat, each with its `data`) and the pod's `view`. The app drives the pod with calls on its own connection, each answered with the pod's `view`:

| Call | Effect |
| --- | --- |
| `podAdvance` with `id` | Opens the next round's packs where they are due and lets Forge's AI drafters pick; `over` once the draft is done. |
| `podPick` with `id`, `seat` (the pod seat), `index` | That seat picks the card at `index` of the pack in front of it. |
| `podStop` with `id` | Stops the draft. |

The `view` lists each pod seat's `queue` of packs, the `pack` at its head with each card as the deck editor shows it (with Oracle `text` and, for a creature, `pt`), what it has `picked`, and the `round`, `rounds` and passing order.

When the draft is over, the adapter saves each drafter's picks as an event of its own, named for them (kind `draft`, with the AI drafters' decks as its opponents), and sends the app's connection `tableDraftDone` with the `events` by lobby seat. The deck list then lists the drafted decks first, source `Table draft`, format `draft`, ids `table:<lobby seat>`. A game between them is a `start` whose `mode` is `draft` (Forge's Draft rules) or `commanderDraft` (Forge's Commander draft rules), each seat with its `table:<seat>` deck. `cancelSetup` stops the draft (`setupCancelled`).

What a draft can be: a seat's connection sends `{ "t": "draftChoices" }` and gets, on that connection, the `draftChoices` described in [Limited events](#limited-events).

## Gauntlets

Forge's Gauntlet and Commander Gauntlet (GameType `Gauntlet` and `CommanderGauntlet`): the player's deck against a run of Forge AI opponents, one round each, a match per round. Losing a round's match ends the gauntlet. The adapter keeps gauntlets in Forge's own files, through Forge's `GauntletIO`: the player's saved gauntlets are the `.dat` files in Forge's gauntlet folder (`gauntlet/` in Forge's data folder), so a gauntlet started here shows in Forge and Forge's here. Forge's contests are the `LOCKED_` files in Forge's `res/defaults/gauntlet`. Forge has no screen that starts its Tournament mode.

App → adapter:

```json
{ "t": "listGauntlets" }
```

Adapter → app:

```json
{ "type": "gauntlets",
  "saved": [{ "name": "Quick_1", "title": "Quick_1", "kind": "gauntlet", "deck": "Infect", "completed": 1, "rounds": 3, "timestamp": "11-26-26, 21:38",
              "events": [{ "name": "Abzan Siege", "won": 2, "lost": 1 }, { "name": "Spellweaver" }, { "name": "" }] }],
  "contests": [{ "name": "LOCKED_DotP Preconstructed", "title": "DotP Preconstructed", "kind": "gauntlet", "completed": 0, "rounds": 9, "events": [ ... ] }],
  "deckTypes": { "gauntlet": ["CUSTOM_DECK", "PRECONSTRUCTED_DECK", "..."], "commander": ["COMMANDER_DECK", "PRECON_COMMANDER_DECK", "RANDOM_COMMANDER_DECK"] },
  "gamesPerMatch": 3, "minOpponents": 3, "maxOpponents": 50 }
```

Each gauntlet has its file's `name`; `title` without Forge's `LOCKED_` prefix; `kind`, `gauntlet` or `commander`; `deck`, the name of the player's deck, absent when it has none; `completed`, the rounds won; `rounds`; Forge's `timestamp`; and `events`, the opponents in order. An event's `name` is Forge's, or the deck's name where Forge left it blank, and may still be empty. A round played to the end of its match has `won` and `lost`, its games. `deckTypes` are Forge's `DeckType` names its quick gauntlet offers for opponents' decks: `CUSTOM_DECK`, `PRECONSTRUCTED_DECK`, `QUEST_OPPONENT_DECK`, `COLOR_DECK`, `STANDARD_COLOR_DECK`, `MODERN_COLOR_DECK`, `THEME_DECK`, and the archetype decks `STANDARD_CARDGEN_DECK`, `PIONEER_CARDGEN_DECK`, `HISTORIC_CARDGEN_DECK`, `MODERN_CARDGEN_DECK`, `LEGACY_CARDGEN_DECK`, `VINTAGE_CARDGEN_DECK` and `PAUPER_CARDGEN_DECK` when Forge's deck generation matrix is loaded. `gamesPerMatch` is Forge's own preference (Matches per game).

A new gauntlet, saved by Forge at once:

```json
{ "t": "startGauntlet", "kind": "quick", "deck": "mine:Infect", "opponents": 3, "deckTypes": ["PRECONSTRUCTED_DECK"], "gamesPerMatch": 3 }
{ "t": "startGauntlet", "kind": "commander", "deck": "commander:Abzan Armor [TDC] [2025]", "opponents": 3, "deckTypes": ["PRECON_COMMANDER_DECK"] }
{ "t": "startGauntlet", "kind": "custom", "commander": false, "deck": "mine:Swarm", "decks": ["mine:Infect", "precon:Air Forces", "precon:Abzan Siege"] }
{ "t": "startGauntlet", "kind": "contest", "deck": "mine:Swarm", "contest": "LOCKED_DotP Preconstructed" }
```

| Field | Meaning |
| --- | --- |
| `kind` | `quick`: a quick gauntlet (`GauntletUtil.createQuickGauntlet`), named `Quick_1`, `Quick_2`... `commander`: a quick Commander gauntlet (`createCommanderGauntlet`), `Commander_1`... `custom`: a deck chosen for each opponent, as Forge's custom gauntlet and custom Commander gauntlet make it (forge-gui-mobile `NewGauntletScreen.createCustomGauntlet`), `Custom_1`... `contest`: a copy of one of Forge's contests, named for it (`DotP Preconstructed_1`). |
| `deck` | The player's deck, a deck id from `decks`. A Commander gauntlet's deck must keep to Commander's deck rules (`illegalDeck` otherwise). |
| `opponents` | Quick gauntlets: 3 to 50, as Forge's new-gauntlet screen allows. Forge skips a deck type that finds no deck, so a gauntlet may have fewer. |
| `commander` | Custom gauntlets: `true` for a custom Commander gauntlet. |
| `decks` | Custom gauntlets: the opponents' decks in round order, 3 to 50 deck ids from `decks`. Each round's event is named after its deck. In a Commander gauntlet each must keep to Commander's deck rules (`illegalDeck` otherwise). |
| `deckTypes` | Quick gauntlets: at least one of `gauntlets.deckTypes` for the kind. Forge picks each opponent's type at random from these. |
| `contest` | Contests: the contest's `name` or `title`. |
| `gamesPerMatch` | Optional: 1, 3 or 5 games in each round's match. Without it, Forge's preference. |

Then the first round starts as a game does: `started`, `seats` and the game. The player is the first seat and the round's opponent Forge's AI, as `GauntletData.startRound` seats them, under GameType `Gauntlet` (`CommanderGauntlet`, with Commander applied, for a Commander gauntlet).

To go on with a gauntlet:

```json
{ "t": "playGauntlet", "name": "Quick_1" }
```

After a game whose round's match isn't over, this starts the match's next game, as Forge's Continue does (`HostedMatch.continueMatch`): Forge's match decides who plays first, and the seats are the ones the match started with. Otherwise it loads the saved gauntlet and starts the round after its last completed one. A saved gauntlet with no deck of the player's takes `deck` (a deck id) and keeps it, as Forge asks for one. `gamesPerMatch` is as in `startGauntlet`; without it, the run keeps the one it started with.

As each game of a gauntlet starts, and again when it ends, the first seat gets `gauntlet` (key `gauntlet`), with the game's `gameNo`:

```json
{ "type": "gauntlet", "key": "gauntlet", "gameNo": 6, "name": "Quick_1", "title": "Quick_1", "kind": "gauntlet", "deck": "Infect",
  "completed": 1, "rounds": 3, "round": 0, "gamesPerMatch": 3, "games": { "won": 2, "lost": 1 }, "outcome": "nextRound",
  "events": [{ "name": "Abzan Siege", "won": 2, "lost": 1 }, { "name": "Spellweaver" }, { "name": "" }] }
```

The fields of a saved gauntlet, and `round`, the round this game was in (from 0); `games`, the round's games won and lost so far; and after the game, `outcome`, what Forge's gauntlet does next (`GauntletWinLoseController`):

| `outcome` | Meaning |
| --- | --- |
| `nextGame` | The round's match isn't over. `playGauntlet` starts its next game. Nothing is saved: Forge saves a gauntlet only at the end of a match. |
| `nextRound` | The round is won and the gauntlet saved, with the round's record. `playGauntlet` starts the next round. |
| `complete` | The last round is won. |
| `failed` | The round's match is lost. |

At `complete` and `failed` the gauntlet ends: a quick gauntlet's file is deleted, and any other is reset to its first round, as Forge does. The message shows the records as they were before.

```json
{ "t": "quitGauntlet" }
```

Leaves the gauntlet after a game. After `nextGame`, it resets the gauntlet to its first round, as Forge's Quit between the games of a match does. A game of a gauntlet cut off by starting another game isn't counted.

```json
{ "t": "renameGauntlet", "name": "Quick_1", "to": "Burn tour" }
```

Renames a saved gauntlet, as Forge's load screen's Rename does (`LoadGauntletScreen.renameGauntlet`, `GauntletData.rename`), and replies with `gauntlets`. The adapter keeps letters, digits, `-`, `_` and spaces of `to` (Forge's `QuestUtil.cleanString`). An empty name, a name another saved gauntlet has in any case (its own included, so a change of case alone), or Forge's `LOCKED_` prefix gets `gauntletFailed`. The same name changes nothing. A renamed quick gauntlet is no longer deleted when it ends, as in Forge, since Forge goes by the `Quick_` prefix. Renaming the gauntlet being played renames it in place, so `playGauntlet` goes on with it under its new name.

```json
{ "t": "deleteGauntlet", "name": "Quick_1" }
```

Deletes a saved gauntlet's file, as Forge's Delete does, and replies with `gauntlets`. A name that isn't a saved gauntlet gets `{ "type": "error", "code": "gauntletFailed", "message": "..." }`, as does a list Forge's files can't give. A gauntlet that can't start gets `setupFailed`.

The adapter's Java runtime must open `java.base`'s `java.util`, `java.lang`, `java.lang.reflect` and `java.text` packages to Forge (`--add-opens`), as Forge's own launchers do, for XStream to read and write gauntlet files: `.mvn/jvm.config`. An app that starts the adapter's jar itself passes the same options.

## Quest

Forge's Quest mode (`Quest.java`), run by Forge's own quest code (`FModel.getQuest()`, `QuestUtil`, `QuestWinLoseController`, `QuestTournamentController`) on Forge's quest saves (`quest/saves/` in Forge's data folder), so a quest started here shows in Forge and the other way round. Opening a quest makes it Forge's current one (`CURRENT_QUEST` in Forge's quest preferences). Forge's dialogs during quest work (which booster, which set to unlock, a confirmation) come as setup `ask` messages, and the cards Forge shows outside a game (a booster bought, a tournament's prizes) as `questCards`:

```json
{ "type": "questCards", "title": "Streets of New Capenna Draft Booster Pack", "message": "You have found the following cards inside:", "cards": [ { "name": "Shock", "set": "SNC", "count": 1, ... } ] }
```

A refusal is an `error` with one of these codes: `noQuest` (no quest is loaded), `questName` (a new quest's name is empty or taken), `questNoDeck` (no quest deck chosen), `questCredits` (not enough credits), `questNoMatch` (no tournament match left), `illegalDeck` (Forge's quest deck rules refuse the deck; send again with `allowIllegal`), or `questFailed`.

### The quests

```json
{ "t": "quests" }
{ "type": "quests", "current": "My quest",
  "quests": [ { "name": "My quest", "mode": "fantasy", "commander": false, "difficulty": 0, "wins": 3, "losses": 1, "credits": 410, "rank": "Level 1 - Mana Mage" } ] }
{ "t": "questLoad", "name": "My quest" }
{ "t": "questDelete", "name": "My quest" }
```

`difficulty` is Forge's index: 0 easy, 1 medium, 2 hard, 3 expert. A quest Forge can't read has `problem` instead of its figures. `questLoad` answers with `quest`; `questDelete` deletes the save and its backup, and answers with `quests` and `quest`.

### A new quest

`questOptions` lists what Forge's New Quest screen offers:

```json
{ "type": "questOptions", "worlds": [ { "name": "Main world" }, { "name": "Random Standard", "format": true } ], "defaultWorld": "Main world",
  "formats": ["Standard", "Modern", ...], "precons": ["Abzan Siege", ...],
  "decks": { "DraftDeck": ["..."], "SealedDeck": ["..."], "Cube": ["..."] } }
```

A world with `format` sets the starting pool's format itself. `precons` are Forge's quest starter decks that need no wins. `decks` are the player's drafts and sealed pools and Forge's cubes, for a pool taken from one.

```json
{ "t": "questNew", "name": "My quest", "difficulty": 0, "mode": "fantasy", "commander": false, "world": "Main world",
  "pool": "Sanctioned", "format": "Modern", "distribution": "balanced", "colors": ["R", "G"], "boosters": 10,
  "artifacts": true, "completeSet": false, "duplicates": false,
  "prizes": "Casual", "prizeSets": ["M20"], "unlocks": true }
```

- `mode`: `classic` or `fantasy` (Fantasy has life, challenges, pets and the bazaar). `commander`: a Commander quest.
- `pool`: Forge's starting pool, `Complete`, `Sanctioned` (with `format`), `Casual` (with `sets`, set codes; none for every set), `Precon` (with `precon`), `DraftDeck`, `SealedDeck` or `Cube` (with `deck`).
- `distribution`: how Forge deals the pool, `balanced` (with `colors`, any of `W U B R G C`), `surprise`, `random` or `boosters` (with `boosters`, 1 to 99).
- `prizes`: absent for the same as the starting pool, or `Complete`, `Sanctioned` (with `prizeFormat`) or `Casual` (with `prizeSets`). `unlocks` allows unlocking sets.

Forge cleans the name as its own screen does (letters, digits, spaces, `-` and `_`). The adapter answers with `quest` and `quests`.

### The hub

```json
{ "t": "quest" }
{ "type": "quest", "key": "quest", "active": true, "name": "My quest", "rank": "Level 0 - Confused Wizard", "level": 0,
  "mode": "fantasy", "commander": false, "difficulty": 0, "credits": 235, "life": 15, "wins": 0, "losses": 1, "streak": 0, "bestStreak": 0,
  "world": "Main world", "format": "...", "challengeIn": 20, "unlockTokens": 0, "canUnlock": false, "draftTokens": 0, "places": [0, 0, 0, 0],
  "deck": "Blue", "decks": [ { "name": "Blue", "cards": 41, "commander": "...", "problem": "..." } ], "matchLength": 3,
  "loadout": { "plantOwned": true, "plant": true, "pets": ["Wolf"], "pet": "Wolf", "matchLengths": [1, 3], "zeppelin": 1 },
  "duels": [ { "i": 0, "title": "Cow", "opponent": "...", "difficulty": "easy", "description": "...", "opponentDeck": "Cow 1", "random": true } ],
  "challenges": [ { "id": "...", "title": "...", "difficulty": "hard", "description": "...", "credits": 500, "aiLife": 20, "humanLife": 10,
                    "ownDeck": "...", "repeatable": true, "persistent": true, "rewards": ["..."] } ] }
```

`active` is false, and nothing else is sent, when no quest is loaded. `challengeIn` is the wins until the next challenge (0: one is ready). `places` counts the tournaments finished first to fourth. `problem` on a deck is Forge's quest deck rules' complaint (`QuestUtil.getDeckConformanceProblemsBeforeGame`). `loadout` and `challenges` are Fantasy mode's: `plant` and `pet` are the pets that start each match, `matchLengths` the match lengths the charms allow, `zeppelin` the zeppelin's level (1: it can fly). Forge offers new duels each time the hub is sent (a random opponent among them); a duel is played by its place in the last list sent. `difficulty` is Forge's `QuestEventDifficulty` in lower case.

```json
{ "t": "questLoadout", "plant": true, "pet": "Wolf", "matchLength": 1 }
{ "t": "questZeppelin" }
{ "t": "questUnlock" }
{ "t": "questTravel" }
```

Each field of `questLoadout` is optional; `pet` null summons none. `questZeppelin` gives new challenges until the next match. `questUnlock` and `questTravel` run Forge's own unlocking and travelling, whose questions come as setup `ask` messages. Each answers with `quest`.

### Quest decks

```json
{ "t": "questDeck", "name": "Blue" }
{ "type": "questDeck", "name": "Blue", "sections": { "Main": [ ... ], "Sideboard": [ ... ], "Commander": [ ... ] }, "problem": "...",
  "commander": false, "pool": [ { "name": "Shock", "set": "M20", "count": 2, ... } ] }
{ "t": "questSaveDeck", "name": "Blue", "oldName": "Blue", "main": [ { "name": "Shock", "count": 2 } ], "sideboard": [], "commander": [] }
{ "t": "questDeleteDeck", "name": "Blue" }
{ "t": "questSelectDeck", "name": "Blue" }
```

`questDeck` without `name` is a new deck. `pool` is the player's whole collection, one entry per printing, with how many are owned. A deck may hold each card as many times as the player owns it, across its sections, and any number of basic lands, as Forge's quest deck editor allows (its Add Basic Lands). Each card keeps a printing the player owns; a basic land the player doesn't own comes from one of the quest's land sets. `oldName` renames. Saving makes the deck the one the quest plays, as Forge's editor does, and answers with `questDeck` and `quest`. `questSelectDeck` chooses the deck the duels play.

### The spell shop

```json
{ "t": "questShop" }
{ "type": "questShop", "credits": 235, "sellPercent": 20, "sellLimit": 1000,
  "shop": [ { "key": "card|Shock|M20|1", "kind": "card", "name": "Shock", "set": "M20", "count": 1, "price": 6, ... },
            { "key": "booster|Streets of New Capenna Draft Booster Pack|SNC", "kind": "booster", "name": "...", "set": "SNC", "description": "...", "count": 1, "price": 395 } ],
  "owned": [ { "key": "card|Island|ZEN|2", "kind": "card", "name": "Island", "count": 12, "price": 1, "decks": 1, "new": true, ... } ] }
{ "t": "questBuy", "items": [ { "key": "card|Shock|M20|1", "count": 1 } ] }
{ "t": "questSell", "items": [ { "key": "card|Island|ZEN|2", "count": 4 } ] }
{ "t": "questSellExtras" }
```

Forge prices everything (`QuestSpellShop`). `kind` is `card`, `booster`, `tournament`, `fatpack`, `box` or `precon`. A booster's `image` is the URL of its wrapper's picture, left out where Forge has none; Forge has no pictures of its other products. An owned card's `price` is what the shop pays for it; `decks` is how many quest decks use it, `new` that it was won or bought since the last match began. Buying a sealed product opens it, and its cards come as `questCards`; buying a deck adds it to the quest's decks. `questSellExtras` sells every card beyond a playset (`QuestSpellShop.sellExtras`). Each answers with `questShop` and `quest`, or `questCredits`.

### The bazaar

```json
{ "t": "questBazaar" }
{ "type": "questBazaar", "credits": 235, "life": 15,
  "stalls": [ { "name": "Nursery", "title": "Force of Nature Nursery", "fluff": "...", "items": [ { "i": 0, "name": "Plant", "description": "...", "price": 100 } ] } ] }
{ "t": "questBazaarBuy", "stall": "Nursery", "i": 0, "name": "Plant" }
```

Fantasy mode only. Each stall lists what Forge sells there now. Buying answers with `questBazaar` and `quest`.

### Duels and challenges

```json
{ "t": "questPlay", "kind": "duel", "i": 1, "title": "Cow" }
{ "t": "questPlay", "kind": "challenge", "id": "..." }
```

As Forge's `QuestUtil.startGame` starts them: the quest's deck (or a challenge's own), checked by Forge's quest deck rules unless `allowIllegal`; Forge's AI with the event's deck, name and AI profile; Forge's Quest game type, with Commander's rules in a Commander quest; the player's life from the quest (Fantasy mode's 15, the Elixir of Life, a challenge's own, the zeppelin's 3), the plant and pet in play, the event's cards in play, and the quest's match length and ante. Forge plays the match as several games (best of three unless a charm changes it). After each game, after `gameover`:

```json
{ "type": "questResult", "key": "questResult", "gameNo": 4, "kind": "duel", "title": "Cow", "opponent": "Cow",
  "won": false, "matchOver": true, "matchWon": false, "games": 2, "canContinue": false, "credits": 114,
  "messages": [ { "title": "Gameplay Results", "text": "You lose! You have lost 15 credits." } ],
  "cards": [ { "title": "Bonus booster pack from the \"Standard\" format!", "cards": [ ... ] } ] }
```

`messages` and `cards` are what Forge's quest win/lose screen shows (`QuestWinLoseController`): the credits and their reasons, the cards won (ante, a random rare, a booster, a challenge's prizes). Once the match is over the adapter records the win or loss as Forge does when its win/lose screen is closed. A booster's format or set is asked as a setup `ask` before `questResult` comes. While the match goes on (`canContinue`):

```json
{ "t": "questContinue" }
{ "t": "questQuit" }
```

`questContinue` plays the match's next game: the seats get `started` again under the same `gameNo`, and the game as usual. `questQuit` gives the match up, which Forge counts as a lost match; the adapter answers with `quest`.

### Quest Draft tournaments

```json
{ "t": "questDrafts" }
{ "type": "questDrafts", "mode": "active", "credits": 1900, "tokens": 0, "places": [0, 0, 0, 0],
  "events": [ { "i": 0, "title": "...", "fee": 1777, "block": "...", "age": 15, "boosters": "M20 | M20 | M20", "canAfford": true } ],
  "current": { "title": "...", "started": true, "matchesLeft": true, "nextRound": 1, "placement": 2, "deck": 40, "problem": "...",
               "standings": [ { "who": "you", "name": "Human" }, { "who": "ai", "name": "Ann" }, ..., { "who": "undetermined" } ] } }
```

`mode` is Forge's tournament screen's: `empty` (none offered), `select` (choose one to enter), `prepare` (drafted; build the deck, then start) or `active` (playing). `standings` are Forge's fifteen places: the eight players in their first-round pairs (0 against 1, 2 against 3...), then the four first-round winners, the two finalists and the winner. `placement` (1 to 4) comes once the player has no match left.

```json
{ "t": "questDraftJoin", "i": 0 }
{ "t": "questDraftStart" }
{ "t": "questDraftNext" }
{ "t": "questDraftLeave" }
{ "t": "questSpendToken" }
```

- `questDraftJoin`: Forge takes the fee and the draft runs as a booster draft does (`draft` and `draftPick`, as in [Limited events](#limited-events)), against seven AI drafters. `cancelSetup` stops it and gives the fee back. When it ends, the adapter sends `limitedEvent` with `kind` `questDraft` and `new` true; build the deck with `getLimited` and `saveLimited` and that kind (the pool's cards and any basic lands).
- `questDraftStart` starts the tournament once Forge's limited deck rules accept the deck.
- `questDraftNext` plays the player's next match: matches between two AI players before it are decided by Forge's simulation (`QuestDraftUtils.injectRandomMatchOutcome`), as Forge's mobile client decides them. The match is Forge's Quest Draft game type, best of three. After each game, `questResult` with `draft` true and `matchesLeft`; the match's winner takes the place in the bracket. `questQuit` mid-match forfeits it to the opponent.
- `questDraftLeave` leaves the tournament, or collects its prizes once it is over (`QuestTournamentController.endTournamentAndAwardPrizes`): Forge's questions come as setup `ask` messages and the prize cards as `questCards`.
- `questSpendToken` spends a draft token on a tournament of the player's choosing (Forge asks which).

## Planar Conquest

Forge's Planar Conquest, on Forge's own model (`FModel.getConquest()`: ConquestController and ConquestData). Conquests are Forge's saves, a folder each in Forge's `conquest/saves/` (in Forge's user data folder), so a conquest started here shows in Forge's own client and the other way round. What Forge's mobile screens do on top of the model (the map, the rewards after a battle, the Aether, the collection) the adapter does the same way (`Conquest.java`, with the parts that need no Forge objects in `ConquestRules.java`). A request the adapter can't do gets `{ "type": "error", "code": "conquestFailed", "message": "..." }`, Forge's own text where Forge has it. Forge's dialogs (the conquest's name, the confirmations for exiling and retrieving cards, its refusals) come as setup questions (`ask` with `"setup": true`), answered like any other.

Cards are as in the [card list](#the-card-list) (without its `q`, `legal`, `leads` and `alchemy`), with `rarity`, Forge's CardRarity name (`Common`, `Uncommon`, `Rare`, `MythicRare`, `Special`, `BasicLand`).

### Saved conquests

```json
{ "t": "conquests" }
{ "type": "conquests", "conquests": [ { "name": "Test Conquest 2", "progress": "0%", "cards": 41, "shards": 3175, "plane": "Innistrad",
    "commander": { "name": "Olivia Voldaren", "...": "" }, "planeswalker": { "...": "" }, "current": true } ] }
```

`progress` is Forge's share of every plane's events conquered, as its load screen shows it. `current` marks the conquest Forge last played (its `CURRENT_CONQUEST` preference). `{ "t": "loadConquest", "name" }` makes one current, as Forge's load screen does, and answers with `conquest`. `{ "t": "deleteConquest", "name" }` deletes its folder, as Forge's does, and answers with `conquests`.

### A new conquest

As Forge's New Conquest wizard: a plane, a commander from it, a planeswalker for that commander.

```json
{ "t": "conquestPlanes" }
{ "type": "conquestPlanes", "planes": [ { "name": "Innistrad", "label": "Innistrad", "description": "...", "art": [ /* plane cards */ ], "unlocked": true, "current": true } ],
  "emblems": 1, "unlockCost": 5 }
{ "t": "conquestStartCommanders", "plane": "Innistrad" }
{ "type": "conquestStartCommanders", "plane": "Innistrad", "cards": [ /* the plane's commanders */ ] }
{ "t": "conquestStartPlaneswalkers", "plane": "Innistrad", "commander": "Olivia Voldaren", "set": "ISD" }
{ "type": "conquestStartPlaneswalkers", "commander": "Olivia Voldaren", "cards": [ /* Forge's options: planeswalkers within the commander's colour identity */ ] }
{ "t": "newConquest", "plane": "Innistrad", "commander": "Olivia Voldaren", "commanderSet": "ISD", "planeswalker": "Sorin, Lord of Innistrad", "planeswalkerSet": "DKA" }
```

`conquestPlanes` lists the planes a planeswalker can reach (Forge leaves out the unreachable ones, and opens a secret one for a while after the event that unlocks it is won); with a conquest open, each says whether it is `unlocked` and which is `current`, with the conquest's planeswalk `emblems` and the `unlockCost` of the next plane (Forge's first unlock cost, and more for each plane unlocked after the first). `newConquest` asks Forge's name question (`ask`, `kind: "input"`), then makes the conquest as Forge does: the commander's deck generated from the plane's cards, every card of it unlocked, 3000 Aether shards (Forge's preference), and makes it current. The adapter answers with `conquest` and `"new": true`; a name already taken gets `conquestFailed`, and a cancelled name `setupCancelled`.

### The conquest

```json
{ "t": "conquest" }
{ "type": "conquest", "key": "conquest", "name": "Test Conquest 2", "shards": 3175, "emblems": 1, "progress": "0%",
  "planeswalker": { /* card */ },
  "plane": { "name": "Innistrad", "label": "Innistrad", "rows": 3, "cols": 3,
             "regions": [ { "name": "Gavony", "colors": "WG", "art": { /* card */ } } ] },
  "location": { "region": 0, "row": 1, "col": 0 },
  "events": [ { "region": 0, "row": 0, "col": 0, "name": "Human Might", "description": "...", "opponent": "Backwoods Survivalists",
                "variants": ["commander"], "avatar": { /* card */ }, "status": "conquered", "tier": 0, "wins": 1, "losses": 5 } ],
  "commanders": [ { "card": { /* card */ }, "origin": "Innistrad - Stensia", "wins": 1, "losses": 5, "deck": 40, "problem": "...", "selected": true } ],
  "planeswalkers": [ { /* card */ "selected": true } ],
  "chaos": { "wins": 0, "losses": 0, "pending": false },
  "battle": { "event": "Human Might", "opponent": "Backwoods Survivalists", "chaos": false, "over": true },
  "stats": [ "Aether Shards: 3175", "..." ] }
```

`{ "none": true }` when there is no conquest: the adapter opens the one Forge last played when none is open. The plane is regions stacked from the first (the bottom of Forge's map), each `rows` by `cols`; `events` has one entry per square. An event's `status` is how Forge's map shows it: `conquered`, `open` (next to a conquered square, or the plane's first square) or `fog`. `tier` is the highest tier conquered (0 to 3: Forge's common, uncommon, rare and mythic badges), -1 for none. `variants` are Forge's GameTypes the battle plays with, in lower case (`commander`, `planechase`, `vanguard`, `planeswalker`). A commander's `problem` is Forge's complaint about its deck (`DeckFormat.PlanarConquest`), when it has one. `battle` is there while a battle is being played (`over` false) or waits for its end screen's answer (`over` true). `stats` are Forge's statistics lines for the plane, as its statistics screen words them; `{ "t": "conquestStats" }` answers `{ "type": "conquestStats", "plane": [ ... ], "all": [ ... ] }`, the second over every plane. The adapter sends `conquest` again after anything that changes it.

`{ "t": "conquestMove", "region", "row", "col" }` moves the planeswalker as Forge's map does when a square is tapped: along Forge's path through conquered squares, closing the way to a secret plane the last square opened. The `conquest` reply carries `path`, the squares walked, first to last. A square out of reach gets `conquestFailed`.

### Battles

```json
{ "t": "conquestBattle" }
{ "t": "conquestBattle", "chaos": true }
```

Battles the event where the planeswalker stands, at tier 0 as Forge's map does, or the chaos battle the Chaos Wheel brought (`chaos.pending`). Forge's `ConquestController.startBattle` sets the game up as Forge does: the selected commander's deck, the event's deck, its variants (Commander with 10 more life each and commanders in the command zone, or the commander shuffled into the deck; a planar deck from the plane for Planechase; the opponent's avatar for Vanguard; the planeswalkers for Planeswalker), `GameType.PlanarConquest`, one game (a chaos battle is the best of three, against a Quest duelist). The adapter plays it as any game: `started`, `seats`, the game, `gameover`; the player is seat 0. A selected commander whose deck Forge refuses gets `conquestFailed` with Forge's reason. A battle can't start while another is being played.

When a game ends, Forge's conquest result handling runs (`ConquestController.showGameOutcome`, as Forge's conquest win/lose screen calls it): the win or loss is recorded and saved. The adapter then sends the buttons Forge's win/lose screen would show:

```json
{ "type": "conquestResult", "key": "conquestResult", "won": true, "matchOver": true, "chaos": false, "event": "Human Might",
  "actions": [ { "code": "quit", "label": "Great" } ] }
```

`actions` are codes with Forge's labels: `continue` (a chaos battle's next game), `retry` (a lost event) and `quit`. The app answers with `{ "t": "conquestEnd", "action": "quit" }`:

- `continue` plays the match's next game (the seats get `started` again).
- `retry` ends the battle and battles the same event again. (Forge restarts the match; the result is the same.)
- `quit` ends the battle (`ConquestController.finishEvent`) and gives the rewards.

Any other conquest message ends a battle that waits on its end screen as `quit` does. After a battle ends, the adapter sends `{ "type": "conquestResult", "key": "conquestResult", "done": true }` and the rewards, as Forge's map gives them when it opens again:

```json
{ "type": "conquestRewards", "event": "Human Might", "steps": [
  { "kind": "badge", "tier": 0, "emblems": 1 },
  { "kind": "wheel", "outcome": "booster", "rotation": -309.1 },
  { "kind": "booster", "n": 1, "of": 1, "cards": [ { /* card */ "shards": 100 } ] },
  { "kind": "shards", "amount": 100, "duplicates": true } ] }
```

| `kind` | Fields | Meaning |
| --- | --- | --- |
| `badge` | `tier`, `emblems` | The event conquered for the first time at its tier: its badge, and planeswalk emblems. |
| `commander` | `region`, `card`, `shards` | The region is all conquered: one of its commanders (`ConquestController.awardRegionCommander`), or `shards` for one already unlocked. |
| `wheel` | `outcome`, `rotation` | The Chaos Wheel's spin (Forge's ChaosWheelOutcome in lower case: `booster`, `double_booster`, `shards`, `double_shards`, `planeswalk`, `chaos`) and the angle it stopped at. An event won again goes straight to the wheel. |
| `booster` | `n`, `of`, `cards` | A booster from the plane, or after a chaos battle won one of three from the duelist's world (`ConquestController.awardBooster`). A card already unlocked carries the `shards` given for it instead. |
| `shards` | `amount`, `duplicates` | Aether shards: from the wheel, or (`duplicates`) for the boosters' cards already unlocked. |
| `emblems` | `amount` | Bonus planeswalk emblems from the wheel. |
| `allPlanes` | | Every plane is unlocked, so the wheel's Planeswalk brings a chaos battle instead. |
| `chaos` | | A chaos battle waits (`chaos.pending`), to start with `conquestBattle` and `chaos: true`. |

A loss gives none (`steps` is empty).

### Commanders, planeswalkers and planes

- `{ "t": "conquestCommander", "name", "set" }` chooses the commander to battle with. One whose deck Forge refuses gets `conquestFailed` with Forge's reason, as Forge's commander screen does.
- `{ "t": "conquestPlaneswalker", "name", "set" }` chooses the planeswalker, from the unlocked ones not in exile.
- `{ "t": "conquestPlaneswalk", "plane" }` planeswalks to an unlocked plane, where the planeswalker stood there last; a plane not unlocked is unlocked instead, for `unlockCost` emblems (`conquestFailed` without enough). The adapter answers with `conquest` and `conquestPlanes`.

### A commander's deck

Forge's conquest deck editor: the deck can take the conquest's unlocked cards outside exile (`ConquestUtil.getAvailablePool`), and basic lands in any number; the commander stays.

```json
{ "t": "conquestDeck", "commander": "Olivia Voldaren", "set": "ISD" }
{ "type": "conquestDeck", "kind": "conquest", "name": "Olivia Voldaren", "commander": { /* card */ },
  "sections": { "Commander": [ { /* card */ "count": 1 } ], "Main": [ ... ], "Sideboard": [ /* the unlocked cards outside the deck */ ] }, "problem": "..." }
{ "t": "saveConquestDeck", "commander": "Olivia Voldaren", "set": "ISD", "main": [ { "name": "Riot Devils", "count": 1 }, { "name": "Mountain", "count": 9 } ] }
```

`problem` is Forge's complaint about the deck (`DeckFormat.PlanarConquest`: 40 cards besides the commander, one of each). Saving takes each card as many times as it is unlocked (each printing counts once), and basic lands from the first of the unlocked planes' sets that has them (`ConquestUtil.getBasicLandSets`); it doesn't check Forge's deck rules, which the commander screen and a battle do. The deck goes to the conquest's `decks` folder, where Forge keeps it. The adapter answers with `conquestDeck` and `conquest`.

### The Aether and the collection

```json
{ "t": "conquestAether", "filters": { "colors": "UR", "type": "CREATURE", "rarity": "COMMON", "cmc": "CMC_LOW_MID" } }
{ "type": "conquestAether", "filters": { ... }, "options": { "type": [ { "code": "CREATURE", "label": "Creature" } ], "rarity": [ ... ], "cmc": [ ... ] },
  "cost": 200, "strict": 82, "filtered": 203, "pool": 1377, "shards": 3300 }
{ "t": "conquestPull", "filters": { ... } }
```

The Aether (`ConquestAEtherScreen`): the current plane's cards not yet unlocked, without basic lands, filtered by colour identity (`colors`, letters; default the commander's), type, rarity and mana value (Forge's `ConquestUtil` filters, by enum name, with Forge's captions as `label`; a rarity's caption has its odds). `cost` is the shards a pull costs, `strict` the cards of the chosen rarity, `filtered` those that fit, `pool` all. `conquestPull` pulls a card as Forge does: a rarity from the filter's odds, lowered while none of it is left; the reply adds `pulled` (the card) and `spent`. Without a card of the chosen rarity, or enough shards, it gets `conquestFailed`.

```json
{ "t": "conquestCollection" }
{ "type": "conquestCollection", "cards": [ { /* card */ "value": 75 }, { /* card */ "exiled": true, "cost": 150 } ], "shards": 3175, "info": "Exile unneeded cards at 75% value. ..." }
{ "t": "conquestExile", "cards": [ { "name": "Riot Devils", "set": "ISD", "art": 1 } ] }
{ "t": "conquestRetrieve", "cards": [ { "name": "Riot Devils", "set": "ISD", "art": 1 } ] }
```

The unlocked cards, each with the shards exiling it gives (`value`) or, in exile, retrieving it costs (`cost`); `info` is Forge's line about the rates. Exiling and retrieving are Forge's own (`ConquestData.exileCards`, `retrieveCardsFromExile`): Forge refuses the current planeswalker, a commander with a deck, and a card in a commander's deck, and asks to confirm, all as setup questions (`kind: "option"`, Forge's text and buttons). The adapter answers with `conquestCollection` and `conquest`.

## Making and editing decks

The player's own decks are Forge's: `.dck` files in Forge's decks folder (`decks/` in Forge's user data folder), where Forge's own deck editor keeps them, so a deck made in either shows in both. The editor uses one folder for each kind of deck:

| `kind` | Folder | Forge's deck rules |
| --- | --- | --- |
| `constructed` | `decks/constructed/` | `DeckFormat.Constructed` |
| `commander` | `decks/commander/` | `DeckFormat.Commander` |
| `brawl` | `decks/brawl/` | `DeckFormat.Brawl` |
| `oathbreaker` | `decks/oathbreaker/` | `DeckFormat.Oathbreaker` (the oathbreaker and its signature spell go in `Commander`) |
| `tinyleaders` | `decks/tiny_leaders/` | `DeckFormat.TinyLeaders` |

Subfolders are read too. A deck's id is `mine:` and its path under the decks folder without `.dck`: `mine:commander/Atraxa`, `mine:constructed/Old/Elves`. Its file is named for the deck as Forge names it (the name without `\ / : * ? " < > |`). Every other deck (Forge's precons, a table draft's, campaign decks) can be opened and copied but not saved over.

Each of these messages may carry `ref`, any value, which the reply repeats so an app can match replies to its requests. Replies and errors go only to the connection that asked. A request the adapter can't use gets `{ "type": "error", "code": "deckFailed", "message": "...", "ref": ... }`.

### The card list

An app searches cards itself, over the card list the adapter serves at `GET /cards.json` (`DeckEditing.cardList`): gzip, with an `ETag`, made on first use. A request with `If-None-Match` gets `304` while the list is the same.

```json
{ "editions": [["M19", "m19"], ["MPS_AKH", "mp2"]], "types": ["Advisor", "Aetherborn"], "cards": [
  { "name": "Llanowar Elves", "set": "M19", "art": 1, "number": "314", "img": "c:Llanowar Elves|M19|1", "type": "Creature — Elf Druid", "cost": "{G}", "text": "{T}: Add {G}.", "pt": "1/1", "mv": 1, "colors": "G", "identity": "G", "group": "creature", "rarity": "Common",
    "q": { "text": "{T}: Add {G}.", "power": 1, "toughness": 1, "keywords": [], "sets": ["M19", "DOM"], "rarities": ["Common"] },
    "legal": ["constructed", "commander", "Modern"], "leads": [], "f": { "creatureTypes": ["Druid", "Elf"], "creature": true, "legalInCommander": true, "printings": [["M19", "C", 0], ["LEA", "C", 0]] } }
] }
```

| Field | Meaning |
| --- | --- |
| `editions` | Each of Forge's sets: its Forge code and its Scryfall code (`""` when Forge has none), for a query's `set:`. |
| `types` | The words of Forge's type lines, capitalised as Forge writes them, in alphabetical order: the type field's suggestions. |
| `cards` | Every card the editor searches, once each, Alchemy's rebalanced cards last. Each is the card as the editor shows its default printing (as in `deck`), with: |
| `q` | The rest of what a search matches: Oracle `text`; `power`, `toughness` and `loyalty` as numbers (a `*` counts as 0; left out when the card has none); `keywords`, the lower-case keyword names of its faces (`flying`, `protection from red`); `sets` and `rarities`, Forge's edition codes and CardRarity names of every printing. |
| `legal` | Where Forge allows the card: each `kind` whose deck rules take it, and each format `name` whose card pool takes it (Forge's sanctioned formats, `Premodern`, `Duel Commander`, `PreDH`). |
| `leads` | The `kind`s of deck it can lead, by Forge (`DeckFormat.isLegalCommander`). |
| `alchemy` | `true` for one of Alchemy's rebalanced cards (`A-Druid Class`): one Forge lists as rebalanced (`PaperCard.isRebalanced`), or an `A-` card Forge puts in no set when the card it rebalances exists. The editor leaves them out unless asked for. |
| `f` | The card's facts for an app's own deck rules (`CardFacts`), true ones only: `creatureTypes` (a creature card's printed creature types), `creature` (a face can be one), `land`, `legendary`, `basic`, `equipment`, `reconfigure`, `background`, `partner`, `partnerWith` (the name it names), `chooseBackground`, `anyNumber` (a deck may have any number of it), `conspiracy`, `ante`, `legalInCommander` (Forge's Commander card legality); and `printings`, each `[set, rarity, online]`: Forge's set code, its rarity letter (`L`, `C`, `U`, `R`, `M`, `S`) and `1` when the set is online-only. |

```json
{ "t": "campaignCards", "ref": 7, "campaign": "Shandalar/1_save_slot" }
{ "type": "campaignCards", "ref": 7, "campaign": "Shandalar/1_save_slot", "owned": { "Llanowar Elves": 3 }, "printings": { "Llanowar Elves": { "name": "Llanowar Elves", "set": "J25", "art": 1, "...": "..." } } }
```

`campaignCards` gives an Adventure character's collection, for a campaign deck's search; `campaign` is the save, a campaign deck's `campaign.save`: how many of each card it owns and the printing it owns of each, as the editor shows a card. A campaign deck's search finds only the cards the character owns, as those printings with `owned`, and every basic land, with `free: true`.

In each card, `set` is Forge's default printing; `art` is Forge's art index within the set (sets with several pictures of a card number them 1, 2...) and `number` the collector number, when Forge has one. `img` is Forge's image key for that printing, for `GET /img?key=`. `flavorName` is the printing's flavor name, for a printing that has one (Godzilla Series cards, custom editions); `name` stays the real card's name, which is what decks use. `cost` is Forge's mana cost (`{2}{W}{U}`), `""` for a card with none. `text` is the card's Oracle text (both halves of a split card), left out for a card with none; `pt` is a creature's power/toughness (`2/2`) or a planeswalker's starting loyalty (`4`), left out otherwise. The app shows these on a text plate where `/img` has no picture: Scryfall has none of Alchemy's rebalanced (`A-`) cards, and `/img` answers 404 for them at once. `group` is the card's group in the deck list, from its types: a land that isn't a creature is `land`, then the first of creature, planeswalker, battle, instant, sorcery, artifact, enchantment. `rarity` is the printing's rarity, Forge's CardRarity name.

### Opening a deck

```json
{ "t": "getDeck", "ref": 8, "id": "precon:Air Forces" }
```

```json
{ "type": "deck", "ref": 8, "id": "precon:Air Forces", "name": "Air Forces", "source": "Forge precons", "kind": "constructed", "editable": false,
  "sections": { "Commander": [], "Main": [ { "name": "Island", "set": "M10", "art": 1, "count": 17, "img": "c:Island|M10|1", "type": "Basic Land — Island", "cost": "", "mv": 0, "colors": "", "identity": "U", "group": "land" } ], "Sideboard": [] } }
```

Each card is as in the [card list](#the-card-list) (without its `q`, `legal`, `leads` and `alchemy`), with `count`. A card in two printings is two entries. `kind` is the folder's kind for the player's own decks, and `commander` or `constructed` for others. `formats` are the formats the deck is for, as in `decks`. `tags` and `comment` are the deck file's own. `tokens` are the tokens its cards make (see [Token art](#token-art)).

An app that keeps decks of its own opens one the same way with `deck`, a decklist, in place of `id`:

```json
{ "t": "getDeck", "ref": 9, "deck": { "name": "Elves", "sections": { "Main": [ { "name": "Llanowar Elves", "set": "M19", "count": 4 } ] }, "tags": ["elves"], "comment": "..." } }
```

`sections` are as in `checkDeck`, each card found in Forge's card database (a printing it doesn't have becomes another of the same card; a card it doesn't have gets an error); `tags` and `comment` are optional, as in `saveDeck`. The answer is `deck` as for a listed deck, with no `id` or `source`, `editable: false`, `kind` `commander` when the deck has cards in `Commander` and `constructed` otherwise, and `formats` that kind.

### Checking a deck

```json
{ "t": "checkDeck", "ref": 9, "sections": { "Commander": [ { "name": "Atraxa, Praetors' Voice", "set": "C16", "count": 1 } ], "Main": [ { "name": "Forest", "count": 30 } ], "Sideboard": [] } }
```

`sections` has any of `Commander`, `Main` and `Sideboard`, each a list of `{ name, set, art, count }`; `set` and `art` are optional (without `art`, Forge's default picture in the set; without `set`, Forge's default printing) and `count` is 1 to 999. A card Forge doesn't know gets `deckFailed`. With `lines: true`, and the `name`, `tags` and `comment` the deck would be saved with, the answer adds `lines`, the deck as it would be saved, line by line.

```json
{ "type": "deckCheck", "ref": 9, "counts": { "Commander": 1, "Main": 30, "Sideboard": 0 }, "identity": "WUBG", "checks": [
  { "format": "constructed", "name": "Constructed", "rules": "deck", "legal": false, "problem": "...", "main": { "min": 60 } },
  { "format": "commander", "name": "Commander", "rules": "deck", "legal": false, "problem": "...", "main": { "min": 99, "max": 99 } },
  { "format": "Standard", "name": "Standard", "rules": "cards", "legal": true }
], "tokens": [ ... ], "rules": { ... }, "printings": { "Forest||0": { "name": "Forest", "set": "znr", "number": "280", "count": 30 } } }
```

Each check is Forge's own answer, and `problem` is Forge's text, to show as it is. `rules: "deck"` are the deck rules of each kind (`DeckFormat.getDeckConformanceProblem`: size, copies, commanders, colour identity; then each card against the kind's card pool, Brawl's sets and Commander's and Oathbreaker's ban lists, as Forge's own deck lists filter them), with `main`, the main deck's size under those rules (`DeckFormat.getMainRange`, commanders not counted): `min`, and `max` when there is one. `rules: "cards"` are Forge's sanctioned formats (`GameFormat.getDeckConformanceProblem`: minimum size and the format's cards, bans and restrictions). `identity` is the commanders' colour identity, only when the deck has a commander. `tokens` are the tokens the deck's cards make, as in `deck` ([Token art](#token-art)). `rules` are the deck's facts, as in `deckFacts` ([Deck facts](#deck-facts)), for the app's own checks. `printings` are each card line's printing as Scryfall knows it (Scryfall's `set` code and collector `number`, left out where Forge has none) with its `count`, keyed by the line as `name|set|art` (set empty and art 0 when the line has none), for an app that looks up prices.

### Printings

```json
{ "t": "cardPrintings", "ref": 14, "name": "Lightning Bolt" }
```

```json
{ "type": "printings", "ref": 14, "name": "Lightning Bolt", "cards": [
  { "name": "Lightning Bolt", "set": "CLB", "art": 1, "number": "187", "img": "c:Lightning Bolt|CLB|1", "setName": "Commander Legends: Battle for Baldur's Gate", "released": "2022-06-10", "...": "" }
] }
```

Every printing in Forge's card database, newest set first, each card as in the [card list](#the-card-list) (without its `q`, `legal`, `leads` and `alchemy`) with the set's `setName` and `released` date. To use one in a deck, send its `set` and `art` in the deck's sections.

### Token art

Forge gives every token of a kind one printing per game, from the first card that makes it, and the adapter sends each token's `img` in that printing. An app that lets a deck choose another printing shows the choice itself: a card's `owner` says whose deck it came from.

`deck` and `deckCheck` list the tokens the deck's cards make (Forge's `CardRules.getTokens`), each with its default printing's picture.

```json
"tokens": [ { "script": "b_2_2_zombie", "name": "Zombie", "img": "t:b_2_2_zombie|M21|1" },
            { "script": "w_1_1_soldier", "name": "Soldier", "img": "t:w_1_1_soldier|M21|2|1" } ]
```

```json
{ "t": "tokenPrintings", "ref": 16, "script": "b_2_2_zombie" }
```

```json
{ "type": "tokenPrintings", "ref": 16, "script": "b_2_2_zombie", "name": "Zombie", "printings": [
  { "set": "ISD", "number": "7", "img": "t:b_2_2_zombie|ISD|7|1", "setName": "Innistrad", "released": "2011-09-30" } ] }
```

Every printing Forge has of the token, newest set first, each by set and collector number, with its picture's `img`.

### Decklists as text

```json
{ "t": "importDeck", "ref": 15, "kind": "commander", "text": "Commander\n1 Atraxa, Praetors' Voice\nDeck\n4 Lightning Bolt (M11) 146\n1 Nonexistent Card" }
```

Forge's deck importer reads the text, as its deck editor's Import dialog does: plain lists (`4 Lightning Bolt`), with sets and collector numbers (MTG Arena, MTGO, MTGGoldfish, XMage, and `Name|SET`), section headings (`Commander`, `Deck`, `Sideboard`, `SB:`), and a `Deck:` name. It takes the sections a `kind` has (Commander only for the kinds with commanders); a Commander heading in the text opens it for any kind. It uses no date filter and no format constraint.

```json
{ "type": "deckImport", "ref": 15, "name": "...", "sections": { "Commander": [ ... ], "Main": [ ... ], "Sideboard": [] },
  "problems": [ { "code": "unknownCard", "line": "1 x Nonexistent Card", "message": "..." } ] }
```

`sections` is as in `deck`; `name` is there only when the text names the deck. `problems` are the lines Forge didn't put in the deck as written, with Forge's `line` and `message` to show as they are. `code` is one of `unknownCard` (no such card), `unsupportedCard` (Forge can't play it), `unsupportedSection` (a section this kind of deck doesn't have), `notAllowed` (a printing Forge's filters left out), `limited` (banned or restricted), `warning` (Forge moved a card, for example a commander out of the sideboard) and `unknownText` (a line Forge couldn't read).

```json
{ "t": "exportDeck", "ref": 16, "name": "Elves", "printings": false, "sections": { ... } }
```

```json
{ "type": "deckExport", "ref": 16, "text": "Deck: Elves\n\nMain: \n4 Llanowar Elves\n..." }
```

`sections` as in `checkDeck`. Without `printings`, the text is Forge's own export (its deck editor's copy to clipboard): each section's cards by name. With `printings: true`, each card line has its set and collector number as MTG Arena writes them (`4 Llanowar Elves (M19) 314`), which Forge's importer reads back to the same printings. (Forge's `.dck` card lines, `Llanowar Elves|M19|[314]`, are not used: Forge's importer doesn't read them.)

### Saving and deleting

```json
{ "t": "saveDeck", "ref": 10, "name": "Elves", "kind": "constructed", "sections": { "Main": [ ... ], "Sideboard": [ ... ] } }
{ "t": "saveDeck", "ref": 11, "id": "mine:constructed/Elves", "name": "Elves 2", "kind": "constructed", "sections": { ... } }
{ "t": "saveDeck", "ref": 12, "from": "precon:Air Forces", "name": "Air Forces (mine)", "kind": "constructed", "sections": { ... }, "replace": true }
```

| Field | Meaning |
| --- | --- |
| `name` | The deck's name, at most 100 characters. It must leave a file name. |
| `kind` | The kind of deck: its folder. |
| `sections` | As in `checkDeck`. Saving doesn't check legality; a deck can be saved unfinished. |
| `id` | Optional. One of the player's decks to save over. A new name or kind renames or moves its file; it keeps its subfolder while its kind is the same. |
| `from` | Optional. The deck this one is copied from. Its file's other contents (comment, tags, AI hints, other sections such as planes) are kept, as they are when saving over `id`. |
| `replace` | Optional. Save over another deck that has the same file name. Without it, that gets `{ "type": "error", "code": "deckExists" }`. |
| `tags` | Optional. The deck's Forge tags, a list of strings without commas or line breaks, at most 200; they replace the file's. What they mean is the app's. Left out, the file's tags stay. |
| `comment` | Optional. The deck's Forge comment, at most 2,000 characters; null or `""` clears it. Left out, the file's stays. |

```json
{ "type": "deckSaved", "ref": 10, "id": "mine:constructed/Elves" }
```

```json
{ "t": "deleteDeck", "ref": 13, "id": "mine:constructed/Elves" }
```

```json
{ "type": "deckDeleted", "ref": 13, "id": "mine:constructed/Elves" }
```

Delete removes the file, as Forge's editor does. After either, every connection gets `decks` again.

### Campaign decks

The decks of the player's Adventure saves (Forge's `adventure/<world>/*.sav` in its user data folder) are in `decks` too, after the player's own: `source` is `"Campaign"`, and `campaign` says which save and character:

```json
{ "id": "campaign:Shandalar/1_save_slot/0", "name": "Dwarf Gear", "source": "Campaign", "format": "constructed",
  "campaign": { "save": "Shandalar/1_save_slot", "index": 0, "label": "Slot 1 · Waste Map", "character": "Thorgi", "portrait": "/campaign/portrait?save=Shandalar%2F1_save_slot&v=8-m-1" } }
```

A deck's id is `campaign:`, the save (its world and file without `.sav`) and the deck's slot in the save, from 0. Only slots with cards are listed. The adapter reads the saves again when one changes. A campaign deck plays in any game as any deck does; a seat playing one takes the character's name, when it isn't given one, and the character's portrait as its `avatar`, with `pixelArt` true. `GET /campaign/portrait?save=<save>` is that portrait: Adventure's sprite as a PNG at its own size (16 pixels), picked as Adventure picks it (`HeroListData.getAvatar`).

`getDeck` with a campaign deck's id answers as for any deck, with `editable` false and `campaign`, which adds what the editor needs:

| Field | Meaning |
| --- | --- |
| `version` | The save file's time, to send back with `saveCampaignDeck`. |
| `adventureOpen` | True while the Adventure the adapter started runs. The adapter won't save then: Adventure keeps the save in memory and its next save would undo the change. |
| `owned` | How many of each card the character owns, by name. |

A campaign deck's search uses `campaignCards` ([The card list](#the-card-list)): only the cards the character owns, and every basic land.

```json
{ "t": "saveCampaignDeck", "ref": 17, "id": "campaign:Shandalar/1_save_slot/0", "name": "Dwarf Gear", "version": 1795770123000, "sections": { "Main": [ ... ], "Sideboard": [ ... ] } }
```

Saves the deck in its slot of the save, as Adventure's deck editor would. Each card may be in the deck (all sections together) at most as many times as the character owns it, by name; basic lands any number, those beyond the owned ones added to the collection as unsellable copies, as Adventure adds them. Each card goes in as a printing the character owns: the one sent when it is owned, else another. The deck Adventure has selected is saved in both its slot and Adventure's current deck. Before writing, the adapter keeps a copy of the save beside it (`<file>.forge-adapter-<time>.bak`, the newest five), and writes the save as Forge does: to a temporary file, read back, then moved over the save. The reply is `deckSaved` with the deck as `getDeck` gives it (with the printings saved and the new `version`), and every connection gets `decks`. Errors: `adventureOpen` while Adventure runs; `saveChanged` when the save's time isn't `version` (Adventure saved since); `notOwned`, whose message names each card over the character's count.

```json
{ "t": "closeAdventure", "ref": 18 }
```

Has the running Adventure save its game and quit, so a campaign deck can be saved: Adventure saves to the save it has open (its own `lastActiveSave`), as its Save does, then exits. The adapter waits for it to go and answers `{ "type": "adventureClosed", "ref": 18 }`, and every connection gets `decks` again; then `getDeck` gives the save's new `version`. With no Adventure running it answers at once. Errors: `adventureBusy` during a duel, when Adventure can't save; `adventureUnreachable` when it can't be asked (an Adventure from before this message) or doesn't answer; `failed` when its save didn't write. The adapter asks Adventure at `POST /adventure/save-and-quit` on Adventure's own port, which it finds in the marker the adapter's Adventure keeps in Forge's `adventure/` folder; Adventure takes that request only from this computer.

### Deck facts

Each listed deck's facts, as Forge has them, go to the app, so an app with rules of its own (its own formats, what its tags mean) can apply them. The adapter's own deck list, random picks and checks use Forge's checks alone.

Adapter → app, on its own connection, when it connects and when a listed deck is new or changed:

```json
{ "type": "deckFacts", "decks": [
  { "id": "mine:commander/Atraxa", "hash": "5f1c2a0b", "kind": "commander", "folder": "commander", "tags": ["format:commander"],
    "checked": ["constructed", "commander", "brawl"], "forge": { "constructed": "...", "brawl": "..." },
    "cards": { "Commander": [ { "name": "Atraxa, Praetors' Voice", "count": 1 } ], "Main": [ ... ] },
    "facts": { "Atraxa, Praetors' Voice": { "identity": "WUBG", "creature": true, "legendary": true, "legalInCommander": true, "printings": [["C16", "M", 0]] } } }
] }
```

`checked` are the codes Forge checked (each kind's own deck rules, then the [formats](#formats)), and `forge` Forge's problem for each that fails: a code in `checked` with no problem passes. `cards` are the main deck and commanders by name with counts, and `facts` each card's facts (as the card list's `f`, [The card list](#the-card-list)) with its colour `identity`. `hash` names this version of the deck.

## Game state

Adapter → app, at most every 60 ms after any change, key `state`:

```json
{ "type": "state", "key": "state", "me": 1, "promptSeq": 41,
  "game": {
    "turn": 9, "phase": "MAIN1", "activePlayer": 1, "activeTeam": [1], "gameOver": false, "mulligan": false,
    "players": [ /* player */ ],
    "stack": [ /* stack item */ ],
    "combat": { "attackers": [ { "card": 41, "defender": "player:2", "blockers": [57] } ] },
    "selection": { "targets": ["card:57", "player:2"], "chosen": ["card:41"], "actionable": [12, 15], "min": 1, "max": 1 },
    "log": ["Turn 9 (You)", "You cast Tuskguard Captain."]
  } }
```

The adapter always sends the whole state. A change-only format can come later for remote seats.

`me` is the id of the seat's player: the one Forge plays for this seat, or, on a first seat Forge's AI plays, the watched seat's (see [Watching from the first seat](#watching-from-the-first-seat)). It is null when the seat has no player in the game.

`paying` is the mana the seat has put towards the cost it is paying now, by letter as in the player's `mana`: taken from its pool (or made by tapping while paying) but not spent until the spell or ability is done. If the payment is cancelled, Forge puts it back in the pool. It stays while the seat answers a question during the payment (Lotus Petal's "Sacrifice Lotus Petal?"). It is `{}` when the seat isn't paying a cost. Forge's own screens don't show it; the adapter reads it from the payment (`InputPayMana`'s spell ability's paying mana).

`activeTeam` lists whose turn it is: the active player, and with shared team turns (Two-Headed Giant or `sharedTeamTurns`, CR 805.4) every player on their team. Forge names the team lead, the first of the team in seat order, as `activePlayer`, but the turn is each teammate's own. A client counts its phase stops and its own-turn behaviour by `activeTeam`; the adapter counts the phase stops a seat sends in `stops` the same way.

`promptSeq` is the `seq` of the latest prompt sent when this state was built, so the state is at least as new as that prompt. A state always follows a prompt. The app's auto-pass waits for a state whose `promptSeq` is at least the prompt's `seq` before it decides: the prompt arrives first, and deciding on the older state would use the playable cards of the step before.

`combat.attackers` lists each attacker with what it attacks (`defender`) and its `blockers`. While blockers are being declared, `blockers` lists the ones chosen so far, so every seat sees each block as it is made.

Phases use Forge's names: `UNTAP`, `UPKEEP`, `DRAW`, `MAIN1`, `COMBAT_BEGIN`, `COMBAT_DECLARE_ATTACKERS`, `COMBAT_DECLARE_BLOCKERS`, `COMBAT_FIRST_STRIKE_DAMAGE`, `COMBAT_DAMAGE`, `COMBAT_END`, `MAIN2`, `END_OF_TURN`, `CLEANUP`.

`selection` is Forge's own record of what the current prompt accepts:
- `targets`: cards and players that a click would select (valid targets, attackers, blockers, cards to pay with).
- `chosen`: what is already selected.
- `actionable`: cards with something to do right now (castable spells, playable lands, activatable abilities). The app highlights these. Forge fills this only when its `UI_SHOW_ACTIONABLE_HIGHLIGHTS` preference is on; the adapter turns it on.
- `mana`: on the seat's own priority prompt (`InputPassPriority`), the seat's cards with a mana ability it can use now, in its hand, battlefield, graveyard, exile and command zone: lands, Sol Ring, Elvish Spirit Guide, Lotus Petal. Forge's scan for `actionable` leaves mana abilities out, so a client that offers an action only for listed cards uses this one to offer tapping for mana. `card` on one of them uses it, as a click does; Forge asks which ability when the card has more than one. The test is the one Forge's payment prompt highlights its sources with (`InputPayMana.getAllManaAbilities`). Absent on any other prompt. While a cost is being paid, the sources that can pay are in `actionable` instead, as Forge's payment prompt lists them.
- `undo`: `true` on the seat's own priority prompt when Forge would undo the last action now (`PlayerControllerHuman.canUndoLastAction`); `undo` does it. Absent otherwise.

`log` is the last 80 entries of Forge's game log, oldest first.

`background` is present in an Adventure duel: the URL of the battle backdrop Forge's own match screen would show, which Adventure picks from where the fight is. The app draws it behind the table. See [Adventure's pictures](#adventures-pictures). Other games have none.

`puzzle` is present in a game of one of Forge's puzzles: see [Puzzles](#puzzles).

`yield` and `autoYields` are the seat's yields: see [Yields](#yields).

`manaLost` is `true` on the seat's own priority prompt when passing now would lose its floating mana: the stack is empty and the pool empties at the end of the step (Forge's `ManaPool.willManaBeLostAtEndOfPhase`, the test of Forge's own lost-mana prompt, which the adapter turns off). Absent otherwise. An app may warn before such a pass ([Forge's settings](#forges-settings)).

### Player

```json
{ "id": 1, "name": "You", "ai": false, "life": 17, "maxHand": 7, "priority": true, "lost": false, "counters": { "Poison": 2 },
  "counts": { "Hand": 6, "Library": 40, "Battlefield": 7, "Graveyard": 3, "Exile": 0, "Command": 0 },
  "zones": { "Hand": [], "Library": [], "Battlefield": [], "Graveyard": [], "Exile": [], "Command": [] },
  "mana": { "G": 2 }, "opponents": [2, 3],
  "commanders": [100], "commanderCasts": { "100": 1 }, "commanderDamage": { "201": 5 } }
```

A library is a count, and `zones.Library` holds at most its top card: present when this seat may see it, as Forge decides (Realmwalker and Courser of Kruphix let their controller look at it; Future Sight's controller plays with it revealed, so every seat sees it), and empty otherwise. A card Forge lets the seat play from there (Realmwalker, Future Sight) is in `actionable` like any other, and clicking it (`card`) plays it. `avatar` is the URL of the player's portrait. In an Adventure duel it is the player's character or the enemy's sprite, pixel art, and `pixelArt` is true. In other games it is card art (`GET /img` with `crop`): the player's commander, else the seat's `avatar` card, else Darksteel Forge for Forge's AI. A human seat without either shows its `portrait` (`/portrait?i=`), or has none. `priority` is true for the player Forge waits on to act or pass; a player who has lost never has it (Forge leaves its flag on a player who lost while holding priority). `maxHand` is the maximum hand size, absent when it's unlimited. `counters` maps the names of counters on the player (Poison, Energy, Experience) to counts, and is absent when there are none. `opponents` lists this player's opponents; anyone else is a teammate. `mana` is the player's mana pool: the amount of each type of mana in it, by letter (`W`, `U`, `B`, `R`, `G`, and `C` for colorless), with types of which there is none left out, so an empty pool is `{}`. It is what Forge's `PlayerView` carries, as Forge's own match screen shows it: snow mana counts under its colour or `C`, and mana with a restriction on what it can pay for (Food Chain, Eldrazi Temple) is counted without the restriction. The app draws it as orbs in the player's lands row.

`waiting` is present while Forge waits on this player, a human seat, to decide something: `{ "for": "block", "ms": 12000 }`. `ms` is how long this decision has taken when the state was built. A new decision starts again from 0. `for` is a code for the kind of decision. It is never the prompt's text or options, which can name cards the other players may not see:

| `for` | The player is |
| --- | --- |
| `priority` | holding priority |
| `mulligan` | keeping or mulliganing |
| `pay` | paying a cost |
| `targets` | choosing targets |
| `attack`, `block` | declaring attackers or blockers |
| `choose` | choosing cards, players or an option |
| `confirm` | answering yes or no |
| `order` | ordering cards |
| `assign` | assigning damage or amounts |
| `scry`, `surveil` | scrying or surveilling |
| `look` | looking at revealed cards |
| `decide` | making any other decision |

Forge's AI seats have no `waiting`: the AI decides at once, inside Forge. With [variants](#variants), `counts.SchemeDeck` and `counts.PlanarDeck` are the cards left in the player's scheme and planar decks (absent without one), and in Archenemy the archenemy has `archenemy: true`. `game.variants` lists the game's variant codes. In commander games, `commanders` are this player's commander card ids, `commanderCasts` how often each was cast (commander tax is 2 per cast), and `commanderDamage` the commander damage this player has taken, by commander card id.

### Card

```json
{ "id": 41, "hidden": false, "tapped": true, "controller": 1, "zone": "Battlefield", "attachedTo": 12,
  "name": "Tuskguard Captain", "cost": "{2}{G}", "type": "Creature - Human Warrior", "text": "...",
  "set": "KTK", "img": "c:Tuskguard Captain|KTK|1", "power": 3, "toughness": 4, "basePower": 2, "baseToughness": 3, "counters": { "+1/+1": 1 },
  "keywords": [ { "name": "Vigilance", "reminder": "Attacking doesn't cause this creature to tap." } ],
  "damage": 0, "sick": false, "token": false, "faceDown": false }
```

- `basePower` and `baseToughness` are the printed values (absent for tokens); `counters` maps counter names to counts.
- `name` is the name Forge shows for the card. For a printing with a flavor name (a Godzilla Series card, or one from a custom edition in Forge's `custom/editions`), that is the flavor name, and `oracleName` is the real card's name. `text` is Forge's, as for any card. Other cards have no `oracleName`.
- `keywords` lists the card's current keywords with Forge's reminder text, when it has any.
- Every card has `owner`, its owner's player id, beside `controller`. A card the seat may see has `rarity`, its printing's rarity as Forge's CardRarity name (`Common`, `Uncommon`, `Rare`, `MythicRare`, `Special`, `BasicLand`). A card this seat may not see has only `id`, `hidden: true`, `tapped`, `controller`, `owner`, `zone` and `attachedTo`.
- Ids come from Forge and stay the same while a card is in public zones. A card moving into a hidden zone can keep its id, so the app may know that the card it saw is now in a hand. Forge's own UI works the same way.
- `img` is Forge's image key for the card's current face, for `GET /img`. Face-down cards have Forge's placeholder key (`t:morph` and the like), which `/img` doesn't serve; the app draws those itself.
- A face-down card (morph, manifest, disguise, cloak, foretell and the like) has `faceDown: true`, and its fields are its face-down face's. To a seat that may look at it, the adapter also sends `face`: the face it hides, with that face's `name`, `oracleName`, `cost`, `type`, `text`, `set`, `img`, `power`, `toughness`, `basePower`, `baseToughness` and `keywords`. That seat is the card's controller, or a player an effect lets look at it (Forge's `CardView.canFaceDownBeShownTo`); Forge's own client lets the same players flip the card in its detail panel. Other seats get no `face`. A view of every seat (`recordState`) has every face.
- An exiled card that waits there to be played or to come back has `exiledFor`, why: `suspend` (suspended, with a time counter), `adventure` (on an adventure), `foretold`, `plotted`, `warp` (warped, to be cast later), or `playable` (an effect lets a player play it from exile, as impulse draw does). The keyword wins when both apply: a plotted card is `plotted`, not `playable`. The app shows these cards beside their owner's battlefield as well as in the exile pile; they are still in exile. It is sent for a hidden card too, since it is public that the card waits (a foretold card is face down). A card exiled for good has none, and neither does any card a seat that only watches sees.
- A card in the command zone has `piece`, what it is: `commander`, `plane`, `phenomenon`, `scheme` (a scheme set in motion), `ongoingScheme`, `avatar` (Vanguard), `planarDie` (Planechase's die: activating it rolls the die), `dungeon`, `emblem`, `effect` (another of Forge's effects) or `card`.

### Stack item

```json
{ "id": 7, "text": "Flesh to Dust - Destroy target creature.", "kind": "spell", "controller": 2,
  "source": { /* card */ }, "targets": ["card:41"] }
```

The first item is the top of the stack. `kind` is `spell` (a copy of a spell too), `activated` or `triggered`, from Forge's `StackItemView`.

An ability (`activated` or `triggered`) has `yieldKey`, Forge's key for passing on it always (`SpellAbility.yieldKey`), and `autoYield: true` when this seat does: see [Yields](#yields). A spell has neither.

### Yields

A seat can have Forge pass priority for it, as Forge's own client does when the player yields. Forge holds one yield at a time:

- until the end of the turn (`passUntilEndOfTurn`);
- until the stack is empty (`yield` with `until: "stack"`);
- until a step of a player's turn (`yield` with `until: "step"`, Forge's yield marker). On the player's current turn, a step that is now or past means that step on their next turn.

The state's `yield` says which the seat holds: `{ "until": "turn" }`, `{ "until": "stack" }`, `{ "until": "step", "player": 2, "phase": "END_OF_TURN" }`, or null. Forge ends a yield when it is reached, and also when one of the seat's interrupts happens: by default when an opponent casts a spell or activates an ability, or attacks the seat's player (`YIELD_INTERRUPT_ON_OPPONENT_SPELL`, `YIELD_INTERRUPT_ON_ATTACKERS`). Each seat chooses its own interrupts with `prompts` ([Forge's settings](#forges-settings)). The yield until the stack is empty is the exception: only an empty stack ends it. Forge still asks the seat anything that needs a decision, such as blockers or a trigger's targets. While a yield is held the seat gets no priority prompts; `yield` with `until: "none"` ends it, as does `cancel` on the prompt Forge shows meanwhile.

Separately, the seat can always pass on an ability (Forge's auto-yield): `autoYield` with a stack item's `yieldKey`. Forge then passes whenever an ability with that key is on top of the stack, and at once if one is. Forge's `UI_AUTO_DECISION_MODE` preference decides whether that is the one card's ability or the ability on every card, and how long it lasts (by default, every card's, for the match). The state's `autoYields` lists the keys the seat passes on, as Forge stores them; `autoYield` with one of them and `on: false` stops it. A yield of either kind does not stop Forge's interrupts: an opponent's ability the seat always passes on still ends a yield until a step.

## Prompt

Adapter → app, key `prompt`, whenever Forge changes its prompt:

```json
{ "type": "prompt", "key": "prompt", "input": "InputPayMana", "seq": 41, "decision": 17,
  "message": "Pay Mana Cost: {2}{G}", "card": { /* card or absent */ },
  "ok": "Auto", "okEnabled": false, "cancel": "Cancel", "cancelEnabled": true }
```

The prompt is how almost every decision is made. The app shows the message and both buttons with Forge's labels, and the player answers with the buttons or by clicking `selection.targets`.

`seq` goes up by one with every prompt message. `decision` goes up when Forge moves to a new input, which it does for every decision, including each time the seat gets priority. Several prompt messages can share a `decision`: Forge sets the message and the buttons separately. A button press names the `decision` it is for (see [Actions](#actions)).

`cards` is on a yes-or-no prompt (`InputConfirm`) during an effect: the cards the resolving ability has chosen or remembered (its source's chosen and remembered cards), as far as this seat may see them, at most eight. Dawnbreak Reclaimer's "Return the chosen creature cards...?" names no cards; `cards` shows which. Absent on any other prompt.

`mulligan` is on the keep-or-mulligan prompt (`InputConfirmMulligan`): `{ "keep": 6, "bottom": 0 }`, the cards the player keeps by keeping now and how many of those in hand then go to the bottom of the library. Under Forge's London mulligan (its default) the cards go to the bottom right after each mulligan, before Forge asks again (`InputLondonMulligan`), so `keep` is the hand on screen and `bottom` is 0. Under Forge's Houston mulligan three go to the bottom after keeping. The free first mulligan of multiplayer and Brawl games is already counted, since Forge puts back fewer cards. Absent on any other prompt.

`input` names Forge's current input so the app can change its layout:

| `input` | Meaning | Client |
| --- | --- | --- |
| `InputPassPriority` | You have priority | Normal. Highlight `actionable`. |
| `InputConfirmMulligan`, `InputLondonMulligan` | Keep or mulligan, then choose cards to bottom | Opening hand screen |
| `InputPayMana`, `InputPayManaOfCostPayment` | Paying a cost | Payment state: show what's left; clicking lands pays |
| `InputSelectTargets` | Choosing targets | Dim everything except `selection.targets` |
| `InputAttack` | Declaring attackers | Attack mode |
| `InputBlock` | Declaring blockers | Block mode: click an attacker, then the creatures to block it with. Forge starts on the first attacker that can be blocked; `selection.chosen` is the attacker being blocked. Clicking a blocker again takes it off that attacker |
| `InputSelectCardsFromList`, `InputSelectEntitiesFromList` | Choosing cards or players on the board | Dim everything except `selection.targets` |
| `InputConfirm` | Yes or no with buttons | Prompt box |
| other or `null` | Waiting for someone else, or not your decision | Disable the buttons |

## Questions

Adapter → app, key `ask:{id}`. Forge waits until the app answers:

```json
{ "type": "ask", "key": "ask:12", "id": 12, "kind": "choose",
  "message": "Choose a mode", "min": 1, "max": 1,
  "options": [ { "i": 0, "label": "Destroy target artifact", "ref": "card:57" } ],
  "purpose": "scry", "card": { /* optional */ }, "source": { /* optional */ }, "revealed": [ /* optional cards */ ], "amount": 3,
  "error": "Choose 1." }
```

| `kind` | Forge call | Answer `value` |
| --- | --- | --- |
| `choose` | `getChoices`, `chooseSingleEntityForEffect`, `chooseEntitiesForEffect`, `getAbilityToPlay` | Array of option indexes, between `min` and `max` long |
| `confirm` | `confirm`, `showConfirmDialog` | Array with one index. Index 0 is yes. |
| `option` | `showOptionDialog` | Array with one index |
| `order` | `order`, `manipulateCardList` | Array of option indexes in the new order, top first |
| `assign` | `assignCombatDamage`, `assignGenericAmount` | Array of amounts, one per option, summing to `amount`, within the question's `rules` (below). `"skip"` when `maySkip` is true. |
| `input` | `showInputDialog` | A string, or one option's label when `options` is present. `null` cancels. The question carries `initial` (the starting text) and `numeric` (a whole number is needed). |
| `reveal` | `getChoices` with min and max of -1 (Forge's `reveal`) | `[]` after the player has looked |
| `sideboard` | `sideboard`, between a match's games | One count per card of `cards`, in order: how many of it go in the main deck, from 0 to its `count`. The question carries `cards` (the player's main deck and sideboard together, a card and its copies each: the deck editor's card fields, with `count`, the copies the player has, and `main`, those in the main deck last game) and `mainSize` (the main deck's size last game). A count above what the player has gets `error`; Forge checks the deck's size itself when its Enforce deck legality preference is on, and asks again. Only a human seat is asked: a seat with `sideboarding: false`, and every seat in a match started with `sideboarding: false`, keeps its deck. Forge's AI may still sideboard on its own against its opponent's deck, as its AI profile says (`PlayerControllerAi.sideboardsByItself`). |

- The adapter checks every answer's shape: indexes in range and none twice, the count between `min` and `max`, whole numbers within their bounds, one amount per target. Forge can't use an answer of another shape. The rules Forge's own dialogs enforce on an `assign` (lethal damage in order, each target's limit, at least one each, all of it used) are the app's to check: the adapter takes any split of the right shape. An answer of the wrong shape gets the same question again under a new `id`, with the reason in `error`. After three such answers the adapter uses Forge's default and sends an error toast.
- An option that is a card the seat may see also carries `card`, the full card object. Library cards during scry and a revealed hand are not in the board state, so the app needs this to draw them.
- An option that is an ability (the triggers an `order` question puts on the stack) carries `ability`: its `text`, `spell` when it is a spell's own ability, and `source`, the card it comes from as a full card object, left out when the seat may not see it. The app draws it as the stack would.
- `purpose` marks questions the app draws specially. `surveil`: pick the cards that go to the graveyard. `scry`: pick the cards that go to the bottom. `libraryTop`: order the cards going on top, first on top. `x`: a spell's X ([Paying a spell's X](#paying-a-spells-x)).

`affordable` is on a `choose` question whose options are numbers of mana to pay: the most the seat can pay now, by Forge's AI's own reckoning (`ComputerUtilMana.canPayManaCost`, tried for each amount up to 99 or the spell's `XMax`). It counts mana from triggers such as Mana Flare's and lands that make more than one, and convoke, improvise and delve as Forge's AI would use them: the adapter runs the reckoning with Forge's AI standing in as the seat's controller (`Player.runWithController`), so those choices are never put to the player. A card's hint to Forge's AI about the X worth choosing (`AIXMax`) doesn't limit it; the adapter sends that as `useful` instead (below). The adapter finds the ability for two kinds of question: the X of a spell being cast, including one cast while something resolves (a miracle, cast by its trigger for its miracle cost), and a number to pay during an effect (Well of Lost Dreams: `UnlessCost$ X` where X is the chosen number). An activated ability's X has none, since Forge doesn't put that ability anywhere on the game while it asks. Forge's AI holds Black Lotus back unless it judges the spell worth it, so Black Lotus doesn't count. The options are unchanged, Forge's "Other..." included; the app offers the amounts up to `affordable` first (for a spell's X, 0 to 3 of them), and fills in the most on request. Floating mana counts, as Forge's AI spends its pool first.

`useful` is beside `affordable` when the spell's card says how much X is worth paying (`AIXMax`, worked out for X = `affordable`): Chord of Calling, Green Sun's Zenith and Nature's Rhythm find no creature with mana value above the biggest in the library. The app's X form fills in the lower of the two when the player asks for the most.

`numbers` (`{ "min": 0, "max": 99 }`) is on a `choose` question that is Forge's `getInteger`: a list of numbers, often 0 to 9 and "Other...", that stands for any whole number from `min` to `max`. Besides picking an option, the answer may name a number outright, `{ "number": 12 }`, as Forge's number box after "Other..." does; one outside the bounds gets `error`.

Forge asks a one-card surveil or scry as a prompt instead, with buttons Library/Graveyard or Top/Bottom.

App → adapter:

```json
{ "t": "answer", "id": 12, "value": [0] }
```

Options with a `ref` point at a card or player on the board, so the app can show them in place. Questions are answered in the order asked.

The value `"default"` answers with Forge's default for the question: what the adapter answers when the game ends or Forge's AI takes the seat over while a question is open. An app that gives a player a time limit can answer this way when the time is up.

### Paying a spell's X

Forge asks a spell's X before its payment opens (601.2b, then 601.2g), and nothing can tap for mana while it asks. The adapter marks a spell's X question (`Choose X for <card>`, asked while the seat casts a spell with X in its cost, a miracle included) with `purpose: "x"`. Its `card` is the spell's card (the ability's, for an ability's X), when the seat may see it: the app shows its cost with X filled in. It marks the same way the X of an ability paid as something resolves, such as Halo Forager's "you may pay {X}" when its trigger resolves; that question never has `byPlayer`. An activated ability's X isn't marked: Forge doesn't put the ability anywhere on the game while it asks.

- `byPlayer: true` on the question means the seat is casting the spell itself, from priority: not a copy, not one cast by an effect (a miracle's trigger, cascade) and not while something resolves. Cancelling its X question (an empty answer) rolls the cast back, as backing out of a cast does in Forge's own client: the card goes back where it was cast from and the seat has priority again. An app may use this to let the player tap for mana first (605.3a) and cast the spell again, answering X with what the mana pays for and spending the floating mana with `mana` once Forge's payment opens.

### Assign questions

Combat damage from one creature:

```json
{ "type": "ask", "kind": "assign", "id": 14, "message": "Assign 4 combat damage from Gnarlback Rhino", "amount": 4,
  "source": { /* the creature */ }, "maySkip": true,
  "rules": { "combat": true, "defender": true, "ordered": false, "free": false },
  "options": [ { "i": 0, "label": "Goblin Token (114)", "ref": "card:114", "lethal": 1 },
               { "i": 1, "label": "Beetleback Chief (77)", "ref": "card:77", "lethal": 2 },
               { "i": 2, "label": "Forge", "ref": "player:1", "lethal": 8 } ] }
```

These are the rules of Forge's own damage dialog, which the adapter replaces:

- All of `amount` is assigned.
- `lethal` is lethal damage for that target: 1 from a creature with deathtouch, loyalty for a planeswalker, life or remaining poison for a player.
- `defender` true means the last option is the defending player, planeswalker or battle. It is offered only to a creature with trample, or one that divides its damage as it chooses. It gets damage only when every blocker has lethal damage.
- `ordered` true means each blocker needs lethal damage before the next gets any (Forge's older damage assignment order). Otherwise blockers may be dealt damage in any split.
- `free` true means any split is allowed.
- `maySkip` true means the answer `"skip"` is allowed: Forge asks about the other attackers first and comes back to this one.

Another amount divided among targets (`assignGenericAmount`) has `"rules": { "atLeastOne": false }` and a `max` on each option. All of `amount` is used, no target gets more than its `max`, and with `atLeastOne` every target gets at least 1.

## Actions

App → adapter. Each runs as a click would in Forge's desktop UI.

| `t` | Fields | Effect |
| --- | --- | --- |
| `ok` | `decision` | The prompt's first button |
| `cancel` | `decision` | The prompt's second button |
| `card` | `id` | Click a card: cast, play, activate, target, attack, block, pay |
| `player` | `id` | Click a player: target, attack |
| `stack` | `id` | Click a stack item |
| `mana` | `color` | Pay with floating mana of one type (`W`, `U`, `B`, `R`, `G`, `C`, as in the player's `mana`), as clicking the mana pool does in Forge's own client (`IGameController.useMana`). One point per action (`ManaPool.tryPayCostWithColor`), only while the seat pays a cost and only if the cost can use that mana; otherwise nothing happens. |
| `alphaStrike` | | Attack with everything |
| `undo` | | Undo what Forge allows (mana you haven't spent). The state's `selection.undo` says when there is something to undo. |
| `passUntilEndOfTurn` | `decision` | Pass priority until the end of the turn |
| `yield` | `until` (`stack`, `step`, `none`), `player` and `phase` for `step`, `decision` | Pass priority until the stack is empty, or until `phase` of `player`'s turn (any step but `UNTAP` and `CLEANUP`); `none` ends the seat's yield. Passes the priority the seat holds, as `ok` with this `decision` would ([Yields](#yields)) |
| `autoYield` | `key`, `on` | Always pass on the ability with this `yieldKey` (`on` true, the default), or stop (`on` false) ([Yields](#yields)) |
| `stops` | `mine`, `theirs` | Phase stops, as arrays of phase names. The seat gets priority with an empty stack only in these phases. |
| `concede` | | Concede the game |
| `endGame` | | End the game for everyone still in it, with no winner: a draw (`GameEndReason.Draw`, as Forge ends an agreed draw), then the waiting inputs released, as Forge's own client does when the people in a game leave it. Open questions, and any the game asks while ending, get Forge's defaults. Every seat gets `gameover` with `draw` true. `noGame` when no game runs. |

`decision` on `ok`, `cancel` and `passUntilEndOfTurn` is the `decision` of the prompt the press is for. The adapter drops a press whose `decision` is not the current one, so a press that arrives late (from a second tab, or a countdown that ran out as the prompt changed) can't land on the next prompt. A press with no `decision` is taken as current.

Defaults for `stops`: `mine` is `MAIN1`, `COMBAT_DECLARE_ATTACKERS`, `MAIN2`; `theirs` is `COMBAT_DECLARE_BLOCKERS`, `END_OF_TURN`. Forge still stops for anything that needs a decision, such as blockers or a spell to respond to.

## Other host messages

| `type` | Fields | Meaning |
| --- | --- | --- |
| `toast` | `kind` (`info`, `error`, `flash`), `title`, `message` | Forge's messages and errors. `flash` means the click wasn't allowed. |
| `dice` | `player`, `sides`, `results` or `planar` | A roll of the dice, sent as it happens, from the events Forge's mobile client animates (`GameEventRollDice`, and `GameEventRollDie` for the planar die). `results` are the natural results in the order rolled, before any are ignored or changed; Forge's text of the final result follows as a `toast`. `planar` is `planeswalk`, `chaos` or `blank` for the planar die, with `sides` 6 and no `results`. `player` is the id of the player who rolled, worked out from each player's rolls this turn; absent when the adapter can't tell. |
| `gameover` | `winner`, `won`, `draw`, `winningTeam`, `turn`, `match` (key `gameover`) | The game ended. `won` says whether this seat won: `winner` is one player's name, which in a team game may be a teammate's. `winningTeam` is present in team games. `match`, for a match of several games (a start's `games`, a gauntlet round, a quest duel): `games`, `played` (this one included), this seat's player's `won` and `lost`, `draws` when there are any, and `over`. |
| `answered` | `id` | A question was answered (possibly in another tab); drop it |
| `error` | `message`, `code` | Something the app asked for failed; see [Errors](#errors). |
| `adventure` | `state`, `port`, `message` | Where starting Adventure has got to; see [Starting Adventure](#starting-adventure). |
| `gauntlets`, `gauntlet` | | Forge's gauntlets; see [Gauntlets](#gauntlets). |
| `seated` | `table`, `seat` | The connection plays at another table's seat now, or back at its own; see [Tables](#tables). |

## Forge's settings

Forge keeps some settings as preferences in its preferences file, shared with every Forge on the computer.

### Options' settings



```json
{ "t": "forgePrefs" }
```

Adapter → app:

```json
{ "type": "forgePrefs",
  "rules": { "mulligan": "London", "undo": "Free", "filteredHands": false, "aiSideboarding": "AI", "aiCheats": false, "aiTimeout": 5 },
  "ruleChoices": { "mulligan": ["London", "Vancouver", "Paris", "Original", "Houston"], "undo": ["Free", "Single step", "Off"],
    "aiSideboarding": ["AI", "Off", "Human For AI"], "aiTimeout": [5, 10, 60, 120, 240, 300, 600] },
  "ante": { "on": false, "matchRarity": false, "basicLands": false },
  "art": { "preferred": "LATEST_ART_ALL_EDITIONS", "smart": false, "choices": [ { "value": "LATEST_ART_ALL_EDITIONS", "label": "Latest art, any set" } ] },
  "imageLanguage": { "value": "en", "choices": [ { "code": "en", "name": "English" }, { "code": "ja", "name": "Japanese" } ] },
  "autoAiDecks": true, "recordReplays": true }
```

| Field | Forge's preference | Meaning |
| --- | --- | --- |
| `rules.mulligan` | `MULLIGAN_RULE` | Forge's mulligan rule (`MulliganDefs.MulliganRule`). |
| `rules.undo` | `UI_UNDO_MODE` | How much a person may undo: `Free`, `Single step` or `Off`. |
| `rules.filteredHands` | `FILTERED_HANDS` | Forge deals each player two opening hands and keeps the one with nearer the deck's average number of lands. |
| `rules.aiSideboarding` | `MATCH_AI_SIDEBOARDING_MODE` | Between games of a match the AI sideboards (`AI`), keeps its deck (`Off`), or a person sideboards for it (`Human For AI`). |
| `rules.aiCheats` | `UI_ENABLE_AI_CHEATS` | An AI whose profile cheats rigs its shuffles. |
| `rules.aiTimeout` | `MATCH_AI_TIMEOUT` | The most seconds the AI takes over one decision. |
| `ante` | `UI_ANTE`, `UI_ANTE_MATCH_RARITY`, `UI_ANTE_INCLUDE_BASIC_LANDS` | Playing for ante, in Quest and Adventure. |
| `art` | `UI_PREFERRED_ART`, `UI_SMART_CARD_ART` | The printing Forge takes for a card with none named: `preferred` is one of `choices`' values (Forge's `CardDb.CardArtPreference`). |
| `imageLanguage` | `UI_CARD_DOWNLOAD_LANG` | The language Forge downloads card pictures in, where Scryfall has the printing in it. |
| `autoAiDecks` | `UI_AUTO_AIDECK_SELECTION` | A random deck for an AI seat prefers decks the AI plays well (`start`'s `deck`). |
| `recordReplays` | `UI_RECORD_REPLAYS` | Forge records each game with one human player as a replay, in the `replays` folder of its data folder, which Forge's own app can play back. On by default. |

`rules` are Options' rules: every game whose start gives no `rules` plays by them (Adventure, Quest, gauntlets, Planar Conquest, puzzles, limited events, the app's matches), and `lobbyRules` starts from them. The adapter puts a game's rules in place as it starts: the mulligan rule, filtered hands and the AI's sideboarding are shared by every game on the adapter, as in Forge, so the tables of the app's matches play by one set.

```json
{ "t": "setForgePrefs", "rules": { "undo": "Single step" }, "ante": { "on": true }, "art": { "smart": true }, "imageLanguage": "ja", "autoAiDecks": false, "recordReplays": false }
```

Changes any of them; what it leaves out stays. The adapter saves them in Forge's preferences file and sends `forgePrefs` to every connection of its own. The art preference takes effect at once, the rules as the next game starts. A value Forge hasn't got gets `badMessage`.

`{ "t": "soundPrefs", "settings": { "sound": true, "volume": 0.5, "musicVolume": 0.3 } }` sets Forge\'s sound preferences (`UI_ENABLE_SOUNDS`, `UI_VOL_SOUNDS`, `UI_ENABLE_MUSIC`, `UI_VOL_MUSIC`) from its `sound`, `volume` and `musicVolume`, for Adventure's screen, which plays Forge's own sounds.

The adapter changes some preferences for itself and never saves them: a game's rules where its start changed them (undo, the AI's time limit), `UI_ALLOW_ORDER_GRAVEYARD_WHEN_NEEDED` (Always: the adapter answers each seat's question by its `prompts` setting) and `UI_MANA_LOST_PROMPT` (off: the app warns).

### Each person's prompts

App → adapter, for the seat, at the start of each game and whenever the person changes them:

```json
{ "t": "prompts", "interrupts": { "attackers": true, "opponentSpell": true, "targeting": false, "triggers": false, "reveal": false, "massRemoval": false },
  "graveyardOrder": "relevant" }
```

`interrupts` are what ends the seat's yield ([Yields](#yields)): being attacked, an opponent's spell or ability, the player or their permanents targeted, a triggered ability, a reveal, a spell that would destroy or exile many permanents (Forge's `YIELD_INTERRUPT_ON_*`, set for this seat alone). `graveyardOrder` is when the seat is asked the order of its cards going to the graveyard together: `never`, `relevant` (only while a card that cares about the order is in play: Forge's `Game.isGraveyardOrdered`) or `always`. An effect that reorders a graveyard always asks. What a message leaves out is the default shown. Something else gets `badMessage`.

## Starting Adventure

Only on a host whose `welcome` has `"startsAdventure": true`. Forge's Adventure runs in a process of its own: Forge takes one front end per process, and Adventure's is Forge's libGDX app, where the adapter's is headless. An app may start Adventure itself instead.

App → adapter:

```json
{ "t": "startAdventure" }
```

The adapter runs `FORGE_ADAPTER_ADVENTURE_COMMAND` with Adventure's screen streamed (`FORGE_ADAPTER_ADVENTURE_SCREEN=client`), unless an Adventure host already listens on its port, and answers with `adventure` messages:

| `state` | Meaning |
| --- | --- |
| `starting` | Adventure is starting. The first start builds Forge's libGDX modules, which takes minutes. |
| `ready` | Adventure's host answers on `port`, on this host's machine. The app connects to it there. |
| `failed` | It stopped before it was ready, or didn't start; `message` says why. |

The started Adventure stops with this host.

## Adventure's screen

Only on a host whose `welcome` has `"adventureScreen": true`.

`GET /adventure/screen` streams Adventure's window as MJPEG (`multipart/x-mixed-replace; boundary=frame`), at up to 30 frames a second and at most 1600 pixels wide. An `img` element shows it. The adapter reads a frame only while someone is watching. A new viewer gets the last frame at once.

The app sends its input on the WebSocket as `adventureInput` messages, in the DOM's terms. The adapter turns them into the GLFW events Forge's window would have had.

| `kind` | Fields | Meaning |
| --- | --- | --- |
| `move` | `x`, `y` | The pointer moved. `x` and `y` are fractions of the picture, 0 to 1; values outside are kept at its edge. |
| `down`, `up` | `x`, `y`, `button`, `mods` | A mouse button: `MouseEvent.button` (0 left, 1 middle, 2 right). |
| `wheel` | `x`, `y`, `dx`, `dy` | The wheel turned: `WheelEvent.deltaX` and `deltaY` in pixels, 100 to a notch. |
| `key` | `code`, `action`, `mods` | A key: `KeyboardEvent.code`, and `action` `down`, `up` or `repeat`. Codes the adapter doesn't know are dropped. |
| `text` | `text` | Text a key typed, for Forge's text fields. Control characters are dropped. |
| `focus` | `focused` | The app's window gained or lost focus. Forge mutes and ignores game controllers while unfocused, as for its own window. |

`mods` is `{ "shift", "ctrl", "alt", "meta" }`, each true or false. For example:

```json
{ "t": "adventureInput", "kind": "key", "code": "KeyW", "action": "down", "mods": { "shift": false, "ctrl": false, "alt": false, "meta": false } }
```

## Adventure's pictures

On any Adventure host. When a duel starts, the adapter takes the pictures Forge's match screen would show: the battle backdrop (`AdventureBackgroundResolver`) and the portraits Adventure's `DuelScene` gives the players. `GET /adventure/art?run={run}&duel={n}&name={name}` serves them, the backdrop as Forge's own image file (JPEG or PNG) and portraits as PNG at the sprite's own size, which is pixel art: draw them without smoothing. The state's `background` and each player's `avatar` are these URLs; each names one duel of one run of the adapter, so a browser may cache them. 404 for a name the current duel doesn't have.

## Downloading card images

Forge's Download Card Images (the screen Forge's mobile app opens from Files, `CardImageBrowserScreen`), for the app's Options. The adapter runs Forge's own job for it (`GuiDownloadFilteredCardImages`), which saves into Forge's image cache.

A `scope` says which cards, as Forge's screen offers them:

| Scope | Cards |
| --- | --- |
| `{ "kind": "all" }` | Every printing Forge has. The default when `scope` is left out. |
| `{ "kind": "format", "format": "Modern" }` | The printings of cards legal in one of Forge's formats (a name from `formats`; Forge's `GameFormat.getFilterRules`). |
| `{ "kind": "sets", "sets": ["M11", "ZEN"] }` | The printings in these sets (Forge's set codes; `GameFormat.getFilterPrinted`). |

```json
{ "t": "cardImages", "scope": { "kind": "format", "format": "Pauper" } }
```

Asks for the counts. The answer can take a few seconds (the adapter checks the file of every printing in the scope):

```json
{ "type": "cardImages", "scope": { "kind": "format", "format": "Pauper" },
  "formats": ["Standard", "Pioneer", "Modern", "Legacy", "Vintage", "Pauper"],
  "sets": [{ "code": "FDN", "name": "Foundations", "kind": "CORE", "year": 2024 }],
  "counts": { "total": 31205, "downloaded": 2210, "missing": 28995 },
  "run": { "state": "downloading", "done": 120, "total": 28995, "status": "120/28995 - 01:32:10 remaining.", "scope": { "kind": "all" } } }
```

`formats` are Forge's formats for filtering (`getFilterList`), `sets` every set Forge has but custom ones, newest first, with Forge's edition type as `kind`. `counts` are the printings in the scope, those with a picture and those without: a printing has one when its file is in Forge's image cache (`.full.jpg` or `.fullborder.jpg`), as Forge's job checks before downloading, so `missing` is what a run fetches. `run` is the current or last run, left out when there has been none.

```json
{ "t": "downloadCardImages", "scope": { "kind": "sets", "sets": ["DSK"] } }
{ "t": "cancelCardImages" }
```

`downloadCardImages` starts a run for the scope: Forge's job lists the missing pictures (syncing Scryfall's card data for sets it hasn't got, which can take minutes the first time) and downloads them one at a time. One run at a time; another `downloadCardImages` while one runs gets `{ "type": "error", "code": "busy" }`, a bad scope `badMessage`. While it runs, every connection gets `cardImages` with `scope` and `run` only, at most four a second. `run.state` is `preparing` (listing what is missing), `downloading`, `done`, `cancelled` or `failed`; `done` and `total` count pictures; `status` is Forge's own progress line, for showing as it is. `cancelCardImages` stops the run after the picture it is on.

## Settings

The app starts the adapter with these in its environment. All are optional.

| Variable | Meaning |
| --- | --- |
| `PORT` | The port to listen on, on `127.0.0.1` (default 7171). |
| `FORGE_ADAPTER_ASSETS_DIR` | Where the adapter builds what Forge sees as its install folder: a `res/` of links to Forge's. Default: a folder per process under the adapter's cache folder. |
| `FORGE_ADAPTER_FORGE_INSTALL` | A folder holding the app's own `res/`, used as it is: an app that adds cards, editions or block data to Forge's builds one (links to Forge's files with its own added) and names it here. Forge reads blocks and special boosters only from `res/`. |
| `FORGE_RES` | Where Forge's `res/` is. |
| `FORGE_ADAPTER_ADVENTURE_COMMAND`, `FORGE_ADAPTER_ADVENTURE_PORT` | The command that starts Forge's Adventure, a JSON array, and its port ([Starting Adventure](#starting-adventure)). Without them `welcome` has no `startsAdventure`. |
| `FORGE_ADAPTER_ADVENTURE_SCREEN` | `client`: Adventure's window stays hidden and its screen is streamed ([Adventure's screen](#adventures-screen)). |
| `FORGE_ADAPTER_ADVENTURE_SAVES` | Another folder for Adventure's saves (a copy of `adventure/`), to test without touching the real ones. |

Forge itself uses its own data and cache folders, the ones every Forge install on the computer shares ([`../README.md`](../README.md#folders)).

## Errors

`{ "type": "error", "code": "...", "message": "..." }`, to the connection that asked. Codes:

| Code | Meaning |
| --- | --- |
| `protocol` | The `hello`'s protocol version isn't the adapter's. The error's `protocol` is the adapter's, and the connection is not welcomed. |
| `badMessage` | The adapter could not use a message. |
| `noGame` | No game is running for the message, or no such table. |
| `illegalDeck` | A deck breaks the mode's rules. |
| `setupFailed`, `setupCancelled` | A game or event could not start, or its setup was cancelled. |
| `changeFailed` | `changeSeat` could not change the seat. |
| `deckFailed`, `deckExists` | The deck editor's requests ([Making and editing decks](#making-and-editing-decks)). |
| `limitedFailed` | Limited events ([Limited events](#limited-events)). |
| `gauntletFailed` | [Gauntlets](#gauntlets). |
| `conquestFailed` | [Planar Conquest](#planar-conquest). |
| `noQuest`, `questName`, `questNoDeck`, `questCredits`, `questNoMatch`, `questFailed` | [Quest](#quest). |
| `noAdventure` | `startAdventure` on an adapter that can't. |
| `adventureBusy`, `adventureUnreachable`, `failed` | [Campaign decks](#campaign-decks). |
| `busy` | A card image download or a fork's build is already running. |
| `matchFailed` | One of the app's matches couldn't be played. |

## Not built yet

- A spectator view showing no seat's hidden cards. A connection can only watch a seat.
- Saving a draft half-way to go on with it later: a draft stopped before its end is lost.
- Planar Conquest's preferences screen, renaming a conquest, and the higher tiers of an event (Forge's map battles tier 0 only).
- Change-only state updates.
