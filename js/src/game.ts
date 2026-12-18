import type { Connection } from './connection.js';
import { Seat } from './seat.js';
import type { Card, SeatInfo } from './types.js';

/** A player's own zone, for the game tools. */
export type ToolZone = 'Library' | 'Hand' | 'Battlefield' | 'Graveyard' | 'Exile' | 'Command';

/** A game Forge is playing. Play its human seats with `seat(n)`. */
export class Game {
  /** The table the game is at. Each table plays one game at a time. */
  readonly table: number;
  /** The game's number, unique while the adapter runs. A match's next game gets a new one. */
  number: number;
  /** The game's id: when it started and its number (`20261125-143012-3`), so ids sort by time. */
  id: string;
  /** Who sits where, as Forge has it. */
  seats: SeatInfo[];
  readonly #url: string;
  readonly #control: Connection;
  readonly #seats = new Map<number, Seat>();

  /** @internal */
  constructor(url: string, control: Connection, table: number, number: number, id: string, seats: SeatInfo[]) {
    this.#url = url;
    this.#control = control;
    this.table = table;
    this.number = number;
    this.id = id;
    this.seats = seats;
  }

  /**
   * A seat of the game, to play it from here (a human seat) or watch it (one Forge's AI plays). The
   * same `Seat` is returned for the same index until its connection closes. It connects at once; its events start when it has.
   */
  seat(index: number): Seat {
    let s = this.#seats.get(index);
    if (!s) {
      s = new Seat(this.#url, this.table, index);
      s.on('started', g => { this.number = g.gameNo; this.id = g.gameId; });
      s.on('seats', seats => { this.seats = seats; });
      // A seat whose connection closed is let go: the next call connects again.
      s.on('closed', () => { if (this.#seats.get(index) === s) this.#seats.delete(index); });
      this.#seats.set(index, s);
    }
    return s;
  }

  /** Starts the next game of a match, after a game that didn't end it. Forge asks each human seat to sideboard first, where the match allows it. */
  async nextGame(): Promise<void> {
    const r = await this.#control.request({ t: 'nextGame', table: this.table }, { timeoutMs: 120_000 });
    this.number = r.gameNo;
    this.id = r.gameId;
  }

  /** Ends the game for everyone still in it, as a draw. */
  async end(): Promise<void> {
    await this.#control.request({ t: 'endGame', table: this.table });
  }

  // ---------- Changing the game, as Forge's own Dev Mode does ----------

  /**
   * A player's cards in one of their zones, every card's face shown, hidden zones and the library's
   * order included. For an app's own rules, which may need what no seat may see.
   */
  async zoneCards(player: number, zone: ToolZone): Promise<Card[]> {
    return (await this.#control.request({ t: 'zoneCards', table: this.table, player, zone })).cards ?? [];
  }

  /**
   * Sets a script variable on a card (Forge's `Card.setSVar`). Card scripts can test for it
   * (`Card.HasSVar <name>`) or use it, so an app's own rules cards can tell cards apart by
   * something Forge's scripts can't test, such as rarity.
   */
  async setSVar(card: number, svar: string, value = 'True'): Promise<void> {
    await this.#control.request({ t: 'setSVar', table: this.table, card, svar, value });
  }

  /** Moves a card to a zone, as Forge's game action does (to the top of a library). */
  async moveCard(card: number, zone: ToolZone): Promise<void> {
    await this.#control.request({ t: 'moveCard', table: this.table, card, zone });
  }

  /**
   * A player's hand size: `max`, the maximum, and `starting`, the size Forge puts the maximum back to
   * when an effect on it ends (Forge sets both from the opening hand).
   */
  async setHandSize(player: number, { max, starting }: { max?: number; starting?: number }): Promise<void> {
    await this.#control.request({ t: 'setHandSize', table: this.table, player, ...(max !== undefined ? { max } : {}), ...(starting !== undefined ? { starting } : {}) });
  }

  /** Closes this game's seat connections. The game itself goes on until it ends or is closed. */
  leave(): void {
    for (const s of this.#seats.values()) s.leave();
    this.#seats.clear();
  }

  /** Ends the game if it is running and frees its table. Its seats can't be played after this. */
  async close(): Promise<void> {
    await this.#control.request({ t: 'closeGame', table: this.table });
    this.leave();
  }
}
