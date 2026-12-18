# Cards and decks

## Cards

| Method | What it does |
| --- | --- |
| `forge.cards.list()` | Every card Forge knows, with what a search needs: name, set, type, cost, text, power and toughness, colours, rarity, legality. Fetched once and kept. About 34,000 cards. |
| `forge.cards.printings(name)` | Every printing of a card, newest first. |
| `forge.cards.tokenPrintings(script)` | Every printing of a token, newest first, by the script a deck's `tokens` name. Forge plays every token of a kind in one printing; an app that lets a player choose another shows the choice's `img` itself. |
| `forge.cards.known(names)` | Which of these names Forge has a card of: `{ known, unknown }`. |
| `forge.cards.imageUrl(key, { crop? })` | The URL of a card's picture for an `<img>`, from a card's `img`. Forge downloads it from Scryfall the first time. `crop` gives the art alone. |

## Decks

The player's own decks are Forge's: they live in Forge's decks folder and show in Forge's own deck editor.

| Method | What it does |
| --- | --- |
| `forge.decks.list()` | Forge's preconstructed decks (Commander ones too) and the player's own decks: `id`, `name`, `source`, `format`, `legal` (the formats it is legal in), `colors`, `cards`, `commanders`, `keyCard`, `editable`. |
| `forge.decks.get(id)` | A listed deck with every card's details. A campaign deck adds `campaign`: its save's `version`, what the character `owned`, and `adventureOpen`. |
| `forge.decks.campaignCards(save)` | The cards an Adventure character owns, for a campaign deck's editor: `owned` by name, and a printing of each. `save` is the deck's `campaign.save`. |
| `forge.decks.saveCampaign(id, { name, version, sections })` | Saves a campaign deck in its Adventure save, as Adventure's own deck editor would. Refused while Adventure has the save open (`adventureOpen`: call `adventure.saveAndQuit()` first) and when the save changed since `get` (`saveChanged`). |
| `forge.decks.describe(decklist)` | The same, for a deck the app keeps itself. |
| `forge.decks.check(deck, { lines? })` | Forge's checks: each kind's deck rules (size, copies, commanders, colour identity) and each of Forge's formats, with Forge's text for any problem. With `lines: true`, also the deck line by line as it would be saved with its `name`, `tags` and `comment`. |
| `forge.decks.facts(decklist, { format?, anyDeck? })` | What Forge knows of a deck and its cards, for deck rules of the app's own: its kind, Forge's checks, and each card's types, keywords, legality and printings. With `format`, `problem` says why the deck isn't legal in that Forge format; `anyDeck: false` also holds it to its kind's deck rules. |
| `forge.decks.limitedValues(dcks)` | Each deck's value as Forge rates a limited deck, for `.dck` texts. |
| `forge.decks.save({ name, kind, sections, id?, from?, tags?, comment?, replace? })` | Saves one of the player's decks. `kind` is its folder: `constructed`, `commander`, `brawl`... `id` saves over one; `from` copies a listed deck. Resolves with the id. |
| `forge.decks.delete(id)` | Deletes one of the player's decks. |
| `forge.decks.importText(text, kind?)` | Reads a decklist in text, as Forge's deck editor imports one: plain lists, MTG Arena, MTGO, MTGGoldfish, XMage. Resolves with `sections` and the lines Forge couldn't use (`problems`). |
| `forge.decks.exportText(decklist, { printings? })` | A deck as text, as Forge's editor exports it. |

A `Decklist` is `{ name, sections, tags?, comment? }`, with `sections` any of `Commander`, `Main` and `Sideboard`, each a list of `{ name, set?, art?, count }`. Without `set`, Forge uses its default printing.

## Campaign decks

The decks of the player's Adventure saves are listed with the others: `source` is `Campaign`, and `campaign` names the save, the slot, the character and their portrait. A campaign deck plays in any game; a seat playing one takes the character's name and portrait. Its editor uses only the cards the character owns:

```js
const deck = await forge.decks.get('campaign:Shandalar/1_save_slot/0');
const { owned } = await forge.decks.campaignCards(deck.campaign.save);
// ... change deck.sections, using at most owned[name] of each card, and basic lands freely ...
await forge.decks.saveCampaign(deck.id, { name: deck.name, version: deck.campaign.version, sections: deck.sections });
```

Adventure keeps its save in memory while it runs, and its next save would undo an edit, so a save is refused while the adapter's Adventure is open.

