// The server side: an app's own server in front of the adapter. Players' apps connect to the app's
// server with `connectForge(url, at)`, as they would to the adapter; the app hands each of their
// sockets to a ForgeRelay, which carries the player's connection on to the adapter and lets the app
// decide on the way: pass a player's message on, change it, refuse it or answer it itself, and change
// what the player receives. The app's own messages (`forge.app` on the player's side) come to the app
// and never reach the adapter. Whatever the app doesn't handle goes through unchanged.
import { Emitter } from './emitter.js';
import { PROTOCOL, type Message } from './connection.js';

/**
 * A player's socket as the app's WebSocket server gives it: the `ws` package's sockets and the
 * browser's WebSocket both fit.
 */
export interface PlayerSocket {
  send(text: string): void;
  close(): void;
  on?(event: 'message' | 'close', listener: (data?: unknown) => void): unknown;
  addEventListener?(event: 'message' | 'close', listener: (e: { data?: unknown }) => void): unknown;
  /** 1 while open, as WebSocket's readyState. */
  readyState?: number;
}

/** What a player sent, as the protocol names it: `t` its kind, and its fields. */
export type PlayerMessage = { t: string; [field: string]: any };

/** What an intercept may do with a player's message. */
export interface Intercepted {
  /** Sends it on to the adapter, as it is or changed. This is what happens when a handler does nothing. */
  pass(message?: PlayerMessage): void;
  /** Answers the player with an error, as the adapter answers one, and sends nothing on. */
  refuse(code: string, message: string): void;
  /** Answers the player in the adapter's place, with a message of the type given; nothing goes on. */
  reply(type: string, fields?: Record<string, unknown>): void;
  /** Sends nothing on and answers nothing. */
  drop(): void;
}

/** An intercept: decides what happens to a player's message of a kind. It may be async. */
export type InterceptHandler = (message: PlayerMessage, player: RelayedPlayer, decide: Intercepted) => void | Promise<void>;

/**
 * A transform: changes a message for a player before it is sent, by changing it in place or
 * returning another; `null` keeps it from the player. It may be async.
 */
export type TransformHandler = (message: Message, player: RelayedPlayer) => Message | null | void | Promise<Message | null | void>;

/** An app message's handler: `reply` answers a player's `forge.app.request`. */
export type AppHandler = (body: unknown, player: RelayedPlayer, reply: (body?: unknown) => void) => void | Promise<void>;

/** The events of a ForgeRelay. */
export interface RelayEvents extends Record<string, unknown> {
  /** A player connected: their `hello` has arrived. Set the player up here, before any message of theirs is handled. */
  player: RelayedPlayer;
}

/** The events of a RelayedPlayer. */
export interface RelayedPlayerEvents extends Record<string, unknown> {
  /** The player's connection, or the adapter's for them, closed. */
  closed: void;
}

/**
 * One player's connection through the app's server. `table` and `seat` are where their `hello` put
 * them; `data` is the app's own, for what it knows of the player.
 */
export class RelayedPlayer extends Emitter<RelayedPlayerEvents> {
  /** The table the player's connection sits at. */
  table = 0;
  /** The seat the player's connection sits at. */
  seat = 0;
  /** The player's `hello`, as they sent it. */
  hello: PlayerMessage = { t: 'hello' };
  /** The app's own, for what it knows of the player. */
  readonly data: Record<string, unknown>;
  readonly #socket: PlayerSocket;
  readonly #relay: ForgeRelay;
  #upstream: WebSocket | null = null;
  readonly #queue: string[] = [];
  #toPlayer: Promise<void> = Promise.resolve();
  #fromPlayer: Promise<void> = Promise.resolve();
  #closed = false;

  /** @internal */
  constructor(relay: ForgeRelay, socket: PlayerSocket, data: Record<string, unknown>) {
    super();
    this.#relay = relay;
    this.#socket = socket;
    this.data = data;
  }

