// Forge's own modes: Sealed and Jumpstart, puzzles, gauntlets, limited events and drafts, drafts with
// several people, Quest, Planar Conquest, boosters and card picture downloads. Their games are played
// at the adapter's main table, seat 0: `forge.player`. Forge's questions while setting a mode up (which
// block, which packet, a confirmation) come to that seat as ordinary questions.
import { ForgeError, type Connection, type Message } from './connection.js';
import { Emitter } from './emitter.js';
import type { Game } from './game.js';
import type { Seat } from './seat.js';
import type { CardDetails, Decklist, DeckCard } from './types.js';

/** @internal What a mode module needs of the Forge it belongs to. */
export interface ModeContext {
  control: Connection;
  /** The main table's seat 0, connected. */
  player(): Seat;
  /** The game at the main table, as a Game. */
  mainGame(): Game;
}

/** Errors a mode start may end in, which the adapter sends without a ref. */
const START_ERRORS = new Set(['setupFailed', 'setupCancelled', 'illegalDeck', 'noQuest', 'questNoDeck', 'questFailed', 'questNoMatch', 'conquestFailed', 'limitedFailed', 'gauntletFailed', 'busy']);

/** @internal Sends a message that starts a game at the main table, and resolves with the game once Forge has started it. */
export async function playOnMain(ctx: ModeContext, m: Record<string, unknown>, timeoutMs = 300_000): Promise<Game> {
  const player = ctx.player();
  await player.ready();
  return new Promise<Game>((resolve, reject) => {
    let timer: ReturnType<typeof setTimeout> | undefined;
    const done = () => { stopStarted(); stopError(); if (timer) clearTimeout(timer); };
    const stopStarted = player.once('started', () => { done(); resolve(ctx.mainGame()); });
    const stopError = ctx.control.listen(x => {
      if (x.type === 'error' && x.ref === undefined && START_ERRORS.has(x.code)) { done(); reject(new ForgeError(x.message, x.code)); }
    });
    if (timeoutMs) timer = setTimeout(() => { done(); reject(new ForgeError(`The game didn't start: ${String(m.t)}.`, 'timeout')); }, timeoutMs);
    ctx.control.send(m);
  });
}

/** Sends a message and resolves with the first message of `reply`'s type: the adapter answers these without a ref. */
function ask<T = Message>(ctx: ModeContext, m: Record<string, unknown>, reply: string | ((x: Message) => boolean), timeoutMs = 120_000): Promise<T> {
  return ctx.control.request(m, { reply, timeoutMs }) as Promise<T>;
}

/** Drops the transport's own fields from a message. */
function body<T>(m: Message): T {
  const { type: _t, key: _k, ref: _r, ...rest } = m;
  return rest as T;
}

/** A card as a mode lists it: the card list's fields, with how many. */
export type ModeCard = CardDetails & {
  /** How many copies. */
  count?: number;
};

// ---------- Sealed and Jumpstart ----------

/** A block Forge can deal Sealed or Jumpstart games from. */
export interface SealedBlock {
  /** The block's name, for `start`. */
  name: string;
  /** How many packets each deck is dealt from. */
  packs: number;
  /** How many packets Forge can open for the block. */
  packets: number;
  /** How many of the block's listed packets Forge can't open. */
  missingPackets?: number;
}

