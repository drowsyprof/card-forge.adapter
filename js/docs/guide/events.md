# Events

Every event the library sends, by the object that sends it.

## Listening

Each object with events has `on`, `once` and `off`:

```js
const stop = seat.on('prompt', prompt => { /* ... */ });   // every time
seat.once('gameOver', result => { /* ... */ });            // the next time only
stop();                                                     // stops listening
seat.off('prompt', listener);                               // the same, by the listener
```

`on` and `once` return a function that stops the listener. A listener that throws doesn't stop the others.

In TypeScript, each event's value is typed: `seat.on('state', s => ...)` knows `s` is a `SeatState`.

## `Forge`

| Event | Value | When |
| --- | --- | --- |
| `decksChanged` | [`DeckListing[]`](/api/interfaces/DeckListing) | A deck was saved or deleted. The value is the whole deck list. |
| `deckFacts` | [`DeckFacts[]`](/api/interfaces/DeckFacts) | What Forge knows of listed decks, for deck rules of your own: every deck's facts when the connection opens, then those that changed. |
| `gameStarted` | `{ table, seats }` | A game started at a table, any table, and who sits where. |
| `gameRecord` | [`GameRecordEvent`](/api/type-aliases/GameRecordEvent) | A part of a game's record, for an app that keeps games: `start` (seats, decks, mode), `state` (the board with every card shown), `seatCards` (a deck as sideboarded), then `end` (result and Forge's log) or `abandon`. |
| `closed` | none | The connection to the adapter closed. |

## `Seat`

A seat sends these for the game it is in. `forge.player`, the seat Forge's modes are played from, is a `Seat` too.

| Event | Value | When |
| --- | --- | --- |
| `state` | [`SeatState`](/api/interfaces/SeatState) | The game changed. The value is the whole game as this seat may see it (`game`) and the seat's player id (`me`). See [Playing a seat](./seats#gamestate). |
| `prompt` | [`Prompt`](/api/interfaces/Prompt) | Forge's input for the seat changed: what its two buttons do now and what a click does. See [Playing a seat](./seats#prompts). |
| `question` | [`Question`](/api/classes/Question) | Forge asks the seat something and waits for the answer. See [Answering questions](./questions). |
| `answered` | [`Question`](/api/classes/Question) | A question was answered, by this program or another on the same seat. Close it in your interface. |
| `message` | [`ForgeMessage`](/api/interfaces/ForgeMessage) | One of Forge's messages to the player. `kind` is `info`, `error`, or `flash` when a click wasn't allowed. |
| `dice` | [`DiceRoll`](/api/interfaces/DiceRoll) | Dice were rolled: who rolled, the dice's sides, the results, or the planar die's face. |
| `seats` | [`SeatInfo[]`](/api/interfaces/SeatInfo) | Someone joined or left one of the game's seats. |
| `started` | `{ gameNo, gameId }` | A new game started at the seat's table: the next game of a match, or a mode's game on `forge.player`. |
| `gameOver` | [`GameResult`](/api/interfaces/GameResult) | The game ended: whether this seat won, the winner, whether it was a draw, the turn, and a match's score. |
| `closed` | none | The seat's connection closed. |

## `forge.gauntlets`

| Event | Value | When |
| --- | --- | --- |
| `progress` | [`GauntletProgress`](/api/interfaces/GauntletProgress) | A gauntlet's game started or ended. After a game, `outcome` is `nextGame`, `nextRound`, `complete` or `failed`. |

## `forge.limited`

| Event | Value | When |
| --- | --- | --- |
| `pick` | [`DraftPick`](/api/interfaces/DraftPick) | A pick to make in a booster or Winston draft. Answer with `forge.limited.pick(index)` or `takePile(take)`. |
| `event` | [`LimitedEvent`](/api/interfaces/LimitedEvent) | An event was made (`new: true`) or changed. |
| `run` | [`LimitedRunState`](/api/interfaces/LimitedRunState) | A run of games with an event's deck went on: after each game. |

## `TableDraft`

A draft with several people, from `forge.drafts.start()`, or from `forge.drafts.get(id)` and `forge.drafts`' `ready` event for one another connection started. `ready` fires for every draft whose pod is ready, with its `TableDraft`.

| Event | Value | When |
| --- | --- | --- |
| `done` | `Record<number, string>` | The draft is over. The value is each person's limited event name, by their index among the human drafters. |

## `forge.quest`

| Event | Value | When |
| --- | --- | --- |
| `hub` | [`QuestState`](/api/interfaces/QuestState) | The quest changed: credits, decks, duels on offer, the record. |
| `result` | [`QuestResult`](/api/interfaces/QuestResult) | A game of a quest match ended: what Forge's win/lose screen shows. `canContinue` means `forge.quest.continue()` plays the match's next game. |
| `cards` | `{ title, message?, cards }` | Cards Forge shows outside a game: a booster bought, a quest draft's prizes. |

## `forge.conquest`

| Event | Value | When |
| --- | --- | --- |
| `conquest` | [`ConquestState`](/api/interfaces/ConquestState) | The conquest changed. |
| `result` | [`ConquestResult`](/api/interfaces/ConquestResult) | A battle's game ended. `actions` are the buttons Forge's win/lose screen shows; answer with `forge.conquest.endBattle(action)`. |
| `rewards` | `{ event, steps }` | What a battle won, step by step: badges, the Chaos Wheel's spin, boosters, shards, emblems. |

## `forge.images`

| Event | Value | When |
| --- | --- | --- |
| `progress` | [`ImageRun`](/api/interfaces/ImageRun) | A card picture download's progress, at most four times a second: its state, how many are done, and Forge's progress line. |

## `Adventure`

From `forge.adventure.start()`.

| Event | Value | When |
| --- | --- | --- |
| `duel` | [`Game`](/api/classes/Game) | A fight started. Play it through `adventure.player`. |
| `closed` | none | Adventure quit, or the adapter stopped. |
