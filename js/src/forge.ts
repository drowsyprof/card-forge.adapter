import { Connection, ForgeError, type Message, type SocketLike } from './connection.js';
import { Emitter } from './emitter.js';
import { Game } from './game.js';
import { Seat } from './seat.js';
import { Adventure, startAdventure, launchAdventure } from './adventure.js';
import type { AdventureInput } from './adventure.js';
import { TableMatches, matchDecks, type MatchDecksRequest } from './matches.js';
import { Boosters, Conquest, Gauntlets, Images, Limited, Puzzles, Quest, Sealed, TableDrafts, playOnMain, type ModeContext } from './modes.js';
import type {
  CardDetails, DeckCheckResult, DeckDetails, DeckFacts, DeckListing, Decklist, GameState, Phase, Printing, SeatInfo, TokenPrinting,
} from './types.js';

/** A seat of a game to start. */
export interface SeatSetup {
  /**
   * The deck: an id from `forge.decks.list()`, a decklist, `'random'` (one of Forge's preconstructed decks in the
   * game's format), `'random:generated'` (a deck Forge builds), `'random:user'` (one of the player's
   * own) or `'random:favorite'` (one the player starred in Forge), or `'none'` (no deck at all).
   */
  deck: string | Decklist;
  /** `human`: a seat played through the library (`game.seat(n)`). `ai`: Forge's AI. Default `ai`. */
  player?: 'human' | 'ai';
  /** The player's name. Without one, Forge's AI takes its commander's name, and a human seat `You` or `Player n`. */
  name?: string;
  /** How Forge's AI plays: one of `forge.aiProfiles`, or `random`. */
  aiProfile?: string;
  /** A human seat's picture: one of `forge.avatars`, by index. */
  avatar?: number;
  /** Whether Forge asks this seat to sideboard between a match's games. Default true. */
  sideboarding?: boolean;
  /** Starting life, in place of the game type's. */
  startingLife?: number;
  /** The opening hand's size (0 for none). */
  startingHand?: number;
  /** Cards the seat starts with in the command zone: `"Name"` or `"Name|SET"`. */
  commandCards?: string[];
  /** Cards the seat starts with on the battlefield: `"Name"` or `"Name|SET"`. */
  battlefieldCards?: string[];
}

/** A game to start. */
export interface GameSetup {
  /** The seats, in order, one to six. */
  seats: SeatSetup[];
  /**
   * The game type or format: `constructed` (default), `commander`, `draft`, `commanderDraft`, or one
   * of Forge's formats with deck rules (`brawl`, `oathbreaker`, `modern`, ...).
   */
  mode?: string;
  /** Start even if a deck breaks the format's deck rules. */
  allowIllegal?: boolean;
  /** A match: best of 1 (default), 3 or 5. */
  games?: 1 | 3 | 5;
  /** Whether players sideboard between a match's games. Default true. */
  sideboarding?: boolean;
  /** Two-Headed Giant: four seats, the first two against the last two. */
  twoHeadedGiant?: boolean;
  /** One team number per seat, for team games with separate life. */
  teams?: number[];
  /** With `teams`: each team shares life and turns, as in Two-Headed Giant. */
  sharedTeamTurns?: boolean;
  /** Forge's variants: `archenemy`, `rumble` (Archenemy Rumble), `planechase`, `vanguard`, `momir`, `mojhosto`. */
  variants?: string[];
  /** In Archenemy: the archenemy's seat. */
  archenemy?: number;
  /** In Vanguard: each seat's avatar card name ("" for the deck's own, else random). */
  avatars?: string[];
  /** This game's rules, in place of Forge's preferences: see `forge.settings`. */
  rules?: Partial<GameRules>;
}

/** Rules Forge keeps as preferences, which a game can change for itself. */
export interface GameRules {
  /** Forge's mulligan rule: `London`, `Vancouver`, `Paris`, `Original` or `Houston`. */
  mulligan: string;
  /** How much a person may undo: `Free`, `Single step` or `Off`. */
  undo: string;
  /** Forge deals each player two opening hands and keeps the one nearer the deck's average number of lands. */
  filteredHands: boolean;
  /** Between a match's games the AI sideboards (`AI`), keeps its deck (`Off`), or a person sideboards for it (`Human For AI`). */
  aiSideboarding: string;
  /** An AI whose profile cheats rigs its shuffles. */
  aiCheats: boolean;
  /** The most seconds the AI takes over one decision. */
  aiTimeout: number;
}

