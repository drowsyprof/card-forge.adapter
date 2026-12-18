# Planar Conquest

Forge's Planar Conquest on Forge's own conquest saves.

| Method | What it does |
| --- | --- |
| `forge.conquest.list()`, `load(name)`, `delete(name)` | The saved conquests. |
| `forge.conquest.planes()` | The planes a planeswalker can reach. |
| `forge.conquest.startingCommanders(plane)`, `startingPlaneswalkers(plane, commander, set)` | The choices for a new conquest. |
| `forge.conquest.create({ plane, commander, commanderSet, planeswalker, planeswalkerSet })` | Makes a conquest. Forge asks `forge.player` its name. |
| `forge.conquest.get()` | The conquest: the plane's regions and `events` (each `conquered`, `open` or `fog`), where the planeswalker stands, the commanders, the planeswalkers, shards and emblems. |
| `forge.conquest.move(region, row, col)` | Moves the planeswalker, along Forge's path. |
| `forge.conquest.battle({ chaos? })` | Battles the event where the planeswalker stands, or the chaos battle the Chaos Wheel brought. |
| `forge.conquest.endBattle(action)` | Answers a battle's end screen: `continue`, `retry` or `quit` (which gives the rewards). |
| `forge.conquest.chooseCommander(name, set)`, `choosePlaneswalker(name, set)`, `planeswalk(plane)` | |
| `forge.conquest.deck(commander, set)`, `saveDeck(commander, set, main)` | A commander's deck, from the unlocked cards. |
| `forge.conquest.aether(filters)`, `pull(filters)` | The Aether: the plane's locked cards, and pulling one for shards. |
| `forge.conquest.collection()`, `exile(cards)`, `retrieve(cards)` | The unlocked cards, and trading them for shards. Forge asks `forge.player` to confirm. |
| `forge.conquest.stats()` | Forge's statistics. |

| Event | Value | When |
| --- | --- | --- |
| `conquest` | the conquest | It changed. |
| `result` | `{ won, matchOver, event, actions }` | A battle's game ended: the buttons Forge's win/lose screen shows, for `endBattle`. |
| `rewards` | `{ event, steps }` | What a battle won: badges, the Chaos Wheel's spin, boosters, shards. |
