# Limited events and drafts

Forge's Sealed, booster draft and Winston draft events: the player's pool and seven Forge AI decks.

| Method | What it does |
| --- | --- |
| `forge.limited.choices()` | What a draft can be made from: Forge's `blocks`, `fantasy` blocks, `cubes` and `chaos` themes. |
| `forge.limited.make(kind, pool, { block? })` | Makes an event: `kind` is `sealed`, `booster` or `winston`; `pool` is Forge's pool type: `Full`, `Block`, `Prerelease` (Sealed), `FantasyBlock`, `Custom` (Forge's cubes), `Chaos` (drafts) or `Import` (a CubeCobra cube). Forge asks `forge.player` its setup questions; `block` answers the block question by name. A draft sends a `pick` event for each pick. Resolves with the event once it is made. |
| `forge.limited.pick(index)` | Picks the card at `index` of the pack. |
| `forge.limited.takePile(take)` | In a Winston draft: take the pile, or pass it. |
| `forge.limited.cancel()` | Stops a draft. |
| `forge.limited.list()` | Every event: `kind`, `name`, `opponents`, `deck` and `pool` sizes, `sets`, `product`, `problem`. |
| `forge.limited.get(kind, name)` | An event: its `sections` (the deck in `Main`, the rest of the pool in `Sideboard`), its AI `opponents`, Forge's `problem` with the deck. |
| `forge.limited.save(kind, name, { main, commander? })` | Saves the deck: each card as many times as the pool has it, and any number of basic lands. |
| `forge.limited.delete(kind, name)` | Deletes an event, Forge's copy too. |
| `forge.limited.play(kind, name, { opponent?, rounds?, allowIllegal? })` | Plays the deck: one game against an AI deck, or a run of `rounds` against them in order. |
| `forge.limited.next()`, `quit()` | The run's next round; ending the run. |

| Event | Value | When |
| --- | --- | --- |
| `pick` | `{ product, round, rounds, pick, pass, players, pack, picked }` | A pick to make. Each card in `pack` has its index `i`. |
| `event` | `LimitedEvent` with `new` | An event was made or changed. |
| `run` | `{ round, rounds, wins, losses, played, over }` | A run of games went on. |

## Drafts with several people

A booster draft on Forge's own draft (its packs, its pick rules, its AI drafters) with several people at once. The app drives it: it calls `advance()` to open packs and let Forge's AI pick, `pick()` for each person, and keeps any pick clock of its own. When it is over, each person's picks are a [limited event](./limited) of their own, to build and play.

```js
const draft = await forge.drafts.start({
  pool: 'Block', product: 'Core Set 2020',
  drafters: [{ player: 'human', name: 'Ann' }, { player: 'ai' }, { player: 'human', name: 'Sam' }, { player: 'ai' }],
});
let view = await draft.advance();
// For each person's pod seat with a pack (view.seats[i].pack): await draft.pick(i, index)
```

| Member | What it is |
| --- | --- |
| `forge.drafts.start(setup)` | Sets up the draft and resolves once its pod is ready. `setup`: `drafters` in passing order (two to eight; `player` `human` or `ai`, `name`, `buildDeck` to have Forge build a person's deck from their picks), `pool`, `product` (by the name `forge.limited.choices()` lists), `packs` (each pack's set, for a block of several sets), `picks` (`NEVER`, `FIRST_PICK`, `ALWAYS` or `SET`). |
| `draft.seats` | Each pod seat's person, by their index among the human `drafters`; -1 for Forge's AI. |
| `draft.advance()` | Opens the next round's packs where due and lets Forge's AI pick. Resolves with the pod's view: each seat's `pack`, `picked` and `queue`, the `round`; `{ over: true }` when the draft is done. |
| `draft.pick(seat, index)` | A person's pod seat picks the card at `index` of the pack in front of it. |
| `draft.stop()` | Stops the draft. |
| `done` event | The events made, by the person's index. |
