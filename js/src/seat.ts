import { Connection, ForgeError, type Message } from './connection.js';
import { Emitter } from './emitter.js';
import { Question } from './question.js';
import type { DiceRoll, ForgeMessage, GameResult, ManaColor, Phase, Prompt, QuestionData, SeatInfo, SeatState } from './types.js';

/** The events of a `Seat`, by name, with what each listener gets. */
export interface SeatEvents extends Record<string, unknown> {
  /** The game changed. The whole game, as this seat may see it. */
  state: SeatState;
  /** Forge's input for the seat changed: what the buttons and clicks do now. */
  prompt: Prompt;
  /** Forge asks the seat something and waits for the answer. */
  question: Question;
  /** A question was answered (from this connection or another on the same seat) and should be closed. */
  answered: Question;
  /** One of Forge's messages, or `flash` when a click wasn't allowed. */
  message: ForgeMessage;
  /** A roll of dice, as it happens. */
  dice: DiceRoll;
  /** The seats of the game changed: a player joined or left. */
  seats: SeatInfo[];
  /** The game ended. */
  gameOver: GameResult;
  /** A new game started on this seat's table (the next game of a match). */
  started: {
    /** The new game's number. */
    gameNo: number;
    /** The new game's id. */
    gameId: string;
  };
  /** The connection to the adapter closed. */
  closed: void;
}

/** Where a seat's yield stops: when the stack is empty, or at a step of a player's turn. */
export type YieldUntil =
  | {
    /** Until the stack is empty. */
    stack: true;
  }
  | {
    /** The player whose turn it is then. */
    player: number;
    /** The step. */
    phase: Phase;
  };

/**
 * One seat of a game, played from here. Listen to its events and act with its methods: they do
 * what a click does in Forge's own client. Several connections can play the same seat; every one
 * gets its events and any of them can act.
 */
export class Seat extends Emitter<SeatEvents> {
  /** The table the seat is at. */
  readonly table: number;
  /** The seat's index, from 0 in the order of the game's seats. */
  readonly index: number;
  /** The latest state, or null before the first. */
  state: SeatState | null = null;
  /** The latest prompt, or null before the first. */
  prompt: Prompt | null = null;
  /** The game's seats, from the latest `seats` event. */
  seats: SeatInfo[] = [];
  /** The number of the game this seat is in now. */
  gameNo: number | null = null;
  /** The id of the game this seat is in now. */
  gameId: string | null = null;
  readonly #questions = new Map<number, Question>();
  #connection: Connection | null = null;
  readonly #ready: Promise<void>;
  /** True once the seat is connected. */
  #live = false;
  #decision: number | undefined;