/** Forge's own preferences that apply across games, as Forge's settings screen has them. */
export interface ForgeSettings {
  /** The rules every game plays by unless its start gives its own. */
  rules: GameRules;
  /** The values Forge offers for each rule, by the rule's name. */
  ruleChoices: Record<string, (string | number)[]>;
  /** Playing for ante, in Quest and Adventure. */
  ante: {
    /** Whether games are played for ante. */
    on: boolean;
    /** Forge's Match Ante Rarity preference (`UI_ANTE_MATCH_RARITY`). */
    matchRarity: boolean;
    /** Whether basic lands may be anted. */
    basicLands: boolean;
  };
  /** The printing Forge takes for a card with none named. */
  art: {
    /** One of `choices`' values (Forge's `CardDb.CardArtPreference`). */
    preferred: string;
    /** Forge's Smart Card Art preference (`UI_SMART_CARD_ART`). */
    smart: boolean;
    /** The art preferences Forge offers, each with its label. */
    choices: {
      /** The value, for `preferred`. */
      value: string;
      /** Forge's label for it. */
      label: string;
    }[];
  };
  /** The language Forge downloads card pictures in, where Scryfall has the printing in it. */
  imageLanguage: {
    /** The language's code, as `en`. */
    value: string;
    /** The languages Forge offers, each with its code and name. */
    choices: {
      /** The language's code. */
      code: string;
      /** The language's name. */
      name: string;
    }[];
  };
  /** A random deck for an AI seat prefers decks the AI plays well. */
  autoAiDecks: boolean;
  /** Forge records each game with one human player as a replay, in its data folder's `replays`, for Forge's own app to play back. */
  recordReplays: boolean;
}

/** Changes to Forge's preferences. What is left out stays. */
export interface ForgeSettingsChange {
  /** Changes to the rules every game plays by. */
  rules?: Partial<GameRules>;
  /** Changes to the ante preferences. */
  ante?: Partial<ForgeSettings['ante']>;
  /** Changes to the art preference. */
  art?: {
    /** One of `ForgeSettings.art.choices`' values. */
    preferred?: string;
    /** Forge's smart card art preference. */
    smart?: boolean;
  };
  /** The language code to download card pictures in. */
  imageLanguage?: string;
  /** Whether a random deck for an AI seat prefers decks the AI plays well. */
  autoAiDecks?: boolean;
  /** Whether Forge records each game with one human player as a replay. */
  recordReplays?: boolean;
}

/** The card list: every card Forge knows, as a deck editor searches it. */
export interface CardList {
  /** Each set: Forge's code and Scryfall's code. */
  editions: [string, string][];
  /** The words of Forge's type lines. */
  types: string[];
  /** Every card the editor searches, once each, as its default printing, with `q` (what a search matches), `legal`, `leads`, `alchemy` and `f` (its facts). */
  cards: (CardDetails & {
    /** The rest of what a search matches: Oracle `text`, `power`, `toughness`, `loyalty`, `keywords`, and every printing's `sets` and `rarities`. */
    q?: Record<string, unknown>;
    /** Where Forge allows the card: each kind whose deck rules take it, and each format whose card pool takes it. */
    legal?: string[];
    /** The kinds of deck the card can lead, by Forge. */
    leads?: string[];
    /** Whether it is one of Alchemy's rebalanced cards. */
    alchemy?: boolean;
    /** The card's facts for an app's own deck rules: its creature types, `legendary`, `partner`, its printings... */
    f?: Record<string, unknown>;
  })[];
}

/** A problem Forge had importing a line of a decklist. */
export interface ImportProblem {
  /** `unknownCard`, `unsupportedCard`, `unsupportedSection`, `notAllowed`, `limited`, `warning` or `unknownText`. */
  code: string;
  /** The line, as Forge read it. */
  line: string;
  /** Forge's text for the problem. */
  message: string;
}

/** The events of a `Forge`, by name, with what each listener gets. */
export interface ForgeEvents extends Record<string, unknown> {
  /** The deck list changed: a deck was saved or deleted. */
  decksChanged: DeckListing[];
  /**
   * What Forge knows of listed decks, for deck rules of the app's own: every deck's facts when the
   * connection opens, then the decks whose facts changed.
   */
  deckFacts: DeckFacts[];
  /** A game started at a table, and who sits where. */
  gameStarted: { table: number; seats: SeatInfo[] };
  /** A part of a game's record: what the game is made of, for an app that keeps games. See `GameRecordEvent`. */
  gameRecord: GameRecordEvent;
  /** The connection to the adapter closed. */
  closed: void;
}

