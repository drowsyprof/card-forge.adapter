# Starting games

### `forge.startGame(setup: GameSetup): Promise<Game>`

Starts a game at a table of its own and resolves once Forge has started it. Any number of games can run at once.

```js
const game = await forge.startGame({
  mode: 'commander',
  games: 3,
  seats: [
    { deck: 'mine:commander/Atraxa', player: 'human', name: 'Ann' },
    { deck: { name: 'Burn', sections: { Main: [{ name: 'Lightning Bolt', count: 4 }, { name: 'Mountain', count: 20 }] } }, player: 'human' },
    { deck: 'random', player: 'ai', aiProfile: 'Hard' },
  ],
});
```

`GameSetup`:

| Field | Type | What it is |
| --- | --- | --- |
| `seats` | `SeatSetup[]` | One to six seats, in order. |
| `mode` | `string` | `constructed` (default), `commander`, `draft`, `commanderDraft`, or one of Forge's formats with deck rules: `brawl`, `oathbreaker`, `tinyleaders`, `duelcommander`, `modern`... A deck that breaks the format's rules fails the start with `illegalDeck`. |
| `allowIllegal` | `boolean` | Start even when a deck breaks the format's rules. |
| `games` | `1 \| 3 \| 5` | A match: best of this many. Default 1. |
| `sideboarding` | `boolean` | Whether players sideboard between a match's games. Default true. |
| `twoHeadedGiant` | `boolean` | Two-Headed Giant: four seats, the first two against the last two. |
| `teams` | `number[]` | A team number for each seat, for team games with separate life. |
| `sharedTeamTurns` | `boolean` | With `teams`: each team shares life and turns. |
| `variants` | `string[]` | Forge's variants: `archenemy`, `rumble` (Archenemy Rumble), `planechase`, `vanguard`, `momir`, `mojhosto`. |
| `archenemy` | `number` | In Archenemy, the archenemy's seat. |
| `avatars` | `string[]` | In Vanguard, each seat's avatar card name (`""` for the deck's own, else random). |
| `rules` | `Partial<GameRules>` | This game's rules, in place of Forge's preferences: `mulligan`, `undo`, `filteredHands`, `aiSideboarding`, `aiCheats`, `aiTimeout`. The values are listed by `forge.settings.get()`. |

`SeatSetup`:

| Field | Type | What it is |
| --- | --- | --- |
| `deck` | `string \| Decklist` | A deck id from `forge.decks.list()`; a decklist; `random` (one of Forge's preconstructed decks in the game's format); `random:generated` (a deck Forge builds); `random:user` (one of the player's own); `random:favorite` (one the player starred in Forge); `none` (no deck). |
| `player` | `'human' \| 'ai'` | `human`: played through `game.seat(n)`. `ai`: Forge's AI. Default `ai`. |
| `name` | `string` | The player's name. Without one, an AI takes its commander's name or `Forge`, and a human seat `You` or `Player n`. |
| `aiProfile` | `string` | One of `forge.aiProfiles`, or `random`. |
| `avatar` | `number` | A human seat's picture: an index of `forge.avatars`. |
| `sideboarding` | `boolean` | Whether Forge asks this seat to sideboard between games. |
| `startingLife`, `startingHand` | `number` | In place of the game type's. |
| `commandCards`, `battlefieldCards` | `string[]` | Cards the seat starts with in the command zone or on the battlefield: `"Name"` or `"Name\|SET"`. |

### `Game`

| Property | Type | What it is |
| --- | --- | --- |
| `table` | `number` | The table the game is at. |
| `number` | `number` | The game's number. The next game of a match gets a new one. |
| `id` | `string` | The game's id, such as `20261125-143012-3`. Ids sort by time. |
| `seats` | `SeatInfo[]` | Who sits where: `seat`, `name`, `player`, `deck`, `connected`, `aiProfile`. |

| Method | What it does |
| --- | --- |
| `seat(index)` | The `Seat` at that index, to play it (a human seat) or watch it. The same object each time. |
| `nextGame()` | Starts the next game of a match. Forge asks each human seat to sideboard first. Rejects when the match is over. |
| `end()` | Ends the game for everyone still in it, as a draw. |
| `close()` | Ends the game if it is running and frees its table. |
| `leave()` | Closes this program's seat connections. The game goes on, and Forge waits for its human seats. |

## Changing a game

For rules of your own that Forge has no setting for, a game can be changed while it runs, as Forge's own Dev Mode changes one. Each change runs in Forge's game thread, and every seat gets the game again.

| Method | What it does |
| --- | --- |
| `zoneCards(player, zone)` | A player's cards in a zone (`Library`, `Hand`, `Battlefield`, `Graveyard`, `Exile`, `Command`), every face shown, a library's top first. |
| `setSVar(card, svar, value?)` | Sets a script variable on a card. A card script can test for it with `Card.HasSVar <name>`, so your rules cards can find cards by something scripts can't test, such as `rarity`. |
| `moveCard(card, zone)` | Moves a card to that zone of its owner (the top of a library). |
| `setHandSize(player, { max?, starting? })` | A player's maximum hand size, and the size Forge puts it back to when an effect on it ends. |

```js
// Mark every uncommon or better card in a player's library for a rules card to stop on.
for (const card of await game.zoneCards(playerId, 'Library')) {
  if (['Uncommon', 'Rare', 'MythicRare'].includes(card.rarity)) await game.setSVar(card.id, 'WaveEnd');
}
```

Forge waits for a human seat as long as it takes. A seat nobody plays holds the game up.
