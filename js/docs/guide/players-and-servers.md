# Players and your own server

An app with several players usually runs its own server between the players' apps and the adapter: to let people on other devices in (the adapter listens only on its own computer), to decide who may act for which seat, and to add rules and messages of its own. The library has both sides of that.

```
player's app ──connectForge(serverUrl, { seat })──► your server (ForgeRelay) ──► adapter
```

## The player's side

A player's app connects with `connectForge(url, { seat, table })`. The URL decides where: the adapter itself, or your server. The calls are the same either way.

```js
const forge = await connectForge('http://192.168.1.20:7171', { seat: 1 });
forge.player.on('state', s => draw(s));
await forge.player.clickCard(22);
const decks = await forge.decks.list();
```

On a player's connection, `forge.player` is the connection's own seat, and `forge.decks`, `forge.cards`, `forge.settings` and Forge's modes all work over it. `forge.start(setup)` starts a game at the main table. What only an app's own connection may do (`startGame`, the game tools) is refused.

## The server's side

Hand each player socket your WebSocket server accepts to a `ForgeRelay`. It carries the player's connection on to the adapter and lets you decide on the way. What you don't handle goes through unchanged.

```js
import { ForgeRelay } from 'forge-adapter-client';

const relay = new ForgeRelay('http://127.0.0.1:7171');
relay.onHello(player => { player.data.name = namesBySeat[player.seat]; });
relay.intercept('concede', (m, player, decide) => decide.refuse('notNow', 'Not in this format.'));
relay.transform('state', (m, player) => { m.game.round = currentRound; });
wss.on('connection', ws => relay.accept(ws));
```

| Method | What it does |
| --- | --- |
| `relay.accept(socket, data?)` | Takes a player's socket (the `ws` package's, or a WebSocket). `data` is yours, kept on the player as `player.data`. |
| `relay.onHello(handler)` | Runs when a player's `hello` arrives, once `player.table` and `player.seat` are known, before it goes on. |
| `relay.intercept(kind, handler)` | Decides what happens to a player's messages of a kind (`*` for all): `decide.pass(changed?)`, `decide.refuse(code, message)`, `decide.reply(type, fields)` or `decide.drop()`. Doing nothing passes it. A handler may be async; the player's later messages wait for it. |
| `relay.transform(kind, handler)` | Changes what players receive of a kind (`*` for all), in place or by returning another message; `null` keeps it from them. |
| `player.sendToAdapter(message)` | Sends a message on for the player, as if they had sent it. |
| `player.close()` | Closes the player's connection and the adapter's for them. |

The kinds are the adapter protocol's message types (its `docs/adapter-protocol.md`).

## Your app's own messages

Your app's own messages (chat, a lobby, anything Forge doesn't do) travel on the same connection. The library carries them without reading them; their names and contents are yours, and they never reach the adapter.

```js
// The player's app
forge.app.send('chat', { text: 'Good game!' });
const reply = await forge.app.request('joinTeam', { team: 2 });
forge.app.on('lobby', lobby => showLobby(lobby));

// Your server
relay.app.on('chat', (body, player) => { /* ... */ });
relay.app.on('joinTeam', (body, player, reply) => reply({ ok: true }));
relay.app.broadcast('lobby', lobbyNow);
player.sendApp('lobby', lobbyNow);
```

On the wire an app message is `{ "t": "app", "name", "body" }` from a player and `{ "type": "app", "name", "body" }` to one; a request's answer echoes its `ref`. Sent straight to the adapter, it is refused.