/**
 * A part of a game's record, in the order a game makes them: `start` (the game's seats, decks and
 * mode), `state` (the board with every card shown, after changes), `seatCards` (a deck as sideboarded
 * between a match's games), then `end` (the result and Forge's game log) or `abandon` (the game was cut
 * off before its end).
 */
export type GameRecordEvent =
  | { kind: 'start'; table: number; info: Record<string, unknown> }
  | { kind: 'state'; table: number; id: string; game: GameState & { logLength?: number } }
  | { kind: 'seatCards'; table: number; seat: number; cards: Record<string, unknown> }
  | { kind: 'end'; table: number; id: string; result: Record<string, unknown>; log: string[] }
  | { kind: 'abandon'; table: number };

/** A match Forge's AIs played off-screen: wins for each deck, and draws. */
export interface SimulatedMatch {
  /** Games the first deck won. */
  winsA: number;
  /** Games the second deck won. */
  winsB: number;
  /** Games drawn. */
  draws: number;
}

/** A match between two of Forge's AIs, to play off-screen. */
export interface SimulatedMatchSetup {
  /** The two decks, as `.dck` text. */
  decks: [string, string];
  /** The two players' names. */
  names?: [string, string];
  /** The game type: `constructed` (default), `commander`, `draft` or `commanderDraft`. */
  format?: string;
  /** Best of this many games. Default 1. */
  gamesPerMatch?: number;
  /** Play on past a drawn match until someone wins a game. */
  needWinner?: boolean;
}

/** Forge's AI profiles, Vanguard avatars and player pictures, as Forge has them. */
export interface Avatar {
  /** Forge's avatar index. */
  index: number;
  /** The picture's URL. */
  url: string;
}

/** An app's own messages on a connection (`forge.app`), named by the app. */
export interface AppMessages {
  /** Sends one. */
  send(name: string, body?: unknown): void;
  /** Sends one and resolves with the body of the app server's answer (`AppMessage.reply`). */
  request(name: string, body?: unknown, timeoutMs?: number): Promise<unknown>;
  /** Hears the app server's messages of a name. Returns a function that stops it. */
  on(name: string, listener: (body: unknown) => void): () => void;
}

/** Where a player's connection sits, for `connectForge`, and how it connects. */
export interface PlayerAt {
  /** The seat's index at its table. */
  seat: number;
  /** The table; 0, the main table, by default. */
  table?: number;
  /** More fields for the `hello`, for an app's server in front of the adapter (a guest's key, say). */
  hello?: Record<string, unknown>;
  /** Makes the socket, in place of a WebSocket to the URL: an app's own channel to its server. */
  socket?: () => SocketLike;
  /** Hears every message on the connection from the start (the `welcome`, what comes before it, and answers to requests included). */
  listener?: (m: Message) => void;
}

/**
 * Connects to a running Forge adapter, or to an app's server in front of one (`ForgeRelay`), and
 * resolves once Forge has loaded. The URL decides which; the calls are the same.
 *
 * Without `at`, this is an app's own connection, at no seat. With `at`, it is one player's
 * connection, at that seat of that table: `forge.player` is this connection's seat, and decks,
 * cards, settings and Forge's modes all work over it, as a player's app uses them.
 *
 * @param url the address, such as `http://localhost:7171`
 */
export async function connectForge(url: string, at?: PlayerAt): Promise<Forge> {
  const http = url.replace(/^ws/, 'http').replace(/\/(ws)?$/, '');
  const ws = `${http.replace(/^http/, 'ws')}/ws`;
  if (!at) {
    const { connection, welcome } = await Connection.open(ws, { server: true });
    return new Forge(http, ws, connection, welcome);
  }
  // A seat's adapter re-sends what the seat has open before its welcome: kept for the seat.
  const heard: Message[] = [];
  let welcomed = false;
  const table = at.table ?? 0;
  const { connection, welcome } = await Connection.open(ws, { ...(at.hello ?? {}), seat: at.seat, ...(table ? { table } : {}) }, {
    // One listener for the connection's whole life: what comes before the welcome is also kept for the seat.
    listener: m => { if (!welcomed) heard.push(m); at.listener?.(m); },
    ...(at.socket ? { socket: at.socket } : {}),
  });
  welcomed = true;
  return new Forge(http, ws, connection, welcome, { table, seat: at.seat, heard });
}

