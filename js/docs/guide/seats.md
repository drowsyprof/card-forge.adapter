# Playing a seat

A `Seat` connects as soon as `game.seat(n)` is called. `await seat.ready()` waits for that. Several programs can play the same seat: every one gets its events and any of them can act.

### Events

```js
seat.on('state', ({ me, game }) => draw(game));
```

| Event | Value | When |
| --- | --- | --- |
| `state` | `{ me, game }` | The game changed. `game` is the whole game as this seat may see it ([`GameState`](./seats#gamestate)); `me` is this seat's player id. |
| `prompt` | `Prompt` | Forge's input for the seat changed: what its two buttons do now and what a click does. |
| `question` | `Question` | Forge asks the seat something and waits for the answer. See [Questions](./questions). |
| `answered` | `Question` | A question was answered, here or from another program on the seat. |
| `message` | `{ kind, title, message }` | One of Forge's messages. `kind` is `info`, `error`, or `flash` when a click wasn't allowed. |
| `dice` | `DiceRoll` | Dice were rolled: `player`, `sides`, `results`, or `planar` for the planar die. |
| `seats` | `SeatInfo[]` | Someone joined or left a seat. |
| `started` | `{ gameNo, gameId }` | The next game of a match started. |
| `gameOver` | `GameResult` | The game ended: `won`, `winner`, `draw`, `turn`, and `match` for a match of several games. |
| `closed` | | The seat's connection closed. |

`seat.state`, `seat.prompt`, `seat.seats` and `seat.questions` hold the latest of each. `seat.decision` is the number of Forge's current decision: it goes up with each new input, so two prompts with the same number are the same decision.

### Prompts

The prompt is how almost every decision is made. Show `message` and the two buttons with Forge's labels; the player answers with the buttons or by clicking what `state.game.selection.targets` lists.

| `input` | The seat is | |
| --- | --- | --- |
| `InputPassPriority` | holding priority | `selection.actionable` lists the cards it can play now. |
| `InputConfirmMulligan`, `InputLondonMulligan` | keeping or mulliganing, then choosing cards to put on the bottom | `prompt.mulligan` says what keeping leaves. |
| `InputPayMana`, `InputPayManaOfCostPayment` | paying a cost | Clicking a land or mana source pays. |
| `InputSelectTargets` | choosing targets | Click one of `selection.targets`. |
| `InputAttack` | declaring attackers | Click creatures, then OK. |
| `InputBlock` | declaring blockers | Click an attacker, then the creatures to block it with. |
| `InputSelectCardsFromList`, `InputSelectEntitiesFromList` | choosing cards or players | Click one of `selection.targets`. |
| `InputConfirm` | answering yes or no | The two buttons. |
| `null` | waiting for someone else | The buttons are disabled. |

### Actions

Each does what a click does in Forge's own client, and resolves once sent. What happens shows up in the next `state` and `prompt`.

| Method | What it does |
| --- | --- |
| `ok()` | The prompt's first button. |
| `cancel()` | The prompt's second button. |
| `clickCard(id)` | Click a card: cast it, play it, activate it, target it, attack or block with it, pay with it. |
| `clickPlayer(id)` | Click a player: target them or attack them. |
| `clickStackItem(id)` | Click an item on the stack. |
| `payWithMana(color)` | Pay one mana of a type (`W`, `U`, `B`, `R`, `G`, `C`) from the pool towards the cost being paid. |
| `attackWithEverything()` | Declare every creature that can attack. |
| `undo()` | Undo what Forge allows (mana tapped but not spent). `selection.undo` says when. |
| `passUntilEndOfTurn()` | Pass priority until the end of the turn. |
| `yieldUntil({ stack: true })`, `yieldUntil({ player, phase })` | Pass priority until the stack is empty, or until a step of a player's turn. |
| `stopYielding()` | End the yield. |
| `alwaysPass(yieldKey, on?)` | Always pass on an ability: a stack item's `yieldKey`. |
| `setStops({ mine, theirs })` | The phases where the seat gets priority with an empty stack, on its own turn and on others'. |
| `setPromptSettings({ interrupts, graveyardOrder })` | What ends the seat's yields, and when Forge asks the order of its cards going to the graveyard (`never`, `relevant`, `always`). |
| `concede()` | Concede. |
| `leave()` | Close this seat's connection. The seat stays in the game. |

`ok()`, `cancel()` and the yields are tied to the prompt they were pressed on: a press that arrives after the prompt changed does nothing.

### `GameState`

The fields an app usually draws. Every field is in the type definitions.

| Field | What it is |
| --- | --- |
| `turn`, `phase` | The turn number and Forge's phase name (`MAIN1`, `COMBAT_DECLARE_ATTACKERS`...). |
| `activePlayer`, `activeTeam` | Whose turn it is. |
| `players` | Each `Player`: `id`, `name`, `life`, `counters`, `mana` (the pool, by letter), `zones` (the cards this seat may see in each zone), `counts` (how many cards are in each), `opponents`, `priority`, `waiting`, `lost`, and commander details. |
| `stack` | The stack, top first: `id`, `text`, `kind` (`spell`, `activated`, `triggered`), `controller`, `source`, `targets`. |
| `combat` | Attackers, what each attacks, and its blockers. |
| `selection` | What the current prompt accepts: `targets`, `chosen`, `actionable` (cards that can be played now), `mana` (cards that can tap for mana now), `undo`. |
| `log` | The last entries of Forge's game log, oldest first. |
| `manaLost` | Passing now would lose floating mana. |

A `Card` has `id`, `name`, `cost`, `type`, `text`, `power`, `toughness`, `counters`, `keywords`, `tapped`, `damage`, `zone`, `controller`, `attachedTo`, and `img`, its picture's key for `forge.cards.imageUrl`. A card the seat may not see has only `id`, `hidden: true`, `tapped`, `controller`, `zone` and `attachedTo`.
