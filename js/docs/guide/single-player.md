# Sealed, puzzles and gauntlets

## Sealed and Jumpstart

| Method | What it does |
| --- | --- |
| `forge.sealed.blocks()` | The Jumpstart-style blocks Forge can deal: `name`, `packs`, `packets`. |
| `forge.sealed.start(block, opponents)` | Deals and starts a game: `forge.player` gets a deck dealt from `block` (Forge asks it to choose each packet), Forge's AI decks dealt from each of `opponents`' blocks. |
| `forge.sealed.cancel()` | Gives up a setup waiting on a packet choice. |

## Puzzles

| Method | What it does |
| --- | --- |
| `forge.puzzles.list()` | Every puzzle, unsolved first: `id`, `name`, `goal`, `goalText`, `turns`, `difficulty`, `description`, `completed`, `cards`. |
| `forge.puzzles.start(id)` | Starts a puzzle: its board, its goal, `forge.player` against Forge's AI. Forge saves a win as solved. |

## Gauntlets

A deck against a run of Forge AI opponents, a match per round. Losing a round ends it.

| Method | What it does |
| --- | --- |
| `forge.gauntlets.list()` | The saved gauntlets (`saved`), Forge's contests (`contests`), and what a new one can have (`deckTypes`, `minOpponents`, `maxOpponents`). |
| `forge.gauntlets.start(gauntlet)` | Makes a gauntlet and starts its first round. The kinds of gauntlet are listed after this table. |
| `forge.gauntlets.play(name, deck?, { gamesPerMatch? })` | Goes on: the next game of the round's match, or the next round. `gamesPerMatch` changes the match length from here on. |
| `forge.gauntlets.quit()` | Leaves the gauntlet after a game. |
| `forge.gauntlets.rename(name, to)`, `delete(name)` | As Forge's own load screen. |

| Event | Value | When |
| --- | --- | --- |
| `progress` | `{ name, round, rounds, games, outcome, events }` | A game of the gauntlet starts or ends. After a game, `outcome` is `nextGame`, `nextRound`, `complete` or `failed`. |

`start` takes one of:

```js
{ kind: 'quick', deck: 'mine:constructed/Infect', opponents: 3, deckTypes: ['PRECONSTRUCTED_DECK'] }
{ kind: 'commander', deck: 'mine:commander/Atraxa', opponents: 3, deckTypes: ['PRECON_COMMANDER_DECK'] }
{ kind: 'custom', deck: 'mine:constructed/Swarm', decks: ['mine:constructed/Elves', 'mine:constructed/Burn', 'mine:constructed/Tron'] }
{ kind: 'contest', deck: 'mine:constructed/Swarm', contest: 'DotP Preconstructed' }
```

each with an optional `gamesPerMatch` of 1, 3 or 5.
