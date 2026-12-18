# Getting started

## 1. Run the adapter

In the adapter's folder:

```bash
npm start
```

The first run downloads and builds Forge, which takes about a minute and a half. The adapter then listens on `http://localhost:7171`. `PORT` changes the port.

On macOS, the Java and Maven it needs: `brew install openjdk@17 maven`.

## 2. Add the library

```bash
npm install forge-adapter-client
```

## 3. Connect

```js
import { connectForge } from 'forge-adapter-client';

const forge = await connectForge('http://localhost:7171');
console.log(forge.version);      // Forge's version
console.log(forge.aiProfiles);   // how Forge's AI can play
```

`connectForge` resolves once Forge has loaded. Everything else is a property or method of the `Forge` it gives you.

## 4. Play a game

This plays a whole game against Forge's AI by passing every time and keeping the first options. It's not a good player, but it shows every part.

```js
const game = await forge.startGame({
  seats: [
    { deck: 'random', player: 'human', name: 'Me' },   // played by this program
    { deck: 'random', player: 'ai' },                    // played by Forge's AI
  ],
});

const me = game.seat(0);

// The prompt says what Forge is waiting for. OK passes priority, keeps the hand, confirms.
me.on('prompt', prompt => {
  if (prompt.okEnabled) me.ok();
});

// A question needs an answer before the game can go on.
me.on('question', q => {
  if (q.kind === 'choose') q.choose([0]);
  else if (q.kind === 'confirm') q.confirm(true);
  else if (q.kind === 'order') q.order(q.options.map((_, i) => i));
});

// The whole game as this seat sees it, after every change.
me.on('state', ({ game }) => {
  const [mine, theirs] = game.players;
  console.log(`Turn ${game.turn}: ${mine.life} to ${theirs.life}`);
});

me.on('gameOver', result => {
  console.log(result.won ? 'Won' : `Lost to ${result.winner}`);
  game.close();
  forge.close();
});
```

## The Forge object

### `connectForge(url)`

Connects to the adapter at `url` (such as `http://localhost:7171`) and resolves once Forge has loaded.

### `Forge`

| Property | Type | What it is |
| --- | --- | --- |
| `version` | `string` | Forge's version. |
| `aiProfiles` | `string[]` | How Forge's AI can play: `Default`, `Cautious`, `Reckless`, `Experimental`, `Hard`, `Hardest`. For a seat's `aiProfile`. |
| `vanguards` | `{ name, noAi? }[]` | Forge's Vanguard avatars. `noAi` marks the ones Forge's AI plays badly. |
| `avatars` | `{ index, url }[]` | Forge's player pictures, for a human seat's `avatar`. |
| `dataFolder`, `cacheFolder` | `string` | Forge's own folders: preferences, decks and saves; card pictures. |
| `url` | `string` | The adapter's address. |
| `routes` | `string[]` | The adapter's HTTP routes (`/img`, `/cards.json`...), for an app that serves pages in front of it. |
| `cards`, `decks` | | [Cards and decks](./cards-and-decks). |
| `settings` | | [Forge's settings](./settings). |
| `player` | `Seat` | The player of Forge's modes. See [The player seat](./modes). |
| `sealed`, `puzzles`, `gauntlets` | | [Sealed, puzzles and gauntlets](./single-player). |
| `limited`, `drafts` | | [Limited events and drafts](./limited). |
| `quest` | | [Quest](./quest). |
| `conquest` | | [Planar Conquest](./conquest). |
| `boosters`, `images` | | [Boosters and card pictures](./boosters-and-pictures). |
| `adventure` | | [Adventure](./adventure). |

| Method | What it does |
| --- | --- |
| `startGame(setup)` | Starts a game. See [Games](./games). |
| `game(table)` | A game already running at a table, to play or watch its seats. |
| `simulateMatch(setup, onGame?)` | Plays a match between two of Forge's AIs off-screen, as Forge's match simulator does, and resolves with the score: `{ winsA, winsB, draws }`. `setup`: the two `decks` as `.dck` text, `names`, `format`, `gamesPerMatch`, `needWinner`. |
| `matchDecks(request)` | Each seat's deck for a match as `.dck` text, checked as a game's decks are: `{ seats, decks?, random? }` (seats as a game's, `deck` and `player`) or `{ draft: true }` for the last table draft's pod (its `players` and `format`). |
| `tableMatches` | Matches of two seats at a table of their own: `start({ id, seats, people?, format?, gamesPerMatch? })` resolves with `{ table, gameNo }`; `next(id)` starts the next game; `stop(id)` closes the table. Events: `game` (`id`, `wins0`, `wins1`, `draws`, `over`), `started` (`id`, `gameNo`), `failed` (`message`). |
| `raw` | The low-level connection, for adapter messages the library doesn't wrap: `raw.request(message)`, `raw.send(message)`, `raw.listen(listener)` (every message but answers to requests), `raw.observe(listener)` (every message, answers included). |
| `close()` | Closes the connection. Running games go on. |

| Event | Value | When |
| --- | --- | --- |
| `decksChanged` | `DeckListing[]` | A deck was saved or deleted. |
| `closed` | | The connection closed. |

Every object with events works the same way: see [Events](./events).

## Next

- [Starting games](./games): formats, matches, variants, several games at once.
- [Playing a seat](./seats): what the state and the prompt hold, and every action.
- [Answering questions](./questions): each kind of question.

In TypeScript, every function, event and field is typed: the [API reference](/api/) is generated from the same types.
