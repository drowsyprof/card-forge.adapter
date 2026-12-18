# Forge's settings

Forge's preferences, shared with Forge's own app.

| Method | What it does |
| --- | --- |
| `forge.settings.get()` | The rules every game plays by unless it sets its own (`rules`, with the values each can take in `ruleChoices`), ante, the printing Forge picks for a card with none named (`art`), the language card pictures download in, whether a random AI deck avoids cards the AI plays badly, and whether Forge records a replay of each game with one human player (`recordReplays`). |
| `forge.settings.gameRules(changes)` | The rules a game plays by with these changes to Forge's preferences: every rule, the rest filled in from the preferences. |
| `forge.settings.set(change)` | Changes any of them and saves them. Resolves with them all. |
