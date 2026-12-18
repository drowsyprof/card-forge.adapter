import type { Connection, Message } from './connection.js';
import { Emitter } from './emitter.js';

/** A seat of a match: as a game's seat, its deck as `.dck` text. */
export interface TableMatchSeat {
  /** The deck, as `.dck` text. */
  deck: string;
  /** `human` (a connection plays it) or `ai`. */
  player: 'human' | 'ai';
  /** The player's name. */
  name?: string;
  /** Anything else a game's seat takes (an AI profile, the app's `data`...), as the adapter's protocol describes it. */
  [field: string]: unknown;
}

/** A match of two seats at a table of its own. */
export interface TableMatchSetup {
  /** The app's id for the match, which its events carry. */
  id: string;
  /** The two seats. */
  seats: [TableMatchSeat, TableMatchSeat];
  /** The people who play it: each a main table seat (`home`) and the match seat its connections move to (`at`). */
  people?: { home: number; at: number }[];
  /** The game type: `constructed`, `commander`, `draft`... */
  format?: string;
  /** Best of this many games. */
  gamesPerMatch?: number;
}

/** The events of `forge.tableMatches`. */
export interface TableMatchEvents extends Record<string, unknown> {
  /** A game of a match ended: the score so far, and whether the match is over. */
  game: { id: string; wins0: number; wins1: number; draws: number; over: boolean };
  /** The match's next game started. */
  started: { id: string; gameNo: number };
  /** The match's next game didn't start. */
  failed: { id?: string; message: string };
}

/**
 * Matches of two seats, each at a table of its own, played game after game as a Forge match is.
 * The adapter moves the people's connections to the match's table and back when it is over.
 */
export class TableMatches extends Emitter<TableMatchEvents> {
  readonly #control: Connection;
  /** @internal */
  constructor(control: Connection) {
    super();
    this.#control = control;
  }
  /** @internal */
  hear(m: Message): void {
    if (m.type === 'tableMatchGame') this.emit('game', { id: m.id, wins0: m.wins0 ?? 0, wins1: m.wins1 ?? 0, draws: m.draws ?? 0, over: !!m.over });
    else if (m.type === 'tableMatchStarted') this.emit('started', { id: m.id, gameNo: m.gameNo });
    else if (m.type === 'tableMatchFailed') this.emit('failed', { id: m.id, message: m.message ?? '' });
  }

  /** Starts a match and its first game; resolves with its table and the game's number. */
  async start(setup: TableMatchSetup): Promise<{ table: number; gameNo: number }> {
    const r = await this.#control.request({ t: 'tableMatch', ...setup }, { timeoutMs: 120_000 });
    return { table: r.table, gameNo: r.gameNo };
  }

  /** Starts the match's next game, when its last one is over. `started` or `failed` follows. */
  next(id: string): void { this.#control.send({ t: 'tableMatchNext', id }); }

  /** Stops the match and closes its table. */
  stop(id: string): void { this.#control.send({ t: 'tableMatchStop', id }); }
}

/** What `forge.matchDecks` asks for: the seats' decks, as a game's seats name them, or the last table draft's. */
export type MatchDecksRequest =
  | {
    /** Each seat's deck id and player. */
    seats: { deck: string; player: 'human' | 'ai' }[];
    /** Decklists the seats bring (as `start` takes them). */
    decks?: unknown[];
    /** A seed for random decks. */
    random?: number;
  }
  | {
    /** The last table draft's pod instead. */
    draft: true;
  };

/** @internal */
export async function matchDecks(control: Connection, request: MatchDecksRequest): Promise<Record<string, unknown>> {
  const { type: _t, ref: _r, ...rest } = await control.request({ t: 'matchDecks', ...request });
  return rest;
}
