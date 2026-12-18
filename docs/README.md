# docs

| File | What it is |
| --- | --- |
| [`adapter-protocol.md`](adapter-protocol.md) | Every message, field and HTTP route the adapter serves, and its settings. An app is written against this. Its version number is `PROTOCOL` in `WebHost.java`; change both in the same commit as the code. |
| [`../js/README.md`](../js/README.md) | The JavaScript and TypeScript library: the functions an app calls instead of sending these messages. |
| [`engines.md`](engines.md) | Engines: the adapter built against one Forge, in a folder an app runs, and how to build and run one. |
| [`forge-forks.md`](forge-forks.md) | How an app switches the adapter to another fork of Forge, and how those builds are kept. |
| [`multi-table.md`](multi-table.md) | How the adapter plays several games at once, each at its own table. |