/** A running Forge. Every method talks to the adapter. */
export class Forge extends Emitter<ForgeEvents> {
  /** Forge's version, such as `2.0.17-e474f0f93ce5`. */
  readonly version: string;
  /** Forge's AI profiles, for an AI seat's `aiProfile`. */
  readonly aiProfiles: string[];
  /** Forge's Vanguard avatars; `noAi` marks the ones Forge's AI plays badly. */
  readonly vanguards: {
    /** The avatar card's name. */
    name: string;
    /** Whether Forge's AI plays it badly. */
    noAi?: boolean;
  }[];
  /** Forge's player pictures, for a human seat's `avatar`. */
  readonly avatars: Avatar[];
  /** Forge's own data folder (preferences, decks, saves). */
  readonly dataFolder: string;
  /** Forge's own cache folder (card pictures). */
  readonly cacheFolder: string;
  /** The adapter's HTTP address. */
  readonly url: string;
  /** The adapter's HTTP routes (`/img`, `/cards.json`...), so an app that serves pages in front of it can tell its own paths from the adapter's. */
  readonly routes: string[];
  /** @internal The adapter's welcome as it sent it. */
  readonly welcome: Message;

  /** Forge's cards: the card list, printings and pictures. */
  readonly cards: Cards;
  /** Forge's decks and its checks of any deck. */
  readonly decks: Decks;
  /** Forge's preferences. */
  readonly settings: Settings;
  /** Forge's Sealed and Jumpstart games. This and the modes below play their games at the main table, by `player`. */
  readonly sealed: Sealed;
  /** Forge's puzzles. */
  readonly puzzles: Puzzles;
  /** Forge's gauntlets. */
  readonly gauntlets: Gauntlets;
  /** Forge's Sealed, booster draft and Winston draft events. */
  readonly limited: Limited;
  /** Booster drafts with several people. */
  readonly drafts: TableDrafts;
  /** Matches of two seats, each at a table of its own. */
  readonly tableMatches: TableMatches;
  /** Forge's Quest mode. */
  readonly quest: Quest;
  /** Forge's Planar Conquest. */
  readonly conquest: Conquest;
  /** Forge's boosters. */
  readonly boosters: Boosters;
  /** Forge's Download Card Images. */
  readonly images: Images;
  /** Forge's Adventure mode, when this adapter can start it. */
  readonly adventure: {
    /** Whether this adapter can start Adventure. */
    readonly available: boolean;
    /**
     * Starts Adventure (or uses one already running) and connects to it. `onState` hears how far it
     * has got: `starting`, `ready` or `failed`. The first start builds Forge's Adventure modules,
     * which takes minutes.
     */
    start(onState?: (state: string) => void): Promise<Adventure>;
    /**
     * Starts Adventure (or finds it running) without connecting to it, and resolves with the port of
     * Adventure's own adapter, for an app that connects there itself.
     */
    launch(onState?: (state: string) => void): Promise<number>;
    /** Inside Adventure (`insideAdventure`): sends mouse and keyboard input to Adventure's screen. */
    input(e: AdventureInput): void;
    /** Has a running Adventure save its game, as its own Save does, and quit. Refused during a duel. */
    saveAndQuit(): Promise<void>;
  };
  /** Whether this adapter runs inside Adventure: its games are Adventure's duels. */
  readonly insideAdventure: boolean;
  /** Inside Adventure: whether Adventure's window is hidden and its screen streamed. */
  readonly adventureScreen: boolean;

  readonly #ws: string;
  readonly #control: Connection;
  #player: Seat | null = null;
  #main: Game | null = null;
  /** Messages heard lately, so one sent to both this connection and the player's is handled once. */
  readonly #recent = new Map<string, number>();

  /** For a player's connection: its seat, which `player` is. */
  readonly #at: { table: number; seat: number; heard: Message[] } | null;

