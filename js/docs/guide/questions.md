# Answering questions

A `Question` is a choice Forge needs that a prompt can't make: targets from a list, modes, the order of triggers, combat damage, a name. Forge's game waits until it is answered. Answer it with the method for its `kind`:

| `kind` | Answer | |
| --- | --- | --- |
| `choose` | `q.choose(indexes)` | Between `q.min` and `q.max` options. `q.chooseNumber(n)` when `q.data.numbers` gives a range. |
| `confirm` | `q.confirm(yes)` | |
| `option` | `q.pick(index)` | One of several buttons. |
| `order` | `q.order(indexes)` | Every option, top first. |
| `assign` | `q.assign(amounts)` | One amount per option, adding up to `q.data.amount`. `'skip'` when `q.data.maySkip`. |
| `input` | `q.input(text)` | `null` cancels. |
| `reveal` | `q.done()` | The player has looked at the cards. |
| `sideboard` | `q.sideboard(counts)` | Between a match's games: for each of `q.data.cards`, how many go in the main deck. |

Each method checks the answer's shape (indexes in range, none twice, the right number) and throws a `ForgeError` without sending a wrong one. The question stays open after a thrown error.

`q.answerDefault()` answers any kind with Forge's default, the answer the adapter gives when the game ends or Forge's AI takes the seat over. An app with time limits uses it when a player's time is up.

Forge's own dialogs check some rules that the answer's shape doesn't: an `assign` for combat damage must give each blocker lethal damage before the next (`q.data.rules`, each option's `lethal`). Those checks are the app's, as they are in any client of Forge's.

`q.options` lists `{ label, card?, ref? }`. `card` is the card, when the option is one the seat may see; `ref` (`card:41`, `player:2`) points at something on the board. `q.data.purpose` marks questions drawn specially: `scry`, `surveil`, `libraryTop`, `x`.
