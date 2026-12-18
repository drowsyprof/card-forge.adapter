# Boosters and card pictures

## Boosters

| Method | What it does |
| --- | --- |
| `forge.boosters.sets()` | The sets Forge opens draft boosters of. |
| `forge.boosters.open(set, count?)` | Opens boosters as Forge's Booster Draft opens them, as one list of cards. |

## Card pictures

Forge's Download Card Images, into Forge's image cache.

| Method | What it does |
| --- | --- |
| `forge.images.counts(scope?)` | How many printings in the scope have a picture and how many don't, with Forge's `formats` and `sets` for choosing a scope. Takes a few seconds. |
| `forge.images.download(scope?)` | Downloads the missing ones and resolves when done. One download at a time. |
| `forge.images.cancel()` | Stops after the current picture. |
| `progress` event | `{ state, done, total, status }`, at most four times a second. |

A scope is `{ kind: 'all' }` (the default), `{ kind: 'format', format: 'Modern' }` or `{ kind: 'sets', sets: ['M11', 'ZEN'] }`.