  /** @internal */
  constructor(http: string, ws: string, control: Connection, welcome: Message, at: { table: number; seat: number; heard: Message[] } | null = null) {
    super();
    this.#at = at;
    this.url = http;
    this.welcome = welcome;
    this.routes = welcome.routes ?? [];
    this.#ws = ws;
    this.#control = control;
    this.version = welcome.forge ?? '';
    this.aiProfiles = welcome.aiProfiles ?? [];
    this.vanguards = welcome.vanguards ?? [];
    this.avatars = (welcome.portraits ?? []).map((p: Avatar) => ({ index: p.index, url: http + p.url }));
    this.dataFolder = welcome.forgeUserDir ?? '';
    this.cacheFolder = welcome.forgeCacheDir ?? '';
    this.cards = new Cards(http, control);
    this.decks = new Decks(http, control);
    this.settings = new Settings(control);
    this.insideAdventure = welcome.host === 'adventure';
    this.adventureScreen = !!welcome.adventureScreen;
    const ctx: ModeContext = { control, player: () => this.player, mainGame: () => this.game(0) };
    this.sealed = new Sealed(ctx);
    this.puzzles = new Puzzles(ctx);
    this.gauntlets = new Gauntlets(ctx);
    this.limited = new Limited(ctx);
    this.drafts = new TableDrafts(ctx);
    this.tableMatches = new TableMatches(control);
    this.quest = new Quest(ctx);
    this.conquest = new Conquest(ctx);
    this.boosters = new Boosters(ctx);
    this.images = new Images(ctx);
    const startsAdventure = !!welcome.startsAdventure;
    this.adventure = {
      available: startsAdventure,
      start: (onState = () => {}) => startAdventure(control, http, connectForge, onState),
      launch: (onState = () => {}) => launchAdventure(control, onState),
      input: e => control.send({ t: 'adventureInput', ...e }),
      saveAndQuit: async () => { await control.request({ t: 'closeAdventure' }, { timeoutMs: 120_000 }); },
    };
    // Every message, answers to this connection's own requests included: a mode's change events
    // fire however the change came.
    control.observe(m => {
      if (m.type === 'decks') this.emit('decksChanged', m.decks ?? []);
      else if (m.type === 'deckFacts') this.emit('deckFacts', m.decks ?? []);
      else if (m.type === 'gameStarted') this.emit('gameStarted', { table: m.table, seats: m.seats ?? [] });
      else if (/^record[A-Z]/.test(m.type)) {
        const { type, ...rest } = m;
        const kind = type.slice('record'.length);
        this.emit('gameRecord', { kind: kind[0].toLowerCase() + kind.slice(1), ...rest } as GameRecordEvent);
      }
      this.#hear(m);
    });
    control.onClose(() => this.emit('closed', undefined));
  }

