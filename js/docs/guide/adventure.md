# Adventure

Forge's Adventure mode needs a window and OpenGL, so the adapter runs it in a process of its own, with a second adapter inside it. Adventure's fights are games, played like any other. The adapter must be started with the command that launches Adventure (its `FORGE_ADAPTER_ADVENTURE_COMMAND`); `forge.adventure.available` says whether it was.

```js
const adventure = await forge.adventure.start(state => console.log(state)); // 'starting', then 'ready'
img.src = adventure.screenUrl;
canvas.onpointermove = e => adventure.input({ kind: 'move', x: e.offsetX / width, y: e.offsetY / height });
adventure.on('duel', game => { /* play it through adventure.player */ });
```

| Member | What it is |
| --- | --- |
| `forge.adventure.start(onState?)` | Starts Adventure, or uses one already running, and resolves once it answers. The first start builds Forge's Adventure modules, which takes minutes. |
| `forge.adventure.launch(onState?)` | Starts Adventure, or finds it running, without connecting to it, and resolves with the port of Adventure's own adapter, for an app that connects there itself (a page that moves to it, say). |
| `forge.adventure.saveAndQuit()` | Has a running Adventure save its game and quit, from this connection. Refused during a duel. |
| `forge.adventure.input(event)` | On a connection to the adapter inside Adventure (`forge.insideAdventure`): input for Adventure's screen, as `adventure.input` takes it. |
| `adventure.player` | The seat Adventure's duels are played from: the character's. |
| `adventure.screenUrl` | Adventure's screen as an MJPEG stream, for an `<img>`, when `adventure.streamsScreen`. |
| `adventure.input(event)` | Mouse and keyboard on the screen, in the DOM's terms: `move`, `down`, `up`, `wheel` (positions as fractions of the picture), `key` (`KeyboardEvent.code`, `down`, `up` or `repeat`), `text`, `focus`. |
| `adventure.saveAndQuit()` | Has Adventure save its game and quit. Refused during a duel. |
| `adventure.forge` | The adapter inside Adventure, a `Forge`: its cards and settings work as here. |
| `duel` event | A fight started: a `Game`. |
| `closed` event | Adventure quit or the adapter stopped. |