  /** Whether the connection is closed. */
  get closed(): boolean { return this.#closed; }

  /** Sends the player an app message of the app's own. */
  sendApp(name: string, body?: unknown): void { this.#send({ type: 'app', name, ...(body !== undefined ? { body } : {}) }); }

  /**
   * Sends the player one of the adapter's kinds of message, made by the app: what the adapter would
   * send, such as an error. Prefer a transform for changing what the adapter sends.
   */
  sendMessage(type: string, fields: Record<string, unknown> = {}): void { this.#send({ ...fields, type }); }

  /** Sends a message on to the adapter for the player, as if they had sent it. */
  sendToAdapter(message: PlayerMessage): void {
    // A hello the app sends for the player opens their connection to the adapter, as one passed on does.
    if (message.t === 'hello' && !this.#upstream) this.#connect();
    this.#up(JSON.stringify(message));
  }

  /** Closes the player's connection, and the adapter's for them. */
  close(): void {
    try { this.#socket.close(); } catch { /* already closed */ }
    this.#upstream?.close();
    this.#ended();
  }

  // ---------- Internals ----------

  /** @internal Handles a message the player sent. */
  fromPlayer(text: string): void {
    let m: PlayerMessage;
    try { m = JSON.parse(text); } catch { return; }
    if (!m || typeof m.t !== 'string') return;
    // One at a time, in order: an async intercept holds the player's later messages.
    this.#fromPlayer = this.#fromPlayer.then(() => this.#handle(m, text)).catch(e => this.#relay.report(e));
  }

  async #handle(m: PlayerMessage, text: string): Promise<void> {
    if (m.t === 'hello' && !this.#upstream) {
      this.hello = m;
      this.seat = Number.isInteger(m.seat) ? m.seat : 0;
      this.table = Number.isInteger(m.table) ? m.table : 0;
      await this.#relay.welcome(this);
    }
    if (m.t === 'app') {
      const ref = m.ref;
      const reply = (body?: unknown) => this.#send({ type: 'app', name: m.name, ...(body !== undefined ? { body } : {}), ...(ref !== undefined ? { ref } : {}) });
      await this.#relay.handleApp(m.name, m.body, this, reply);
      return;
    }
    let outcome: { kind: 'pass'; message?: PlayerMessage } | { kind: 'done' } = { kind: 'pass' };
    const decide: Intercepted = {
      pass: message => { outcome = { kind: 'pass', message }; },
      refuse: (code, message) => { outcome = { kind: 'done' }; this.#send({ type: 'error', code, message, ...(m.ref !== undefined ? { ref: m.ref } : {}) }); },
      reply: (type, fields = {}) => { outcome = { kind: 'done' }; this.#send({ ...fields, type, ...(m.ref !== undefined ? { ref: m.ref } : {}) }); },
      drop: () => { outcome = { kind: 'done' }; },
    };
    await this.#relay.intercept(m, this, decide);
    const o = outcome as { kind: 'pass'; message?: PlayerMessage } | { kind: 'done' };
    if (o.kind !== 'pass') return;
    if (m.t === 'hello' && !this.#upstream) this.#connect();
    this.#up(o.message ? JSON.stringify(o.message) : text);
  }

  /** Opens the adapter's connection for the player, at the hello. */
  #connect(): void {
    const ws = new WebSocket(this.#relay.adapterSocket);
    this.#upstream = ws;
    ws.addEventListener('open', () => { for (const t of this.#queue.splice(0)) ws.send(t); });
    ws.addEventListener('message', e => this.#fromAdapter(String((e as MessageEvent).data)));
    ws.addEventListener('close', () => { this.#toPlayer.then(() => this.close()); });
    ws.addEventListener('error', () => this.#relay.report(new Error('The adapter connection failed.')));
  }

  #up(text: string): void {
    const ws = this.#upstream;
    if (!ws) { this.#queue.push(text); return; }
    if (ws.readyState === WebSocket.OPEN) ws.send(text);
    else if (ws.readyState === WebSocket.CONNECTING) this.#queue.push(text);
  }

  #fromAdapter(text: string): void {
    this.#toPlayer = this.#toPlayer.then(async () => {
      let m: Message;
      try { m = JSON.parse(text); } catch { return; }
      const out = await this.#relay.transform(m, this);
      if (out === null) return;
      if (out === m && !this.#relay.changes(m)) this.#socketSend(text);
      else this.#socketSend(JSON.stringify(out));
    }).catch(e => this.#relay.report(e));
  }

  #send(m: Message): void { this.#socketSend(JSON.stringify(m)); }

  #socketSend(text: string): void {
    if (this.#closed) return;
    try { this.#socket.send(text); } catch { /* the player has gone */ }
  }

  /** @internal The player's side closed. */
  ended(): void { this.#upstream?.close(); this.#ended(); }

  #ended(): void {
    if (this.#closed) return;
    this.#closed = true;
    this.emit('closed', undefined);
  }
}

/**
 * An app's server in front of the adapter. Hand it each player socket your WebSocket server accepts
 * (`accept`); set hooks to decide what passes. `adapter` is the adapter's address.
 *
 * ```js
 * const relay = new ForgeRelay('http://127.0.0.1:7171');
 * relay.intercept('concede', (m, player, decide) => decide.refuse('notNow', 'Not in this format.'));
 * relay.transform('state', (m, player) => { m.game.note = 'ours'; });
 * relay.app.on('chat', (body, player) => { ... });
 * wss.on('connection', ws => relay.accept(ws));
 * ```
 */
export class ForgeRelay extends Emitter<RelayEvents> {
  /** The adapter's HTTP address. */
  readonly adapter: string;
  /** @internal The adapter's WebSocket address. */
  readonly adapterSocket: string;
  /** The players connected now. */
  readonly players = new Set<RelayedPlayer>();
  readonly #intercepts = new Map<string, InterceptHandler[]>();
  readonly #transforms = new Map<string, TransformHandler[]>();
  readonly #apps = new Map<string, AppHandler>();
  readonly #welcomes: ((player: RelayedPlayer) => void | Promise<void>)[] = [];
  #changed = new WeakSet<Message>();
  /** Where errors in handlers go; the console by default. */
  onError: (e: unknown) => void = e => console.error('ForgeRelay:', e);

  constructor(adapter: string) {
    super();
    this.adapter = adapter.replace(/^ws/, 'http').replace(/\/(ws)?$/, '');
    this.adapterSocket = `${this.adapter.replace(/^http/, 'ws')}/ws`;
  }

  /** The protocol version the relay carries. */
  get protocol(): number { return PROTOCOL; }

  /**
   * Takes a player's socket. `data` is the app's own, kept on the player (`player.data`): what the
   * app knows of where the socket came from. Returns the player.
   */
  accept(socket: PlayerSocket, data: Record<string, unknown> = {}): RelayedPlayer {
    const p = new RelayedPlayer(this, socket, data);
    this.players.add(p);
    const onText = (raw: unknown) => p.fromPlayer(typeof raw === 'string' ? raw : String(raw));
    if (socket.on) {
      socket.on('message', d => onText(d));
      socket.on('close', () => p.ended());
    } else if (socket.addEventListener) {
      socket.addEventListener('message', e => onText(e.data));
      socket.addEventListener('close', () => p.ended());
    }
    p.on('closed', () => this.players.delete(p));
    return p;
  }

  /** Runs before a player's `hello` goes on, once `table` and `seat` are known: set the player up here. */
  onHello(handler: (player: RelayedPlayer) => void | Promise<void>): void { this.#welcomes.push(handler); }

  /**
   * Decides what happens to a player's messages of a kind (`*` for every kind). Handlers run in the
   * order they were set; the first to refuse, reply or drop ends it.
   */
  intercept(type: string, handler: InterceptHandler): void;
  /** @internal Runs the intercepts for a message. */
  intercept(message: PlayerMessage, player: RelayedPlayer, decide: Intercepted): Promise<void>;
  intercept(a: string | PlayerMessage, b: InterceptHandler | RelayedPlayer, c?: Intercepted): void | Promise<void> {
    if (typeof a === 'string') { this.#add(this.#intercepts, a, b as InterceptHandler); return; }
    return this.#runIntercepts(a, b as RelayedPlayer, c!);
  }

  async #runIntercepts(m: PlayerMessage, player: RelayedPlayer, decide: Intercepted): Promise<void> {
    let done = false;
    let current: PlayerMessage = m;
    const once: Intercepted = {
      pass: x => { if (x) current = x; decide.pass(current === m ? undefined : current); },
      refuse: (code, message) => { done = true; decide.refuse(code, message); },
      reply: (type, fields) => { done = true; decide.reply(type, fields); },
      drop: () => { done = true; decide.drop(); },
    };
    for (const h of [...(this.#intercepts.get(m.t) ?? []), ...(this.#intercepts.get('*') ?? [])]) {
      await h(current, player, once);
      if (done) return;
    }
  }

  /** Changes what players receive of a kind (`*` for every kind), in the order the handlers were set. */
  transform(type: string, handler: TransformHandler): void;
  /** @internal Runs the transforms for a message; the message to send, or null. */
  transform(message: Message, player: RelayedPlayer): Promise<Message | null>;
  transform(a: string | Message, b: TransformHandler | RelayedPlayer): void | Promise<Message | null> {
    if (typeof a === 'string') { this.#add(this.#transforms, a, b as TransformHandler); return; }
    return this.#runTransforms(a, b as RelayedPlayer);
  }

  async #runTransforms(m: Message, player: RelayedPlayer): Promise<Message | null> {
    const handlers = [...(this.#transforms.get(m.type) ?? []), ...(this.#transforms.get('*') ?? [])];
    let out: Message = m;
    for (const h of handlers) {
      const r = await h(out, player);
      if (r === null) return null;
      if (r && r !== out) out = r;
    }
    // A handler may change the message in place: send it as it is now.
    if (handlers.length) this.#changed.add(out);
    return out;
  }

  /** @internal Whether a message may have been changed by a transform. */
  changes(m: Message): boolean { return this.#changed.has(m); }

  /** The app's own messages from players (`forge.app` on their side), by name. One handler for each name. */
  get app(): { on(name: string, handler: AppHandler): void; broadcast(name: string, body?: unknown, filter?: (p: RelayedPlayer) => boolean): void } {
    return {
      on: (name, handler) => { this.#apps.set(name, handler); },
      broadcast: (name, body, filter) => { for (const p of this.players) if (!filter || filter(p)) p.sendApp(name, body); },
    };
  }

  /** @internal Runs the app handler for a message; an unknown name gets an error. */
  async handleApp(name: string, body: unknown, player: RelayedPlayer, reply: (body?: unknown) => void): Promise<void> {
    const h = this.#apps.get(name);
    if (!h) { player.sendMessage('error', { code: 'unknownMessage', message: `No app message ${name}.` }); return; }
    await h(body, player, reply);
  }

  /** @internal Runs the hello handlers. */
  async welcome(player: RelayedPlayer): Promise<void> { for (const h of this.#welcomes) await h(player); this.emit('player', player); }

  /** @internal */
  report(e: unknown): void { try { this.onError(e); } catch { /* nothing more to do */ } }

  #add<T>(map: Map<string, T[]>, type: string, h: T): void {
    const list = map.get(type) ?? [];
    list.push(h);
    map.set(type, list);
  }
}
