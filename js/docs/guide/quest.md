# Quest

Forge's Quest mode on Forge's own quest saves.

| Method | What it does |
| --- | --- |
| `forge.quest.list()` | The saved quests and the current one. |
| `forge.quest.options()` | What a new quest can be: worlds, formats, starter decks, pools. |
| `forge.quest.create(quest)` | Makes a quest and makes it current: `name`, `difficulty` (0 to 3), `mode` (`classic` or `fantasy`), `commander`, `world`, `pool` and how it is dealt, prizes. |
| `forge.quest.load(name)`, `delete(name)` | |
| `forge.quest.hub()` | Everything the quest's screens show: credits, rank, life, record, decks, the `duels` on offer, the `challenges` (Fantasy), the loadout. |
| `forge.quest.deck(name?)`, `saveDeck(deck)`, `deleteDeck(name)`, `selectDeck(name)` | Quest decks, with the player's whole collection as `pool`. A deck takes each card as many times as the player owns it, and any number of basic lands. |
| `forge.quest.shop()`, `buy(items)`, `sell(items)`, `sellExtras()` | The spell shop, priced by Forge. A bought booster's cards come as a `cards` event. |
| `forge.quest.bazaar()`, `bazaarBuy(stall, i, name)` | The bazaar (Fantasy). |
| `forge.quest.setLoadout({ plant?, pet?, matchLength? })`, `flyZeppelin()`, `unlockSet()`, `travel()` | As the hub's buttons. Forge asks `forge.player` which set or world. |
| `forge.quest.playDuel(i, title)`, `playChallenge(id)` | Plays one: Forge's quest rules set the life, the pets and the cards in play. |
| `forge.quest.continue()`, `quit()` | After a game whose match isn't over: play its next game, or give the match up. |
| `forge.quest.drafts()`, `joinDraft(i)`, `startDraftMatches()`, `nextDraftMatch()`, `leaveDraft()`, `spendDraftToken()` | Quest drafts: Forge's draft events in Quest, eight players in a bracket. The draft runs as `forge.limited`'s `pick` events; the deck is then the `questDraft` limited event. |

| Event | Value | When |
| --- | --- | --- |
| `hub` | the hub | The quest changed. |
| `result` | `{ won, matchOver, canContinue, credits, messages, cards }` | A game of a quest match ended: what Forge's win/lose screen shows. |
| `cards` | `{ title, cards }` | Cards Forge shows outside a game: a booster bought, a quest draft's prizes. |