  /** Hands a message to the modes, once: some come to both this connection and the player's. */
  #hear(m: Message): void {
    const { ref: _r, ...rest } = m;
    const key = JSON.stringify(rest);
    const now = Date.now();
    for (const [k, t] of this.#recent) if (now - t > 3000) this.#recent.delete(k);
    if (this.#recent.has(key)) return;
    this.#recent.set(key, now);
    this.gauntlets.hear(m);
    this.limited.hear(m);
    this.drafts.hear(m);
    this.tableMatches.hear(m);
    this.quest.hear(m);
    this.conquest.hear(m);
    this.images.hear(m);
  }

  /**
   * The main table's first seat: the player of Forge's modes (Quest, gauntlets, puzzles, limited
   * events, Planar Conquest, Sealed). Their games are played here, and Forge's questions while
   * setting a mode up come here. Connects the first time it is used.
   */
  get player(): Seat {
    if (!this.#player) {
      // A player's connection is its own seat; the app's connection opens the main table's first seat.
      this.#player = this.#at
        ? new Seat(this.#ws, this.#at.table, this.#at.seat, { connection: this.#control, welcome: this.welcome, heard: this.#at.heard })
        : this.game(0).seat(0);
      if (!this.#at) this.#player.listenRaw(m => this.#hear(m));
    }
    return this.#player;
  }

  /**
   * Starts a game at the main table, as a player's app does, and resolves once Forge has started it:
   * the table's game is replaced. The setup is `startGame`'s. Play its human seats with
   * `forge.game(0).seat(n)`, or on a player's connection with `forge.player`.
   */
  async start(setup: GameSetup): Promise<Game> {
    return playOnMain({ control: this.#control, player: () => this.player, mainGame: () => this.game(0) }, { ...startMessage(setup), t: 'start' });
  }

  /**
   * An app's own messages, which the library carries between a player's app and the app's server
   * (`ForgeRelay`) without reading them. Their names and contents are the app's. The adapter takes none.
   */
  get app(): AppMessages {
    const c = this.#control;
    return {
      send: (name, body) => c.send({ t: 'app', name, ...(body !== undefined ? { body } : {}) }),
      request: async (name, body, timeoutMs) => (await c.request({ t: 'app', name, ...(body !== undefined ? { body } : {}) }, timeoutMs !== undefined ? { timeoutMs } : {})).body,
      on: (name, listener) => c.listen(m => { if (m.type === 'app' && m.name === name) listener(m.body); }),
    };
  }

  /**
   * Starts a game at a table of its own and resolves once Forge has started it. Any number of games
   * can run at once. Play its human seats with `game.seat(n)`; Forge's AI plays the rest.
   */
  async startGame(setup: GameSetup): Promise<Game> {
    const r = await this.#control.request(startMessage(setup), { timeoutMs: 120_000 });
    return new Game(this.#ws, this.#control, r.table, r.gameNo, r.gameId, r.seats as SeatInfo[]);
  }

  /**
   * A game already running at a table, to play or watch its seats from here: one this connection
   * didn't start, or one started before a restart of the app.
   */
  game(table: number): Game {
    if (table === 0) return (this.#main ??= new Game(this.#ws, this.#control, 0, 0, '', []));
    return new Game(this.#ws, this.#control, table, 0, '', []);
  }

  /**
   * Each seat's deck for a match, as `.dck` text, checked as a game's decks are: `decks` (each with
   * `name` and `dck`) and `you`, Forge's own player name. For `draft`, the last table draft's pod
   * instead: its `players` and `format`.
   */
  matchDecks(request: MatchDecksRequest): Promise<Record<string, unknown>> { return matchDecks(this.#control, request); }

  /**
   * Plays a match between two of Forge's AIs off-screen, as Forge's own match simulator does, and
   * resolves with its score once it is over. `onGame` hears the score after each game.
   */
  async simulateMatch(setup: SimulatedMatchSetup, onGame?: (soFar: SimulatedMatch) => void): Promise<SimulatedMatch> {
    const id = `sim-${Date.now()}-${Math.floor(Math.random() * 1e9)}`;
    const stop = onGame ? this.#control.listen(m => { if (m.type === 'aiMatchGame' && m.id === id) onGame({ winsA: m.winsA, winsB: m.winsB, draws: m.draws ?? 0 }); }) : null;
    try {
      const r = await this.#control.request({ t: 'aiMatch', id, ...setup }, { timeoutMs: 0 });
      return { winsA: r.winsA, winsB: r.winsB, draws: r.draws ?? 0 };
    } finally { stop?.(); }
  }

  /**
   * The low-level connection, for adapter messages this library doesn't wrap: `request` sends one and
   * resolves with its answer, `send` sends one without waiting, `listen` hears every message. The
   * messages are the adapter's protocol (its `docs/adapter-protocol.md`).
   */
  get raw(): { request(m: Record<string, unknown>, options?: { reply?: string | ((m: Message) => boolean); timeoutMs?: number }): Promise<Message>; send(m: Record<string, unknown>): void; listen(listener: (m: Message) => void): () => void; observe(listener: (m: Message) => void): () => void } {
    const c = this.#control;
    return { request: (m, o) => c.request(m, o), send: m => c.send(m), listen: l => c.listen(l), observe: l => c.observe(l) };
  }

  /** Closes the connection, and the player's. Games go on. */
  close(): void { this.#control.close(); this.#main?.leave(); }

  /** @internal The adapter's own connection, for the mode modules. */
  get connection(): Connection { return this.#control; }
}

/** The adapter's start message for a game setup. */
function startMessage(g: GameSetup): Record<string, unknown> {
  const m: Record<string, unknown> = { t: 'startGame', seats: g.seats.map(s => ({ ...s, player: s.player ?? 'ai', ...(s.avatar != null ? { portrait: s.avatar } : {}) })) };
  for (const k of ['mode', 'allowIllegal', 'games', 'sideboarding', 'twoHeadedGiant', 'teams', 'sharedTeamTurns', 'variants', 'archenemy', 'avatars', 'rules'] as const) {
    if (g[k] !== undefined) m[k] = g[k];
  }
  for (const s of m.seats as Record<string, unknown>[]) delete s.avatar;
  return m;
}

/** Forge's cards: the card list, printings and pictures. */
export class Cards {
  readonly #http: string;
  readonly #control: Connection;
  #list: Promise<CardList> | null = null;

  /** @internal */
  constructor(http: string, control: Connection) { this.#http = http; this.#control = control; }

  /** Every card Forge knows, with what a search needs. Fetched once, then kept. */
  list(): Promise<CardList> {
    this.#list ??= fetch(`${this.#http}/cards.json`).then(r => {
      if (!r.ok) throw new ForgeError(`The card list didn't load: ${r.status}.`, 'unreachable');
      return r.json() as Promise<CardList>;
    });
    this.#list.catch(() => { this.#list = null; });
    return this.#list;
  }

  /** Every printing of a card, newest set first. */
  async printings(name: string): Promise<Printing[]> {
    return (await this.#control.request({ t: 'cardPrintings', name })).cards ?? [];
  }

  /** Every printing of a token, by its script (a deck's `tokens` name them), newest set first. */
  async tokenPrintings(script: string): Promise<TokenPrinting[]> {
    return (await this.#control.request({ t: 'tokenPrintings', script })).printings ?? [];
  }

  /** Which of these names Forge has a card of. */
  async known(names: string[]): Promise<{
    /** The names Forge has a card of. */
    known: string[];
    /** The names it has none of. */
    unknown: string[];
  }> {
    const unknown: string[] = (await this.#control.request({ t: 'unknownCards', names })).unknown ?? [];
    const set = new Set(unknown);
    return { known: names.filter(n => !set.has(n)), unknown };
  }

  /**
   * The URL of a card's picture, for an `<img>`: from a card's `img` key. Forge downloads it from
   * Scryfall the first time. `crop` gives the art alone.
   */
  imageUrl(key: string, { crop = false }: { crop?: boolean } = {}): string {
    return `${this.#http}/img?key=${encodeURIComponent(key)}${crop ? '&crop=1' : ''}`;
  }
}

/** Decks: Forge's preconstructed decks and the player's own decks in Forge's decks folder, and Forge's checks of any deck. */
export class Decks {
  readonly #http: string;
  readonly #control: Connection;

  /** @internal */
  constructor(http: string, control: Connection) { this.#http = http; this.#control = control; }

  /** A deck with its campaign portrait as a whole URL. */
  #withPortrait<T extends { campaign?: { portrait?: string } }>(d: T): T {
    return d.campaign?.portrait?.startsWith('/') ? { ...d, campaign: { ...d.campaign, portrait: this.#http + d.campaign.portrait } } : d;
  }

  /** Forge's preconstructed decks, the player's own decks and the decks of their Adventure saves (`campaign`). */
  async list(): Promise<DeckListing[]> {
    return ((await this.#control.request({ t: 'listDecks' })).decks ?? []).map((d: DeckListing) => this.#withPortrait(d));
  }

  /** A listed deck with every card's details. A campaign deck adds what its editor needs (`campaign`). */
  async get(id: string): Promise<DeckDetails> {
    const { type: _t, ref: _r, ...d } = await this.#control.request({ t: 'getDeck', id });
    return this.#withPortrait(d as DeckDetails);
  }

  /**
   * The cards an Adventure character owns, for a campaign deck's editor: how many of each by name,
   * and a printing of each. `save` is the deck's `campaign.save` (`Shandalar/1_save_slot`). Its decks
   * may use only these, and any basic lands.
   */
  async campaignCards(save: string): Promise<{
    /** How many of each card the character owns, by name. */
    owned: Record<string, number>;
    /** A printing of each owned card, by name. */
    printings: Record<string, CardDetails>;
  }> {
    const r = await this.#control.request({ t: 'campaignCards', campaign: save });
    return { owned: r.owned ?? {}, printings: r.printings ?? {} };
  }

  /**
   * Saves a campaign deck in its slot of the Adventure save, as Adventure's own deck editor would:
   * each card at most as many times as the character owns it, basic lands any number. `version` is
   * the save's, from `get`; a save that changed since, or one Adventure has open, is refused.
   * Answers the deck as saved, with the save's new version.
   */
  async saveCampaign(id: string, deck: { name: string; version: number; sections: Decklist['sections'] }): Promise<DeckDetails> {
    const { type: _t, ref: _r, ...d } = await this.#control.request({ t: 'saveCampaignDeck', id, ...deck });
    return this.#withPortrait(d as DeckDetails);
  }

  /** A deck the app keeps itself, with every card's details, as `get` gives a listed one. */
  async describe(deck: Decklist): Promise<DeckDetails> {
    const { type: _t, ref: _r, ...d } = await this.#control.request({ t: 'getDeck', deck });
    return d as DeckDetails;
  }

  /** Forge's checks of a deck: each kind's deck rules and each of Forge's formats, with Forge's text for any problem. */
  async check(deck: Pick<Decklist, 'sections'> & Partial<Decklist>, { lines = false }: {
    /** Also give the deck's lines as it would be saved with its `name`, `tags` and `comment`: each card's printing, section, and whether Forge's AI plays it. */
    lines?: boolean;
  } = {}): Promise<DeckCheckResult> {
    const m: Record<string, unknown> = { t: 'checkDeck', sections: deck.sections };
    if (lines) Object.assign(m, { lines: true, name: deck.name ?? '', tags: deck.tags ?? [], comment: deck.comment ?? null });
    const { type: _t, ref: _r, ...d } = await this.#control.request(m);
    return d as DeckCheckResult;
  }

  /** Each deck's value as Forge rates a limited deck (its LimitedDeckEvaluator), for `.dck` texts. */
  async limitedValues(decks: string[]): Promise<number[]> {
    return (await this.#control.request({ t: 'deckValues', decks })).values ?? [];
  }

  /**
   * What Forge knows of a deck and its cards, for deck rules of the app's own: its kind, Forge's
   * checks, and each card's types, keywords, legality and printings.
   */
  async facts(deck: Decklist, { format, anyDeck = true }: {
    /** One of Forge's formats the deck must be legal in; `problem` says why not. */
    format?: string;
    /** Take any deck: without it, the deck must keep to Forge's rules for its kind. Default true. */
    anyDeck?: boolean;
  } = {}): Promise<{
    /** The deck's kind. */
    kind: string;
    /** Forge's reason for refusing the deck, when it does. */
    problem?: string;
    /** What a deck list shows of it: `colors`, `cards`, `commanders`, `keyCard`. */
    look: Record<string, unknown>;
    /** The deck's facts. */
    facts: DeckFacts;
  }> {
    const r = await this.#control.request({ t: 'broughtDeck', name: deck.name, sections: deck.sections, anyDeck, ...(format ? { filter: format } : {}) });
    return { kind: r.kind, problem: r.problem, look: r.look ?? {}, facts: r.deck };
  }

  /**
   * Saves one of the player's decks in Forge's decks folder. `kind` is its folder: `constructed`,
   * `commander`, `brawl`... `id` saves over (and renames) one of the player's decks; `from` copies a
   * listed deck, keeping what its file has beyond its cards. Resolves with the deck's id.
   */
  async save(deck: Decklist & { kind: string; id?: string; from?: string; replace?: boolean }): Promise<string> {
    return (await this.#control.request({ t: 'saveDeck', ...deck })).id;
  }

  /** Deletes one of the player's decks. */
  async delete(id: string): Promise<void> {
    await this.#control.request({ t: 'deleteDeck', id });
  }

  /** Reads a decklist in text, as Forge's deck editor imports one: plain lists, MTG Arena, MTGO and others. */
  async importText(text: string, kind = 'constructed'): Promise<{
    /** The deck's name, when the text names it. */
    name?: string;
    /** The cards, by section. */
    sections: Decklist['sections'];
    /** The lines Forge didn't put in the deck as written. */
    problems: ImportProblem[];
  }> {
    const r = await this.#control.request({ t: 'importDeck', text, kind });
    return { name: r.name, sections: r.sections ?? {}, problems: r.problems ?? [] };
  }

  /** A deck as text, as Forge's deck editor exports it. With `printings`, each line names its set and collector number. */
  async exportText(deck: Decklist, { printings = false }: { printings?: boolean } = {}): Promise<string> {
    return (await this.#control.request({ t: 'exportDeck', name: deck.name, sections: deck.sections, printings })).text ?? '';
  }
}

/** Forge's preferences, shared with Forge's own app. */
export class Settings {
  readonly #control: Connection;

  /** @internal */
  constructor(control: Connection) { this.#control = control; }

  /** Forge's preferences as they are now. */
  async get(): Promise<ForgeSettings> {
    const { type: _t, ref: _r, ...s } = await this.#control.request({ t: 'forgePrefs' }, { reply: 'forgePrefs' });
    return s as ForgeSettings;
  }

  /** The rules a game plays by with these changes to Forge's preferences: every rule, filled in from the preferences. */
  async gameRules(changes: Partial<GameRules> = {}): Promise<GameRules | null> {
    return (await this.#control.request({ t: 'lobbyRules', rules: changes })).rules ?? null;
  }

  /** Changes Forge's preferences and saves them in Forge's preferences file. Resolves with them all. */
  async set(change: ForgeSettingsChange): Promise<ForgeSettings> {
    const { type: _t, ref: _r, ...s } = await this.#control.request({ t: 'setForgePrefs', ...change }, { reply: 'forgePrefs' });
    return s as ForgeSettings;
  }
}

export type { Phase };