  /**
   * @internal A seat on a connection of its own, to `url`; or, given `on`, the seat of a connection
   * already open (a player's own: `connectForge` with `seat`), with its welcome and the messages it
   * heard before it.
   */
  constructor(url: string, table: number, index: number, on?: { connection: Connection; welcome: Message; heard: Message[] }) {
    super();
    this.table = table;
    this.index = index;
    if (on) {
      this.#connection = on.connection;
      this.#welcomed(on.welcome);
      for (const m of on.heard) this.#receive(m);
      on.connection.listen(m => this.#receive(m));
      on.connection.onClose(() => this.emit('closed', undefined));
      this.#ready = Promise.resolve();
      this.#live = true;
      return;
    }
    // Listens from the start: the adapter re-sends the seat's open prompt and questions before its welcome.
    this.#ready = Connection.open(url, { seat: index, ...(table ? { table } : {}) }, { listener: (m, c) => { this.#connection = c; this.#receive(m); } }).then(({ connection, welcome }) => {
      this.#connection = connection;
      this.#welcomed(welcome);
      this.#live = true;
      connection.onClose(() => this.emit('closed', undefined));
    });
    this.#ready.catch(() => {});
  }

  #welcomed(welcome: Message): void {
    if (Number.isInteger(welcome.gameNo)) this.gameNo ??= welcome.gameNo;
    if (typeof welcome.gameId === 'string') this.gameId ??= welcome.gameId;
  }

  /** Resolves once the seat is connected. Its events start after this. */
  ready(): Promise<void> { return this.#ready; }

  /**
   * The number of Forge's current decision for this seat. It goes up each time Forge moves to a new
   * input, every time the seat gets priority included; prompts for the same decision share it.
   */
  get decision(): number | undefined { return this.#decision; }

  /** The questions Forge is waiting on this seat to answer, oldest first. */
  get questions(): Question[] { return [...this.#questions.values()]; }

  // ---------- Actions ----------

  /**
   * The prompt's first button: Pass, Keep, OK, Done... `decision` names the prompt it is for (a
   * prompt's `decision`; the latest by default): the adapter drops a press for a prompt that has gone.
   */
  ok(decision: number | null = this.#decision ?? null): Promise<void> { return this.#act({ t: 'ok', decision }); }
  /** The prompt's second button: Cancel, Mulligan, No... `decision` as for `ok`. */
  cancel(decision: number | null = this.#decision ?? null): Promise<void> { return this.#act({ t: 'cancel', decision }); }
  /** Clicks a card: cast it, play it, activate it, target it, attack or block with it, pay with it. */
  clickCard(cardId: number): Promise<void> { return this.#act({ t: 'card', id: cardId }); }
  /** Clicks a player: target them or attack them. */
  clickPlayer(playerId: number): Promise<void> { return this.#act({ t: 'player', id: playerId }); }
  /** Clicks an item on the stack. */
  clickStackItem(itemId: number): Promise<void> { return this.#act({ t: 'stack', id: itemId }); }
  /** Pays one mana of a type from the pool towards the cost being paid. */
  payWithMana(color: ManaColor): Promise<void> { return this.#act({ t: 'mana', color }); }
  /** Declares every creature that can attack as an attacker. */
  attackWithEverything(): Promise<void> { return this.#act({ t: 'alphaStrike' }); }
  /** Undoes what Forge allows: mana tapped but not spent. `state.game.selection.undo` says when. */
  undo(): Promise<void> { return this.#act({ t: 'undo' }); }
  /** Passes priority until the end of the turn. `decision` as for `ok`. */
  passUntilEndOfTurn(decision: number | null = this.#decision ?? null): Promise<void> { return this.#act({ t: 'passUntilEndOfTurn', decision }); }
  /** Passes priority until the stack is empty, or until a step of a player's turn. `decision` as for `ok`. */
  yieldUntil(until: YieldUntil, decision: number | null = this.#decision ?? null): Promise<void> {
    const m = 'stack' in until ? { until: 'stack' } : { until: 'step', player: until.player, phase: until.phase };
    return this.#act({ t: 'yield', ...m, decision });
  }
  /** Ends the seat's yield. */
  stopYielding(): Promise<void> { return this.#act({ t: 'yield', until: 'none' }); }
  /** Always pass on an ability (a stack item's `yieldKey`), or stop doing so. */
  alwaysPass(yieldKey: string, on = true): Promise<void> { return this.#act({ t: 'autoYield', key: yieldKey, on }); }
  /** The phases in which the seat gets priority with an empty stack, on its own turn and on others'. */
  setStops(stops: { mine: Phase[]; theirs: Phase[] }): Promise<void> { return this.#act({ t: 'stops', mine: stops.mine, theirs: stops.theirs }); }
  /**
   * What ends this seat's yields (Forge's interrupts), and when Forge asks the order of its cards
   * going to the graveyard.
   */
  setPromptSettings(settings: { interrupts?: Partial<Record<'attackers' | 'opponentSpell' | 'targeting' | 'triggers' | 'reveal' | 'massRemoval', boolean>>; graveyardOrder?: 'never' | 'relevant' | 'always' }): Promise<void> {
    return this.#act({ t: 'prompts', ...settings });
  }
  /** Concedes the game. */
  concede(): Promise<void> { return this.#act({ t: 'concede' }); }

  /** Closes this seat's connection. The seat stays in the game; Forge waits for it. */
  leave(): void { this.#connection?.close(); }

  // ---------- Internals ----------

  /** Sends an action: at once once the seat is connected, so actions go in the order they were made. */
  #act(m: Record<string, unknown>): Promise<void> {
    if (m.decision === undefined || m.decision === null) delete m.decision;
    if (this.#live) {
      try { this.#connection!.send(m); return Promise.resolve(); } catch (e) { return Promise.reject(e); }
    }
    return this.#ready.then(() => this.#connection!.send(m));
  }

  /** @internal Sends a message on this seat's connection and waits for its answer. */
  async request<T extends Message>(m: Record<string, unknown>, reply?: string): Promise<T> {
    await this.#ready;
    return this.#connection!.request<T>(m, reply ? { reply } : {});
  }

  readonly #raw = new Set<(m: Message) => void>();

  /** @internal Hears every message on the seat's connection, for the mode modules. */
  listenRaw(listener: (m: Message) => void): () => void {
    this.#raw.add(listener);
    return () => this.#raw.delete(listener);
  }

  #receive(m: Message): void {
    for (const l of [...this.#raw]) { try { l(m); } catch (e) { queueMicrotask(() => { throw e; }); } }
    switch (m.type) {
      case 'state':
        this.state = { me: m.me ?? null, game: m.game };
        this.emit('state', this.state);
        break;
      case 'prompt': {
        const { type: _t, key: _k, seq: _s, decision, ...prompt } = m;
        this.#decision = decision;
        this.prompt = prompt as Prompt;
        this.emit('prompt', this.prompt);
        break;
      }
      case 'ask': {
        const { type: _t, key: _k, ...data } = m;
        const conn = this.#connection!;
        const q = new Question(data as QuestionData, value => conn.send({ t: 'answer', id: data.id, value }));
        this.#questions.set(q.id, q);
        this.emit('question', q);
        break;
      }
      case 'answered': {
        const q = this.#questions.get(m.id);
        if (q) { this.#questions.delete(m.id); this.emit('answered', q); }
        break;
      }
      case 'toast': this.emit('message', { kind: m.kind, title: m.title, message: m.message }); break;
      case 'dice': { const { type: _t, ...roll } = m; this.emit('dice', roll as DiceRoll); break; }
      case 'seats': this.seats = m.seats ?? []; this.emit('seats', this.seats); break;
      case 'started':
        this.gameNo = m.gameNo;
        this.gameId = m.gameId;
        this.#questions.clear();
        this.emit('started', { gameNo: m.gameNo, gameId: m.gameId });
        break;
      case 'gameover': {
        const { type: _t, key: _k, ...result } = m;
        this.emit('gameOver', result as GameResult);
        break;
      }
      case 'error': this.emit('message', { kind: 'error', title: m.code, message: m.message }); break;
    }
  }
}

export { ForgeError };