/** Sealed and Jumpstart games, dealt by Forge's Sealed generator. */
export class Sealed {
  readonly #ctx: ModeContext;
  /** @internal */
  constructor(ctx: ModeContext) { this.#ctx = ctx; }

  /** The Jumpstart-style blocks Forge can deal. */
  async blocks(): Promise<SealedBlock[]> {
    return (await ask<Message>(this.#ctx, { t: 'listBlocks' }, 'blocks')).forge ?? [];
  }

  /**
   * Deals and starts a game: `forge.player` plays a deck dealt from `block`, Forge's AI decks from
   * `opponents`' blocks. Forge asks `forge.player` to choose each packet, as questions.
   */
  start(block: string, opponents: string[]): Promise<Game> {
    return playOnMain(this.#ctx, { t: 'startSealed', block, opponents });
  }

  /** Gives up a setup that is waiting on a packet choice. */
  cancel(): void { this.#ctx.control.send({ t: 'cancelSetup' }); }
}

// ---------- Puzzles ----------

/** One of Forge's puzzles: a `.pzl` file's metadata. */
export interface Puzzle {
  /** The file's name without `.pzl`, for `start`. */
  id: string;
  /** Forge's name for the puzzle. */
  name: string;
  /** `win`, `survive`, `destroy`, `play`, `control` or `winBeforeOpponentsTurn`. */
  goal: string;
  /** Forge's own words for the goal. */
  goalText?: string;
  /** The turn number on which the goal's deadline falls. */
  turns?: number;
  /** `Common`, `Uncommon`, `Rare`, `Mythic` or `Special`; absent when the file has none. */
  difficulty?: string;
  /** Forge's description of the puzzle; absent when the file has none. */
  description?: string;
  /** Where the puzzle comes from, when the file says. */
  url?: string;
  /** The player makes the opponent's decisions too. */
  humanControl?: boolean;
  /** Forge has saved it as solved. */
  completed: boolean;
  /** Up to six cards the puzzle uses, to show as its art. */
  cards?: {
    /** The card's name. */
    name: string;
    /** The set code, when the file asks for one. */
    set?: string;
  }[];
}

/** Forge's puzzles: a board and a goal, against Forge's AI. */
export class Puzzles {
  readonly #ctx: ModeContext;
  /** @internal */
  constructor(ctx: ModeContext) { this.#ctx = ctx; }

  /** Every puzzle, unsolved first. */
  async list(): Promise<Puzzle[]> {
    return (await ask<Message>(this.#ctx, { t: 'listPuzzles' }, 'puzzles')).puzzles ?? [];
  }

  /** Starts a puzzle: `forge.player` against Forge's AI. Forge saves a win as solved. */
  start(id: string): Promise<Game> {
    return playOnMain(this.#ctx, { t: 'startPuzzle', puzzle: id });
  }
}

// ---------- Gauntlets ----------

/** One round's opponent in a gauntlet. */
export interface GauntletEvent {
  /** The opponent's name, or its deck's name. May be empty. */
  name: string;
  /** For a round played to the end of its match: the games won. */
  won?: number;
  /** For a round played to the end of its match: the games lost. */
  lost?: number;
}

/** A saved gauntlet or one of Forge's contests. */
export interface Gauntlet {
  /** The file's name, for `play`, `rename` and `delete`. */
  name: string;
  /** The name without Forge's `LOCKED_` prefix. */
  title: string;
  /** A gauntlet or a Commander gauntlet. */
  kind: 'gauntlet' | 'commander';
  /** The name of the player's deck; absent when it has none. */
  deck?: string;
  /** The rounds won. */
  completed: number;
  /** How many rounds the gauntlet has. */
  rounds: number;
  /** Forge's timestamp for the gauntlet. */
  timestamp?: string;
  /** The opponents, in round order. */
  events: GauntletEvent[];
}

/** The saved gauntlets, Forge's contests, and what a new gauntlet can be. */
export interface GauntletList {
  /** The player's saved gauntlets. */
  saved: Gauntlet[];
  /** Forge's contests. */
  contests: Gauntlet[];
  /** The deck types a quick gauntlet can draw opponents from, by kind. */
  deckTypes: {
    /** Forge's deck types for a quick gauntlet: `PRECONSTRUCTED_DECK`, `THEME_DECK`... */
    gauntlet: string[];
    /** Forge's deck types for a quick Commander gauntlet: `PRECON_COMMANDER_DECK`... */
    commander: string[];
  };
  /** Forge's own preference for games in each round's match. */
  gamesPerMatch: number;
  /** The fewest opponents a quick gauntlet may have. */
  minOpponents: number;
  /** The most opponents a quick gauntlet may have. */
  maxOpponents: number;
}

/** A gauntlet's progress, after each game. */
export interface GauntletProgress extends Gauntlet {
  /** The game's number. */
  gameNo: number;
  /** The round this game was in, from 0. */
  round: number;
  /** The games in each round's match. */
  gamesPerMatch: number;
  /** The round's games so far. */
  games: {
    /** The games won. */
    won: number;
    /** The games lost. */
    lost: number;
  };
  /** What happens next: `nextGame`, `nextRound`, `complete` or `failed`. */
  outcome?: 'nextGame' | 'nextRound' | 'complete' | 'failed';
}

/**
 * A new gauntlet: `quick` (opponents drawn from `deckTypes`), `commander` (a quick Commander gauntlet),
 * `custom` (a deck for each opponent, in round order) or `contest` (a copy of one of Forge's contests).
 * `deck` is the player's deck id.
 */
export type NewGauntlet =
  | {
    /** A quick gauntlet. */
    kind: 'quick';
    /** The player's deck id. */
    deck: string;
    /** How many opponents, 3 to 50. */
    opponents: number;
    /** The deck types Forge draws each opponent's deck from, from `GauntletList.deckTypes.gauntlet`. */
    deckTypes: string[];
    /** The games in each round's match. Without it, Forge's preference. */
    gamesPerMatch?: 1 | 3 | 5;
  }
  | {
    /** A quick Commander gauntlet. */
    kind: 'commander';
    /** The player's deck id. */
    deck: string;
    /** How many opponents, 3 to 50. */
    opponents: number;
    /** The deck types Forge draws each opponent's deck from, from `GauntletList.deckTypes.commander`. */
    deckTypes: string[];
    /** The games in each round's match. Without it, Forge's preference. */
    gamesPerMatch?: 1 | 3 | 5;
  }
  | {
    /** A deck chosen for each opponent. */
    kind: 'custom';
    /** The player's deck id. */
    deck: string;
    /** The opponents' deck ids, in round order, 3 to 50. */
    decks: string[];
    /** Whether it is a Commander gauntlet. */
    commander?: boolean;
    /** The games in each round's match. Without it, Forge's preference. */
    gamesPerMatch?: 1 | 3 | 5;
  }
  | {
    /** A copy of one of Forge's contests. */
    kind: 'contest';
    /** The player's deck id. */
    deck: string;
    /** The contest's `name` or `title`. */
    contest: string;
    /** The games in each round's match. Without it, Forge's preference. */
    gamesPerMatch?: 1 | 3 | 5;
  };

/** The events of `forge.gauntlets`, by name, with what each listener gets. */
export interface GauntletEvents extends Record<string, unknown> {
  /** A gauntlet's game started or ended. */
  progress: GauntletProgress;
}

/** Forge's gauntlets: a deck against a run of Forge AI opponents, a match per round. Saved in Forge's own files. */
export class Gauntlets extends Emitter<GauntletEvents> {
  readonly #ctx: ModeContext;
  /** @internal */
  constructor(ctx: ModeContext) {
    super();
    this.#ctx = ctx;
  }
  /** @internal */
  hear(m: Message): void { if (m.type === 'gauntlet') this.emit('progress', body<GauntletProgress>(m)); }

  /** The saved gauntlets and Forge's contests. */
  async list(): Promise<GauntletList> { return body<GauntletList>(await ask(this.#ctx, { t: 'listGauntlets' }, 'gauntlets')); }

  /** Makes a gauntlet, which Forge saves at once, and starts its first round. */
  start(g: NewGauntlet): Promise<Game> {
    this.#ctx.player();
    return playOnMain(this.#ctx, { t: 'startGauntlet', ...g });
  }

  /**
   * Goes on with a gauntlet: the next game of the round's match, or the next round. `deck` gives a
   * saved gauntlet with no deck one; `gamesPerMatch` changes its rounds' match length.
   */
  play(name: string, deck?: string, options: { gamesPerMatch?: 1 | 3 | 5 } = {}): Promise<Game> {
    return playOnMain(this.#ctx, { t: 'playGauntlet', name, ...(deck ? { deck } : {}), ...options });
  }

  /** Leaves the gauntlet after a game. */
  quit(): void { this.#ctx.control.send({ t: 'quitGauntlet' }); }

  /** Renames a saved gauntlet. Resolves with the list. */
  async rename(name: string, to: string): Promise<GauntletList> {
    return body<GauntletList>(await ask(this.#ctx, { t: 'renameGauntlet', name, to }, x => x.type === 'gauntlets' || (x.type === 'error' && x.code === 'gauntletFailed')));
  }

  /** Deletes a saved gauntlet's file. Resolves with the list. */
  async delete(name: string): Promise<GauntletList> {
    return body<GauntletList>(await ask(this.#ctx, { t: 'deleteGauntlet', name }, x => x.type === 'gauntlets' || (x.type === 'error' && x.code === 'gauntletFailed')));
  }
}

// ---------- Boosters ----------

/** A set Forge opens draft boosters of. */
export interface BoosterSet {
  /** The set's code, for `open`. */
  code: string;
  /** The set's name. */
  name: string;
  [field: string]: unknown;
}

/** Forge's boosters, opened as Forge's Booster Draft opens them. */
export class Boosters {
  readonly #ctx: ModeContext;
  /** @internal */
  constructor(ctx: ModeContext) { this.#ctx = ctx; }

  /** The sets Forge opens draft boosters of. */
  async sets(): Promise<BoosterSet[]> {
    return (await ask<Message>(this.#ctx, { t: 'boosterSets' }, 'boosterSets')).sets ?? [];
  }

  /** Opens `count` draft boosters of a set, as one list of cards. */
  async open(set: string, count = 1): Promise<ModeCard[]> {
    return (await this.#ctx.control.request({ t: 'openBoosters', set, count })).cards ?? [];
  }
}

// ---------- Card pictures ----------

/** Which cards' pictures: every printing, the printings legal in one of Forge's formats, or the printings in some sets. */
export type ImageScope =
  | {
    /** Every printing Forge has. */
    kind: 'all';
  }
  | {
    /** The printings of cards legal in one of Forge's formats. */
    kind: 'format';
    /** The format's name, from `ImageCounts.formats`. */
    format: string;
  }
  | {
    /** The printings in some sets. */
    kind: 'sets';
    /** Forge's set codes. */
    sets: string[];
  };

/** A run of Download Card Images. */
export interface ImageRun {
  /** `preparing` (listing what is missing), `downloading`, `done`, `cancelled` or `failed`. */
  state: 'preparing' | 'downloading' | 'done' | 'cancelled' | 'failed';
  /** The pictures done so far. */
  done: number;
  /** The pictures to do. */
  total: number;
  /** Forge's own progress line. */
  status?: string;
  /** The cards the run is for. */
  scope: ImageScope;
}

/** How many printings in a scope have a picture in Forge's image cache. */
export interface ImageCounts {
  /** The cards counted. */
  scope: ImageScope;
  /** Forge's formats, for a `format` scope. */
  formats: string[];
  /** Every set, newest first, for a `sets` scope. */
  sets: {
    /** Forge's set code. */
    code: string;
    /** The set's name. */
    name: string;
    /** Forge's edition type: `CORE`, `EXPANSION`... */
    kind: string;
    /** The set's year. */
    year: number;
  }[];
  /** The printings in the scope. */
  counts: {
    /** Every printing in the scope. */
    total: number;
    /** Those with a picture. */
    downloaded: number;
    /** Those without one: what a download fetches. */
    missing: number;
  };
  /** The current or last download. */
  run?: ImageRun;
}

/** The events of `forge.images`, by name, with what each listener gets. */
export interface ImageEvents extends Record<string, unknown> {
  /** A download's progress, at most four times a second. */
  progress: ImageRun;
}

/** Forge's Download Card Images: pictures for every printing in a scope, into Forge's image cache. */
export class Images extends Emitter<ImageEvents> {
  readonly #ctx: ModeContext;
  /** @internal */
  constructor(ctx: ModeContext) {
    super();
    this.#ctx = ctx;
  }
  /** @internal */
  hear(m: Message): void { if (m.type === 'cardImages' && m.run && !m.counts) this.emit('progress', m.run); }

  /** How many printings in the scope have a picture, and how many don't. Takes a few seconds. */
  async counts(scope: ImageScope = { kind: 'all' }): Promise<ImageCounts> {
    return body<ImageCounts>(await ask(this.#ctx, { t: 'cardImages', scope }, x => x.type === 'cardImages' && !!x.counts));
  }

  /**
   * Downloads the missing pictures in the scope, one at a time. Resolves when the download is over;
   * `progress` events come meanwhile. One download at a time.
   */
  download(scope: ImageScope = { kind: 'all' }): Promise<ImageRun> {
    return new Promise((resolve, reject) => {
      const stop = this.on('progress', run => {
        if (run.state === 'done' || run.state === 'cancelled' || run.state === 'failed') { stop(); stopErr(); resolve(run); }
      });
      const stopErr = this.#ctx.control.listen(x => {
        if (x.type === 'error' && (x.code === 'busy' || x.code === 'badMessage')) { stop(); stopErr(); reject(new ForgeError(x.message, x.code)); }
      });
      this.#ctx.control.send({ t: 'downloadCardImages', scope });
    });
  }

  /** Stops the download after the picture it is on. */
  cancel(): void { this.#ctx.control.send({ t: 'cancelCardImages' }); }
}

// ---------- Limited events ----------

/** A limited event's kind: its folder in Forge's decks folder. `questDraft` is the current quest's tournament deck. */
export type LimitedKind = 'sealed' | 'draft' | 'winston' | 'questDraft';

/** A limited event, as the list shows it. */
export interface LimitedEventSummary {
  /** The event's kind. */
  kind: LimitedKind;
  /** The event's name. */
  name: string;
  /** How many AI decks it has. */
  opponents: number;
  /** How many cards the player's deck has. */
  deck: number;
  /** How many cards the pool has. */
  pool: number;
  /** The edition codes of the pool's cards, basic lands aside. */
  sets: string[];
  /** What Forge opened or drafted it from. */
  product?: string;
  /** Forge's limited deck rules' complaint about the deck. */
  problem?: string;
}

/** A limited event: the player's deck and pool, and the AI decks. */
export interface LimitedEvent {
  /** The event's kind. */
  kind: LimitedKind;
  /** The event's name. */
  name: string;
  /** The deck in `Main` (and `Commander`), the rest of the pool in `Sideboard`. */
  sections: Decklist['sections'];
  /** The AI decks, each with its name and colours. */
  opponents: {
    /** The AI deck's name. */
    name: string;
    /** Its colours, as letters. */
    colors: string;
  }[];
  /** Forge's limited deck rules' complaint about the deck. */
  problem?: string;
  /** Whether the event is a Commander draft. */
  commanderDraft?: boolean;
  /** For a Commander draft: the cards the deck may take as commander. */
  commanders?: ModeCard[];
  /** For a Commander draft: the commanders a `partner` card may be paired with. */
  partners?: ModeCard[];
  /** The fewest cards the main deck may have under the event's rules. */
  mainMin?: number;
  [field: string]: unknown;
}

/** A pick to make in a draft. */
export interface DraftPick {
  /** A booster draft or a Winston draft. */
  draft: 'booster' | 'winston';
  /** What the draft opens. */
  product: string;
  /** The round, from 1. */
  round: number;
  /** How many rounds the draft has. */
  rounds: number;
  /** The pick number in this round. */
  pick: number;
  /** Which way this round's packs go. */
  pass: 'left' | 'right';
  /** The number of drafters, the player included. */
  players: number;
  /** The cards to pick from, each with its index `i`. In a Winston draft, the pile. */
  pack: (ModeCard & {
    /** The card's index, for `pick`. */
    i: number;
  })[];
  /** The cards picked so far. */
  picked: Decklist['sections'];
  /** Winston drafts: the pile looked at. */
  pile?: number;
  /** Winston drafts: how many cards each pile has. */
  piles?: number[];
  /** Winston drafts: the cards left in the deck. */
  deckLeft?: number;
  /** The draft's log so far, oldest first: Forge's lines for what draft-matters cards did. */
  log?: string[];
  /** Why the last pick was refused. */
  error?: string;
}

/** A run of games with an event's deck against its AI decks. */
export interface LimitedRunState {
  /** The event's kind. */
  kind: LimitedKind;
  /** The event's name. */
  event: string;
  /** The round being played, from 1. */
  round: number;
  /** How many rounds the run has. */
  rounds: number;
  /** The games won so far. A draw counts as neither. */
  wins: number;
  /** The games lost so far. */
  losses: number;
  /** The AI deck this round plays against, from 0. */
  opponent: number;
  /** The AI decks the run plays against, in order. */
  opponents: number[];
  /** The round's game has ended. */
  played: boolean;
  /** Whether the run is over. */
  over: boolean;
}

/** What a draft can be made from. */
export interface DraftChoices {
  /** The blocks and sets Forge's Block question lists, with their packs, sets and set combinations. */
  blocks: Record<string, unknown>[];
  /** The blocks Forge's Fantasy block question lists. */
  fantasy: Record<string, unknown>[];
  /** Forge's cubes and custom drafts. */
  cubes: {
    /** The cube's name. */
    name: string;
    /** How many packs each drafter opens. */
    packs: number;
    /** How many drafters. */
    players: number;
    /** Whether the cube has one of each card. */
    singleton?: boolean;
  }[];
  /** Forge's chaos themes. */
  chaos: {
    /** The theme's name. */
    name: string;
    /** Forge's tag for the theme. */
    tag: string;
  }[];
  /** The last CubeCobra id Forge imported. */
  lastCube?: string;
}

/** The events of `forge.limited`, by name, with what each listener gets. */
export interface LimitedEvents extends Record<string, unknown> {
  /** A pick to make, in a booster or Winston draft. Answer with `forge.limited.pick`. */
  pick: DraftPick;
  /** An event was made or changed. */
  event: LimitedEvent & {
    /** True when the event was just made. */
    new?: boolean;
  };
  /** A run of games went on: after each game. */
  run: LimitedRunState;
}

/**
 * Forge's Sealed, booster draft and Winston draft events, against seven Forge AI decks. Forge keeps
 * them in its decks folder, so they show in Forge's own client too.
 */
export class Limited extends Emitter<LimitedEvents> {
  readonly #ctx: ModeContext;
  /** @internal */
  constructor(ctx: ModeContext) {
    super();
    this.#ctx = ctx;
  }
  /** @internal */
  hear(m: Message): void {
    if (m.type === 'draft') this.emit('pick', body<DraftPick>(m));
    else if (m.type === 'limitedEvent') this.emit('event', body<LimitedEvent & { new?: boolean }>(m));
    else if (m.type === 'limitedRun') this.emit('run', body<LimitedRunState>(m));
  }

  /** What a draft can be made from: Forge's blocks, Fantasy blocks, cubes and chaos themes. */
  async choices(): Promise<DraftChoices> { return body<DraftChoices>(await ask(this.#ctx, { t: 'draftChoices' }, 'draftChoices')); }

  /**
   * Makes an event. `pool` is Forge's pool type: `Full`, `Block`, `Prerelease` (Sealed), `FantasyBlock`,
   * `Custom` (cubes), `Chaos` (drafts) or `Import` (a CubeCobra cube). Forge asks `forge.player` its
   * setup questions; `block` answers the one of which block by name. A draft then sends `pick` events.
   * Resolves with the event once it is made.
   */
  make(kind: 'sealed' | 'booster' | 'winston', pool: string, { block }: { block?: string } = {}): Promise<LimitedEvent> {
    this.#ctx.player();
    return new Promise((resolve, reject) => {
      const stop = this.on('event', e => { if (e.new) { stop(); stopErr(); resolve(e); } });
      const stopErr = this.#ctx.control.listen(x => {
        if (x.type === 'error' && x.ref === undefined && START_ERRORS.has(x.code)) { stop(); stopErr(); reject(new ForgeError(x.message, x.code)); }
      });
      this.#ctx.control.send({ t: 'startLimited', kind, pool, ...(block ? { block } : {}) });
    });
  }

  /** Picks the card at `index` of the pack. */
  pick(index: number): void { this.#ctx.control.send({ t: 'draftPick', i: index }); }
  /** In a Winston draft: takes the pile (`true`) or passes it (`false`). Passing the last pile takes the deck's top card. */
  takePile(take: boolean): void { this.#ctx.control.send({ t: 'draftPick', take }); }

  /** Stops a draft or a setup waiting on a question. */
  cancel(): void { this.#ctx.control.send({ t: 'cancelSetup' }); }

  /** Every limited event Forge has. */
  async list(): Promise<LimitedEventSummary[]> {
    return (await ask<Message>(this.#ctx, { t: 'limitedEvents' }, 'limitedEvents')).events ?? [];
  }

  /** An event, with its deck and pool. */
  async get(kind: LimitedKind, name: string): Promise<LimitedEvent> {
    return body<LimitedEvent>(await ask(this.#ctx, { t: 'getLimited', kind, name }, x => x.type === 'limitedEvent' && x.name === name));
  }

  /**
   * Saves the event's deck. It may take each card as many times as the pool has it, and any number of
   * basic lands; the rest of the pool goes to the sideboard.
   */
  async save(kind: LimitedKind, name: string, deck: { main: DeckCard[]; commander?: DeckCard[] }): Promise<LimitedEvent> {
    return body<LimitedEvent>(await ask(this.#ctx, { t: 'saveLimited', kind, name, main: deck.main, commander: deck.commander ?? [] },
      x => (x.type === 'limitedEvent' && x.name === name) || (x.type === 'error' && x.code === 'limitedFailed')));
  }

  /** Deletes an event, Forge's copy with it. Resolves with the events left. */
  async delete(kind: LimitedKind, name: string): Promise<LimitedEventSummary[]> {
    return (await ask<Message>(this.#ctx, { t: 'deleteLimited', kind, name }, 'limitedEvents')).events ?? [];
  }

  /**
   * Plays the event's deck against its AI decks: one game against `opponent` (or a random one), or a
   * run of `rounds` games against them in order. `run` events follow each game.
   */
  play(kind: LimitedKind, name: string, options: { opponent?: number; rounds?: number; allowIllegal?: boolean } = {}): Promise<Game> {
    return playOnMain(this.#ctx, { t: 'playLimited', kind, name, ...options });
  }

  /** The run's next round. */
  next(): Promise<Game> { return playOnMain(this.#ctx, { t: 'limitedNext' }); }

  /** Ends the run. */
  quit(): void { this.#ctx.control.send({ t: 'limitedQuit' }); }
}

// ---------- Drafts with several people ----------

/** One drafter's place in the draft's passing order. */
export interface Drafter {
  /** A person (`human`) or one of Forge's AI drafters (`ai`). */
  player: 'human' | 'ai';
  /** The name the other drafters see. */
  name?: string;
  /** Whether Forge builds the person's main deck from their picks when the draft ends. */
  buildDeck?: boolean;
}

/** A draft with several people to set up. */
export interface TableDraftSetup {
  /** The drafters, in passing order, two to eight. */
  drafters: Drafter[];
  /** Forge's pool type: `Full`, `Block`, `FantasyBlock`, `Custom`, `Chaos` or `Import`. */
  pool: string;
  /** What the pool offers, by name (a block, a cube, a chaos theme) or a CubeCobra id. */
  product?: string;
  /** Each pack's set code, in the order they open, for a block of several sets. */
  packs?: string[];
  /** Cards from each pack: `NEVER` (one), `FIRST_PICK`, `ALWAYS` or `SET` (the set's own rule). */
  picks?: 'NEVER' | 'FIRST_PICK' | 'ALWAYS' | 'SET';
}

/** The pod: each drafter's packs and picks. */
export interface PodView {
  /** The draft is done; its events are saved and `done` follows. The rest is absent then. */
  over?: boolean;
  /** How many seats the pod has. */
  size?: number;
  /** The round being drafted. */
  round?: number;
  /** How many rounds the draft has. */
  rounds?: number;
  /** Each pod seat: Forge's AI or a person, the size of the pack in front of it (`head`), the packs waiting (`queue`), and for a person the `pack` to pick from and what it has `picked`. */
  seats?: {
    /** Whether Forge's AI drafts here. */
    ai: boolean;
    /** The size of the pack in front of the seat. */
    head: number;
    /** The packs waiting. */
    queue: number;
    /** For a person: the pack to pick from. */
    pack?: ModeCard[];
    /** For a person: the cards picked. */
    picked?: ModeCard[];
  }[];
}

/**
 * A booster draft with several people, on Forge's own draft: Forge's packs, its picks rules and its AI
 * drafters. The app drives it: it calls `advance()` to open packs and let the AI pick, `pick()` for
 * each person, and keeps any pick clock of its own. When it is over, each person's picks are a
 * limited event of their own.
 */
export class TableDraft extends Emitter<{
  /** The draft is over: each person's limited event name, by drafter index. */
  done: Record<number, string>;
}> {
  /** The draft's id. */
  readonly id: string;
  /** Each pod seat's drafter index, -1 for Forge's AI. */
  readonly seats: number[];
  /** What the draft opens. */
  readonly product: string;
  readonly #ctx: ModeContext;
  /** @internal */
  constructor(ctx: ModeContext, ready: Message) {
    super();
    this.#ctx = ctx;
    this.id = ready.id;
    this.seats = ready.seats ?? [];
    this.product = ready.product ?? '';
  }
  /** @internal */
  hear(m: Message): void { if (m.type === 'tableDraftDone') this.emit('done', m.events ?? {}); }

  /** Opens the next round's packs where they are due and lets Forge's AI drafters pick. */
  async advance(): Promise<PodView> {
    const r = await this.#ctx.control.request({ t: 'podAdvance', id: this.id });
    return r.over ? { over: true } : r.view;
  }

  /** A pod seat picks the card at `index` of the pack in front of it. */
  async pick(seat: number, index: number): Promise<PodView> { return (await this.#ctx.control.request({ t: 'podPick', id: this.id, seat, index })).view; }

  /** Stops the draft. */
  async stop(): Promise<void> { await this.#ctx.control.request({ t: 'podStop', id: this.id }); }
}

/** Starts drafts with several people, and hears every one the adapter makes ready. */
export class TableDrafts extends Emitter<{
  /** A draft's pod is ready: one this connection started, or one another connection did. */
  ready: TableDraft;
}> {
  readonly #ctx: ModeContext;
  readonly #drafts = new Map<string, TableDraft>();
  /** @internal */
  constructor(ctx: ModeContext) { super(); this.#ctx = ctx; }
  /** @internal */
  hear(m: Message): void {
    if (m.type === 'tableDraftReady' && !this.#drafts.has(m.id)) {
      const d = new TableDraft(this.#ctx, m);
      this.#drafts.set(d.id, d);
      d.on('done', () => this.#drafts.delete(d.id));
      this.emit('ready', d);
    }
    for (const d of [...this.#drafts.values()]) d.hear(m);
  }

  /** The draft with this id, while it runs. */
  get(id: string): TableDraft | undefined { return this.#drafts.get(id); }

  /** Sets up a draft with Forge's own setup and resolves with it once its pod is ready. */
  start(setup: TableDraftSetup): Promise<TableDraft> {
    let person = 0;
    const seats: Record<string, unknown>[] = [];
    const names: Record<string, string> = {};
    const here: number[] = [];
    for (const d of setup.drafters) {
      if (d.player === 'ai') { seats.push({ ai: true }); continue; }
      const seat = person++;
      seats.push({ seat, ...(d.buildDeck ? { build: true } : {}) });
      here.push(seat);
      if (d.name) names[String(seat)] = d.name;
    }
    const m = { t: 'startTableDraft', pool: setup.pool, seats, names, here,
      setup: { ...(setup.product ? { product: setup.product } : {}), ...(setup.packs ? { packs: setup.packs } : {}), picks: setup.picks ?? 'SET', pickSeconds: 0, graceSeconds: 0 } };
    return new Promise((resolve, reject) => {
      const stopReady = this.once('ready', d => { stopError(); resolve(d); });
      const stopError = this.#ctx.control.listen(x => {
        if (x.type === 'error' && x.ref === undefined && START_ERRORS.has(x.code)) { stopReady(); stopError(); reject(new ForgeError(x.message, x.code)); }
      });
      this.#ctx.control.send(m);
    });
  }
}

// ---------- Quest ----------

/** A saved quest, as the list shows it. */
export interface QuestSummary {
  /** The quest's name. */
  name: string;
  /** Classic or Fantasy. */
  mode: 'classic' | 'fantasy';
  /** Whether it is a Commander quest. */
  commander: boolean;
  /** 0 easy, 1 medium, 2 hard, 3 expert. */
  difficulty: number;
  /** The matches won. */
  wins: number;
  /** The matches lost. */
  losses: number;
  /** The credits the player has. */
  credits: number;
  /** The player's rank, as `Level 1 - Mana Mage`. */
  rank: string;
  /** For a quest Forge can't read: why. Its figures are then absent. */
  problem?: string;
}

/** The quest's hub: everything Forge's quest screens show. */
export interface QuestState {
  /** Whether a quest is loaded. When false, nothing else is sent. */
  active: boolean;
  /** The quest's name. */
  name?: string;
  /** The player's rank, as `Level 0 - Confused Wizard`. */
  rank?: string;
  /** The player's level. */
  level?: number;
  /** Classic or Fantasy. */
  mode?: 'classic' | 'fantasy';
  /** Whether it is a Commander quest. */
  commander?: boolean;
  /** 0 easy, 1 medium, 2 hard, 3 expert. */
  difficulty?: number;
  /** The credits the player has. */
  credits?: number;
  /** The player's starting life in a match. */
  life?: number;
  /** The matches won. */
  wins?: number;
  /** The matches lost. */
  losses?: number;
  /** The current win streak. */
  streak?: number;
  /** The best win streak. */
  bestStreak?: number;
  /** The world the quest is in. */
  world?: string;
  /** Wins until the next challenge. */
  challengeIn?: number;
  /** The set unlock tokens the player has. */
  unlockTokens?: number;
  /** Whether the player can unlock a set now. */
  canUnlock?: boolean;
  /** The draft tokens the player has. */
  draftTokens?: number;
  /** Quest drafts finished first to fourth. */
  places?: number[];
  /** The deck the quest plays. */
  deck?: string;
  /** The quest's decks, each with its size, commander and Forge's quest deck rules' complaint. */
  decks?: {
    /** The deck's name. */
    name: string;
    /** How many cards it has. */
    cards: number;
    /** Its commander's name. */
    commander?: string;
    /** Forge's quest deck rules' complaint about it. */
    problem?: string;
  }[];
  /** The games in each match. */
  matchLength?: number;
  /** Fantasy: the pets and charms the player has. */
  loadout?: {
    /** Whether the player owns the plant. */
    plantOwned?: boolean;
    /** Whether the plant starts each match. */
    plant?: boolean;
    /** The pets the player owns. */
    pets?: string[];
    /** The pet that starts each match, or null for none. */
    pet?: string | null;
    /** The match lengths the charms allow. */
    matchLengths?: number[];
    /** The zeppelin's level. 1: it can fly. */
    zeppelin?: number;
  };
  /** The duels on offer now, played by their index `i`. */
  duels?: {
    /** The duel's index, for `playDuel`. */
    i: number;
    /** The duel's title. */
    title: string;
    /** The opponent's name. */
    opponent: string;
    /** Forge's difficulty, in lower case: `easy`, `medium`... */
    difficulty: string;
    /** Forge's description of the duel. */
    description?: string;
    /** The opponent's deck's name. */
    opponentDeck?: string;
    /** Whether the opponent is a random one. */
    random?: boolean;
  }[];
  /** Fantasy: the challenges on offer. */
  challenges?: {
    /** The challenge's id, for `playChallenge`. */
    id: string;
    /** The challenge's title. */
    title: string;
    /** Forge's difficulty, in lower case. */
    difficulty: string;
    /** Forge's description of the challenge. */
    description?: string;
    /** The credits it pays. */
    credits?: number;
    /** The opponent's starting life. */
    aiLife?: number;
    /** The player's starting life. */
    humanLife?: number;
    /** The name of the deck the challenge gives the player. */
    ownDeck?: string;
    /** Whether it can be played again. */
    repeatable?: boolean;
    /** Forge's persistent flag for the challenge. */
    persistent?: boolean;
    /** What it rewards, as Forge words it. */
    rewards?: string[];
  }[];
  [field: string]: unknown;
}

/** A new quest, as Forge's New Quest screen makes one. */
export interface NewQuest {
  /** The quest's name. */
  name: string;
  /** 0 easy, 1 medium, 2 hard, 3 expert. */
  difficulty: 0 | 1 | 2 | 3;
  /** Classic or Fantasy (life, challenges, pets and the bazaar). */
  mode: 'classic' | 'fantasy';
  /** Whether it is a Commander quest. */
  commander?: boolean;
  /** The world to start in, from `options()`. */
  world?: string;
  /** `Complete`, `Sanctioned` (with `format`), `Casual` (with `sets`), `Precon` (with `precon`), `DraftDeck`, `SealedDeck` or `Cube` (with `deck`). */
  pool: string;
  /** For a `Sanctioned` pool: the format. */
  format?: string;
  /** For a `Casual` pool: the set codes; none for every set. */
  sets?: string[];
  /** For a `Precon` pool: the starter deck. */
  precon?: string;
  /** For a `DraftDeck`, `SealedDeck` or `Cube` pool: the deck or cube. */
  deck?: string;
  /** `balanced` (with `colors`), `surprise`, `random` or `boosters` (with `boosters`). */
  distribution?: string;
  /** For `balanced`: the colours, any of `W U B R G C`. */
  colors?: string[];
  /** For `boosters`: how many, 1 to 99. */
  boosters?: number;
  /** Whether the starting pool includes artifacts. Default true. */
  artifacts?: boolean;
  /** Whether the player starts with every card of the pool's sets. */
  completeSet?: boolean;
  /** Whether the starting pool may have duplicates. */
  duplicates?: boolean;
  /** The prize pool: absent for the same as the starting pool, or `Complete`, `Sanctioned` or `Casual`. */
  prizes?: string;
  /** For `Sanctioned` prizes: the format. */
  prizeFormat?: string;
  /** For `Casual` prizes: the set codes. */
  prizeSets?: string[];
  /** Whether sets can be unlocked. Default true. */
  unlocks?: boolean;
}

/** What Forge's quest win/lose screen shows after a game. */
export interface QuestResult {
  /** The game's number. */
  gameNo: number;
  /** What was played: `duel` or `challenge`. */
  kind: string;
  /** The duel's or challenge's title. */
  title: string;
  /** The opponent's name. */
  opponent: string;
  /** Whether the player won the game. */
  won: boolean;
  /** Whether the match is over. */
  matchOver: boolean;
  /** Whether the player won the match, once it is over. */
  matchWon?: boolean;
  /** The games played in the match so far. */
  games: number;
  /** The match goes on: `continue()` plays its next game. */
  canContinue: boolean;
  /** The credits the player has now. */
  credits: number;
  /** The credits won or lost and their reasons, as Forge's win/lose screen words them. */
  messages: {
    /** The message's title. */
    title: string;
    /** The message's text. */
    text: string;
  }[];
  /** The cards won, each group with its title. */
  cards: {
    /** Forge's title for the group. */
    title: string;
    /** The cards. */
    cards: ModeCard[];
  }[];
  /** Whether the game was a quest draft tournament's. */
  draft?: boolean;
  /** In a quest draft tournament: whether the player has a match left. */
  matchesLeft?: boolean;
}

/** The events of `forge.quest`, by name, with what each listener gets. */
export interface QuestEvents extends Record<string, unknown> {
  /** The hub changed. */
  hub: QuestState;
  /** A game of a quest match ended. */
  result: QuestResult;
  /** Cards Forge shows outside a game: a booster bought, a quest draft's prizes. */
  cards: {
    /** Forge's title, as the booster's name. */
    title: string;
    /** Forge's text above the cards. */
    message?: string;
    /** The cards. */
    cards: ModeCard[];
  };
}

/** Forge's Quest mode, on Forge's own quest saves. Forge's questions during quest work come to `forge.player`. */
export class Quest extends Emitter<QuestEvents> {
  readonly #ctx: ModeContext;
  /** @internal */
  constructor(ctx: ModeContext) {
    super();
    this.#ctx = ctx;
  }
  /** @internal */
  hear(m: Message): void {
    if (m.type === 'quest') this.emit('hub', body<QuestState>(m));
    else if (m.type === 'questResult') this.emit('result', body<QuestResult>(m));
    else if (m.type === 'questCards') this.emit('cards', body<QuestEvents['cards']>(m));
  }

  #hub(m: Record<string, unknown>, also?: string): Promise<QuestState> {
    this.#ctx.player();
    return ask<Message>(this.#ctx, m, x => x.type === 'quest' || (!!also && x.type === also) || (x.type === 'error' && x.ref === undefined && /^quest|^noQuest|^illegalDeck/.test(x.code ?? ''))).then(x => body<QuestState>(x));
  }

  /** Every saved quest, and the current one's name. */
  async list(): Promise<{
    /** The current quest's name. */
    current?: string;
    /** Every saved quest. */
    quests: QuestSummary[];
  }> { return body(await ask(this.#ctx, { t: 'quests' }, 'quests')); }
  /** What Forge's New Quest screen offers: worlds, formats, starter decks and pools. */
  async options(): Promise<Record<string, unknown>> { return body(await ask(this.#ctx, { t: 'questOptions' }, 'questOptions')); }
  /** Makes a quest and makes it current. */
  create(q: NewQuest): Promise<QuestState> { return this.#hub({ t: 'questNew', ...q }); }
  /** Makes a saved quest current. */
  load(name: string): Promise<QuestState> { return this.#hub({ t: 'questLoad', name }); }
  /** Deletes a saved quest and its backup. */
  async delete(name: string): Promise<void> { await ask(this.#ctx, { t: 'questDelete', name }, 'quests'); }
  /** The current quest's hub. */
  hub(): Promise<QuestState> { return this.#hub({ t: 'quest' }); }

  /** The plant, the pet and the match length (Fantasy). */
  setLoadout(l: { plant?: boolean; pet?: string | null; matchLength?: number }): Promise<QuestState> { return this.#hub({ t: 'questLoadout', ...l }); }
  /** New challenges until the next match (Fantasy's zeppelin). */
  flyZeppelin(): Promise<QuestState> { return this.#hub({ t: 'questZeppelin' }); }
  /** Unlocks a set; Forge asks which. */
  unlockSet(): Promise<QuestState> { return this.#hub({ t: 'questUnlock' }); }
  /** Travels to another world; Forge asks which. */
  travel(): Promise<QuestState> { return this.#hub({ t: 'questTravel' }); }

  /** A quest deck with the player's whole collection. Without a name, a new deck. */
  async deck(name?: string): Promise<{
    /** The deck's name. */
    name: string;
    /** The cards, by section. */
    sections: Decklist['sections'];
    /** Forge's quest deck rules' complaint about it. */
    problem?: string;
    /** Whether it is a Commander deck. */
    commander: boolean;
    /** The player's whole collection, one entry per printing, with how many are owned. */
    pool: ModeCard[];
  }> {
    return body(await ask(this.#ctx, { t: 'questDeck', ...(name ? { name } : {}) }, 'questDeck'));
  }
  /** Saves a quest deck (`oldName` renames) and makes it the one the quest plays. */
  async saveDeck(d: { name: string; oldName?: string; main: DeckCard[]; sideboard?: DeckCard[]; commander?: DeckCard[] }): Promise<void> {
    await ask(this.#ctx, { t: 'questSaveDeck', sideboard: [], commander: [], ...d }, 'questDeck');
  }
  /** Deletes a quest deck. */
  deleteDeck(name: string): Promise<QuestState> { return this.#hub({ t: 'questDeleteDeck', name }); }
  /** Chooses the deck the duels play. */
  selectDeck(name: string): Promise<QuestState> { return this.#hub({ t: 'questSelectDeck', name }); }

  /** The spell shop: what it sells and what the player owns, priced by Forge. */
  async shop(): Promise<Record<string, unknown>> { return body(await ask(this.#ctx, { t: 'questShop' }, 'questShop')); }
  /** Buys items from the spell shop, by their `key`. A sealed product is opened, and its cards come as a `cards` event. */
  async buy(items: { key: string; count: number }[]): Promise<Record<string, unknown>> { return body(await ask(this.#ctx, { t: 'questBuy', items }, x => x.type === 'questShop' || (x.type === 'error' && x.code === 'questCredits'))); }
  /** Sells cards the player owns, by their `key`. */
  async sell(items: { key: string; count: number }[]): Promise<Record<string, unknown>> { return body(await ask(this.#ctx, { t: 'questSell', items }, 'questShop')); }
  /** Sells every card beyond a playset. */
  async sellExtras(): Promise<Record<string, unknown>> { return body(await ask(this.#ctx, { t: 'questSellExtras' }, 'questShop')); }

  /** The bazaar (Fantasy): what each stall sells now. */
  async bazaar(): Promise<Record<string, unknown>> { return body(await ask(this.#ctx, { t: 'questBazaar' }, 'questBazaar')); }
  /** Buys an item from a bazaar stall, by the stall's name and the item's index and name. */
  async bazaarBuy(stall: string, i: number, name: string): Promise<Record<string, unknown>> { return body(await ask(this.#ctx, { t: 'questBazaarBuy', stall, i, name }, x => x.type === 'questBazaar' || (x.type === 'error' && x.code === 'questCredits'))); }

  /** Plays a duel on offer, by its index and title. */
  playDuel(i: number, title: string, options: { allowIllegal?: boolean } = {}): Promise<Game> { return playOnMain(this.#ctx, { t: 'questPlay', kind: 'duel', i, title, ...options }); }
  /** Plays a challenge (Fantasy). */
  playChallenge(id: string, options: { allowIllegal?: boolean } = {}): Promise<Game> { return playOnMain(this.#ctx, { t: 'questPlay', kind: 'challenge', id, ...options }); }
  /** The match's next game, after a `result` with `canContinue`. */
  continue(): Promise<Game> { return playOnMain(this.#ctx, { t: 'questContinue' }); }
  /** Gives the match up: Forge counts it lost. */
  quit(): Promise<QuestState> { return this.#hub({ t: 'questQuit' }); }

  /** Quest drafts: Forge's draft events in Quest, eight players in a bracket. Those on offer and the current one. */
  async drafts(): Promise<Record<string, unknown>> { return body(await ask(this.#ctx, { t: 'questDrafts' }, 'questDrafts')); }
  /** Pays the fee and drafts, as `forge.limited`'s `pick` events; the deck is then the `questDraft` limited event. */
  joinDraft(i: number): void { this.#ctx.player(); this.#ctx.control.send({ t: 'questDraftJoin', i }); }
  /** Starts the draft's matches once Forge accepts the deck. */
  startDraftMatches(): void { this.#ctx.control.send({ t: 'questDraftStart' }); }
  /** Plays the player's next match of the draft. */
  nextDraftMatch(): Promise<Game> { return playOnMain(this.#ctx, { t: 'questDraftNext' }); }
  /** Leaves the draft, or collects its prizes once it is over. */
  leaveDraft(): void { this.#ctx.control.send({ t: 'questDraftLeave' }); }
  /** Spends a draft token on a quest draft; Forge asks which. */
  spendDraftToken(): void { this.#ctx.control.send({ t: 'questSpendToken' }); }
}

// ---------- Planar Conquest ----------

/** A saved conquest, as the list shows it. */
export interface ConquestSummary {
  /** The conquest's name. */
  name: string;
  /** Forge's share of every plane's events conquered, as `0%`. */
  progress: string;
  /** How many cards are unlocked. */
  cards: number;
  /** The Aether shards the player has. */
  shards: number;
  /** The current plane. */
  plane: string;
  /** The selected commander. */
  commander?: ModeCard;
  /** The selected planeswalker. */
  planeswalker?: ModeCard;
  /** Whether it is the conquest Forge last played. */
  current?: boolean;
}

/** The conquest: the plane's map, the events, the commanders and what the planeswalker has. */
export interface ConquestState {
  /** True when there is no conquest. Nothing else is sent then. */
  none?: boolean;
  /** The conquest's name. */
  name?: string;
  /** The Aether shards the player has. */
  shards?: number;
  /** The planeswalk emblems the player has. */
  emblems?: number;
  /** Forge's share of every plane's events conquered, as `0%`. */
  progress?: string;
  /** The selected planeswalker. */
  planeswalker?: ModeCard;
  /** The current plane's map: regions stacked from the first (the bottom of Forge's map), each `rows` by `cols`. */
  plane?: {
    /** The plane's name. */
    name: string;
    /** The plane's label, as Forge shows it. */
    label: string;
    /** The rows in each region. */
    rows: number;
    /** The columns in each region. */
    cols: number;
    /** The regions, from the first, each with its colours and art. */
    regions: {
      /** The region's name. */
      name: string;
      /** Its colours, as letters. */
      colors: string;
      /** A card to show as its art. */
      art?: ModeCard;
    }[];
  };
  /** Where the planeswalker stands. */
  location?: {
    /** The region, from 0. */
    region: number;
    /** The row in the region. */
    row: number;
    /** The column in the region. */
    col: number;
  };
  /** One event per square of the map, with its status (`conquered`, `open` or `fog`) and its highest tier conquered. */
  events?: {
    /** The region, from 0. */
    region: number;
    /** The row in the region. */
    row: number;
    /** The column in the region. */
    col: number;
    /** The event's name. */
    name: string;
    /** Forge's description of the event. */
    description?: string;
    /** The opponent's name. */
    opponent?: string;
    /** Forge's game types the battle plays with, in lower case: `commander`, `planechase`... */
    variants?: string[];
    /** The event's avatar card. */
    avatar?: ModeCard;
    /** How Forge's map shows it: `conquered`, `open` (next to a conquered square, or the plane's first) or `fog`. */
    status: 'conquered' | 'open' | 'fog';
    /** The highest tier conquered, 0 to 3; -1 for none. */
    tier: number;
    /** The battles won here. */
    wins: number;
    /** The battles lost here. */
    losses: number;
  }[];
  /** The commanders the player has, each with its record, deck size and Forge's complaint about its deck. */
  commanders?: {
    /** The commander. */
    card: ModeCard;
    /** Where it comes from, as `Innistrad - Stensia`. */
    origin: string;
    /** The battles it has won. */
    wins: number;
    /** The battles it has lost. */
    losses: number;
    /** How many cards its main deck has. */
    deck: number;
    /** Forge's complaint about its deck. */
    problem?: string;
    /** Whether it is the commander chosen to battle with. */
    selected?: boolean;
  }[];
  /** The planeswalkers the player has; `selected` marks the current one. */
  planeswalkers?: (ModeCard & {
    /** Whether it is the current planeswalker. */
    selected?: boolean;
  })[];
  /** Chaos battles. */
  chaos?: {
    /** The chaos battles won. */
    wins: number;
    /** The chaos battles lost. */
    losses: number;
    /** Whether a chaos battle waits, to start with `battle({ chaos: true })`. */
    pending: boolean;
  };
  /** The battle being played, or waiting for its end screen's answer. */
  battle?: {
    /** The event's name. */
    event: string;
    /** The opponent's name. */
    opponent: string;
    /** Whether it is a chaos battle. */
    chaos: boolean;
    /** False while the battle is played; true while it waits for `endBattle`. */
    over: boolean;
  };
  /** Forge's statistics lines for the plane. */
  stats?: string[];
  /** After a move: the squares walked. */
  path?: {
    /** The region, from 0. */
    region: number;
    /** The row in the region. */
    row: number;
    /** The column in the region. */
    col: number;
  }[];
  [field: string]: unknown;
}

/** What Forge's conquest win/lose screen shows after a battle's game. */
export interface ConquestResult {
  /** Whether the player won the game. */
  won: boolean;
  /** Whether the battle's match is over. */
  matchOver: boolean;
  /** Whether it was a chaos battle. */
  chaos: boolean;
  /** The event's name. */
  event: string;
  /** The buttons: `continue` (a chaos battle's next game), `retry` (a lost event) or `quit`, each with Forge's label. */
  actions: {
    /** The button's code, for `endBattle`. */
    code: 'continue' | 'retry' | 'quit';
    /** Forge's label for it. */
    label: string;
  }[];
  /** True once the battle has ended. The rest is then absent. */
  done?: boolean;
}

/** The events of `forge.conquest`, by name, with what each listener gets. */
export interface ConquestEvents extends Record<string, unknown> {
  /** The conquest changed. */
  conquest: ConquestState;
  /** A battle's game ended: the buttons Forge's win/lose screen shows. Answer with `endBattle`. */
  result: ConquestResult;
  /** What a battle won: badges, the Chaos Wheel, boosters, shards. */
  rewards: {
    /** The event's name. */
    event: string;
    /** The rewards in order, each with its `kind`: `badge`, `commander`, `wheel`, `booster`, `shards`... Empty after a loss. */
    steps: Record<string, unknown>[];
  };
}

/** Forge's Planar Conquest, on Forge's own conquest saves. Forge's dialogs come to `forge.player`. */
export class Conquest extends Emitter<ConquestEvents> {
  readonly #ctx: ModeContext;
  /** @internal */
  constructor(ctx: ModeContext) {
    super();
    this.#ctx = ctx;
  }
  /** @internal */
  hear(m: Message): void {
    if (m.type === 'conquest') this.emit('conquest', body<ConquestState>(m));
    else if (m.type === 'conquestResult') this.emit('result', body<ConquestResult>(m));
    else if (m.type === 'conquestRewards') this.emit('rewards', body<ConquestEvents['rewards']>(m));
  }

  #conquest(m: Record<string, unknown>, reply = 'conquest'): Promise<ConquestState> {
    this.#ctx.player();
    return ask<Message>(this.#ctx, m, x => x.type === reply || (x.type === 'error' && x.ref === undefined && (x.code === 'conquestFailed' || x.code === 'setupCancelled'))).then(x => body<ConquestState>(x));
  }

  /** Every saved conquest. */
  async list(): Promise<ConquestSummary[]> { return (await ask<Message>(this.#ctx, { t: 'conquests' }, 'conquests')).conquests ?? []; }
  /** Makes a saved conquest current. */
  load(name: string): Promise<ConquestState> { return this.#conquest({ t: 'loadConquest', name }); }
  /** Deletes a saved conquest. Resolves with the conquests left. */
  async delete(name: string): Promise<ConquestSummary[]> { return (await ask<Message>(this.#ctx, { t: 'deleteConquest', name }, 'conquests')).conquests ?? []; }
  /** The planes a planeswalker can reach. */
  async planes(): Promise<Record<string, unknown>> { return body(await ask(this.#ctx, { t: 'conquestPlanes' }, 'conquestPlanes')); }
  /** A plane's commanders, for a new conquest. */
  async startingCommanders(plane: string): Promise<ModeCard[]> { return (await ask<Message>(this.#ctx, { t: 'conquestStartCommanders', plane }, 'conquestStartCommanders')).cards ?? []; }
  /** The planeswalkers a new conquest's commander can have. */
  async startingPlaneswalkers(plane: string, commander: string, set: string): Promise<ModeCard[]> { return (await ask<Message>(this.#ctx, { t: 'conquestStartPlaneswalkers', plane, commander, set }, 'conquestStartPlaneswalkers')).cards ?? []; }
  /** Makes a conquest and makes it current. Forge asks its name, as a question to `forge.player`. */
  create(c: { plane: string; commander: string; commanderSet: string; planeswalker: string; planeswalkerSet: string }): Promise<ConquestState> { return this.#conquest({ t: 'newConquest', ...c }); }
  /** The current conquest. */
  get(): Promise<ConquestState> { return this.#conquest({ t: 'conquest' }); }
  /** Moves the planeswalker to a square, along Forge's path. */
  move(region: number, row: number, col: number): Promise<ConquestState> { return this.#conquest({ t: 'conquestMove', region, row, col }); }
  /** Battles the event where the planeswalker stands, or the chaos battle the Chaos Wheel brought. */
  battle({ chaos = false }: { chaos?: boolean } = {}): Promise<Game> { return playOnMain(this.#ctx, { t: 'conquestBattle', ...(chaos ? { chaos } : {}) }); }
  /** Answers a battle's end screen: `continue`, `retry` or `quit` (which gives the rewards). */
  endBattle(action: 'continue' | 'retry' | 'quit'): void { this.#ctx.control.send({ t: 'conquestEnd', action }); }
  /** Chooses the commander to battle with. */
  chooseCommander(name: string, set: string): Promise<ConquestState> { return this.#conquest({ t: 'conquestCommander', name, set }); }
  /** Chooses the planeswalker, from the unlocked ones not in exile. */
  choosePlaneswalker(name: string, set: string): Promise<ConquestState> { return this.#conquest({ t: 'conquestPlaneswalker', name, set }); }
  /** Planeswalks to a plane, or unlocks it for emblems. */
  planeswalk(plane: string): Promise<ConquestState> { return this.#conquest({ t: 'conquestPlaneswalk', plane }); }
  /** A commander's deck, with the unlocked cards it can take. */
  async deck(commander: string, set: string): Promise<Record<string, unknown>> { return body(await ask(this.#ctx, { t: 'conquestDeck', commander, set }, 'conquestDeck')); }
  /** Saves a commander's deck. It may take each card as many times as it is unlocked, and basic lands. */
  async saveDeck(commander: string, set: string, main: DeckCard[]): Promise<Record<string, unknown>> { return body(await ask(this.#ctx, { t: 'saveConquestDeck', commander, set, main }, 'conquestDeck')); }
  /** The Aether: the plane's cards not yet unlocked, filtered, and the price of a pull. */
  async aether(filters: Record<string, string> = {}): Promise<Record<string, unknown>> { return body(await ask(this.#ctx, { t: 'conquestAether', filters }, 'conquestAether')); }
  /** Pulls a card from the Aether for shards. */
  async pull(filters: Record<string, string> = {}): Promise<Record<string, unknown>> { return body(await ask(this.#ctx, { t: 'conquestPull', filters }, x => x.type === 'conquestAether' || (x.type === 'error' && x.code === 'conquestFailed'))); }
  /** The unlocked cards, with what exiling or retrieving each is worth. */
  async collection(): Promise<Record<string, unknown>> { return body(await ask(this.#ctx, { t: 'conquestCollection' }, 'conquestCollection')); }
  /** Exiles cards for shards. Forge asks to confirm. */
  async exile(cards: { name: string; set: string; art?: number }[]): Promise<Record<string, unknown>> { this.#ctx.player(); return body(await ask(this.#ctx, { t: 'conquestExile', cards }, 'conquestCollection', 0)); }
  /** Retrieves cards from exile for shards. Forge asks to confirm. */
  async retrieve(cards: { name: string; set: string; art?: number }[]): Promise<Record<string, unknown>> { this.#ctx.player(); return body(await ask(this.#ctx, { t: 'conquestRetrieve', cards }, 'conquestCollection', 0)); }
  /** Forge's statistics for the plane and for every plane. */
  async stats(): Promise<{
    /** Forge's statistics lines for the current plane. */
    plane: string[];
    /** Its lines over every plane. */
    all: string[];
  }> { return body(await ask(this.#ctx, { t: 'conquestStats' }, 'conquestStats')); }
}
