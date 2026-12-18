# Errors

A request the adapter refuses rejects with a `ForgeError`. Its `code` says why:

| `code` | Why |
| --- | --- |
| `illegalDeck` | A deck breaks the format's rules. |
| `setupFailed` | The game couldn't start. |
| `noGame` | No game is running at that table. |
| `deckFailed`, `deckExists` | A deck couldn't be read or saved, or one of that name exists. |
| `badMessage` | The adapter couldn't use the request. |
| `badAnswer` | A question's answer had the wrong shape (thrown here, before sending). |
| `timeout`, `unreachable`, `closed` | The adapter didn't answer, couldn't be reached, or the connection closed. |
