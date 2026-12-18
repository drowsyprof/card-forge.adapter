# The player seat

Forge's own single-player modes keep their saves in Forge's folders, so what is made here shows in Forge's own app and the other way round.

Their games are played at the adapter's main table by one seat: **`forge.player`**. It is a `Seat` like any other (see [Seats](./seats)), connected the first time it is used. Play its games through its events and actions.

Forge's questions while setting a mode up also come to `forge.player` as ordinary [questions](./questions): which packet to take, which block, a quest's booster, a conquest's name, a confirmation. Answer them as any question.

A method that starts a game resolves with a `Game` once Forge has started it. One mode game runs at a time; starting another ends the one before.
