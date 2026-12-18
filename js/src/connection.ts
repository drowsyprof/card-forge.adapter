// One WebSocket to the adapter. Sends messages, matches answers to requests, and hands every other
// message to its listeners.

/** The adapter's protocol version this library speaks. */
export const PROTOCOL = 20;

/** A message from the adapter. */
export type Message = { type: string; [field: string]: any };

/** A request the adapter refused. `code` is the adapter's error code: `illegalDeck`, `noGame`, `deckFailed`... */
export class ForgeError extends Error {
  /** The adapter's error code, or the library's own: `timeout`, `closed`, `unreachable`, `badAnswer`... */
  readonly code: string | undefined;
  /** Makes an error with a message and an optional code. */
  constructor(message: string, code?: string) {
    super(message);
    this.name = 'ForgeError';
    this.code = code;
  }
}

export interface RequestOptions {
  /** The type of the message that answers, for requests the adapter answers without echoing `ref`. */
  reply?: string | ((m: Message) => boolean);
  /** Milliseconds before giving up; 0 waits for ever. Default 60 seconds. */
  timeoutMs?: number;
}

let nextRef = 0;

/**
 * A WebSocket, or an app's own stand-in for one (a peer-to-peer channel, say): `send`, `close`,
 * `readyState`, and either `addEventListener` or the `onopen`, `onmessage`, `onclose` and `onerror`
 * properties.
 */
export interface SocketLike {
  send(text: string): void;
  close(): void;
  readonly readyState: number;
  addEventListener?(type: string, listener: (e: any) => void): void;
  onopen?: ((e?: any) => void) | null;
  onmessage?: ((e: any) => void) | null;
  onclose?: ((e?: any) => void) | null;
  onerror?: ((e?: any) => void) | null;
}

/** Listens to a socket's events, whichever way it offers them. */
function on(ws: SocketLike, type: 'open' | 'message' | 'close' | 'error', listener: (e: any) => void): void {
  if (ws.addEventListener) { ws.addEventListener(type, listener); return; }
  const key = `on${type}` as 'onopen' | 'onmessage' | 'onclose' | 'onerror';
  const before = ws[key] as ((e?: any) => void) | null | undefined;
  (ws as any)[key] = (e: any) => { before?.(e); listener(e); };
}

export class Connection {
  readonly #ws: SocketLike;
  readonly #pending = new Map<string, { resolve: (m: Message) => void; reject: (e: Error) => void; reply?: RequestOptions['reply']; timer?: ReturnType<typeof setTimeout> }>();
  readonly #listeners = new Set<(m: Message) => void>();
  readonly #closeListeners = new Set<() => void>();
  readonly #observers = new Set<(m: Message) => void>();
  #closed = false;

  private constructor(ws: SocketLike) {
    this.#ws = ws;
    on(ws, 'message', e => this.#receive(String(e.data)));
    on(ws, 'close', () => {
      this.#closed = true;
      for (const [, p] of this.#pending) p.reject(new ForgeError('The connection to the Forge adapter closed.', 'closed'));
      this.#pending.clear();
      for (const l of this.#closeListeners) l();
    });
  }

  /**
   * Opens a connection, sends `hello` and waits for the adapter's `welcome`. `listener` hears every
   * message from the start: a seat's adapter re-sends what the seat has open (its state, prompt and
   * questions) as it joins, before its `welcome`.
   */
  static open(url: string, hello: Record<string, unknown>, { timeoutMs = 120_000, listener, socket }: { timeoutMs?: number; listener?: (m: Message, c: Connection) => void; socket?: () => SocketLike } = {}): Promise<{ connection: Connection; welcome: Message }> {
    return new Promise((resolve, reject) => {
      const ws: SocketLike = socket ? socket() : new WebSocket(url) as unknown as SocketLike;
      const c = new Connection(ws);
      let welcomed = false;
      // The listener hears every message, answers to requests included.
      if (listener) c.observe(m => listener(m, c));
      const timer = setTimeout(() => { ws.close(); reject(new ForgeError(`The Forge adapter at ${url} didn't answer.`, 'timeout')); }, timeoutMs);
      const stop = c.listen(m => {
        if (m.type === 'welcome') { welcomed = true; clearTimeout(timer); stop(); resolve({ connection: c, welcome: m }); }
        else if (m.type === 'error' && (m.code == null || m.code === 'protocol')) { clearTimeout(timer); stop(); ws.close(); reject(new ForgeError(m.message ?? 'The Forge adapter refused the connection.', m.code ?? undefined)); }
      });
      on(ws, 'open', () => ws.send(JSON.stringify({ t: 'hello', protocol: PROTOCOL, ...hello })));
      on(ws, 'error', () => { clearTimeout(timer); reject(new ForgeError(`Could not connect to the Forge adapter at ${url}.`, 'unreachable')); });
      // Closed before its welcome: refused (an app's server may say why first) or gone.
      on(ws, 'close', () => { if (!welcomed) { clearTimeout(timer); reject(new ForgeError(`The connection to ${url} closed before it was welcomed.`, 'closed')); } });
    });
  }

  get closed(): boolean { return this.#closed; }

  /** Sends a message that has no answer. */
  send(m: Record<string, unknown>): void {
    if (this.#closed) throw new ForgeError('The connection to the Forge adapter is closed.', 'closed');
    this.#ws.send(JSON.stringify(m));
  }

  /** Sends a message and resolves with its answer; rejects with a ForgeError when the adapter refuses it. */
  request<T extends Message = Message>(m: Record<string, unknown>, options: RequestOptions = {}): Promise<T> {
    const ref = `r${++nextRef}`;
    const timeoutMs = options.timeoutMs ?? 60_000;
    return new Promise<T>((resolve, reject) => {
      const p: { resolve: (m: Message) => void; reject: (e: Error) => void; reply?: RequestOptions['reply']; timer?: ReturnType<typeof setTimeout> } = {
        resolve: resolve as (m: Message) => void, reject, reply: options.reply,
      };
      if (timeoutMs) p.timer = setTimeout(() => { this.#pending.delete(ref); reject(new ForgeError(`The Forge adapter didn't answer ${String(m.t)}.`, 'timeout')); }, timeoutMs);
      this.#pending.set(ref, p);
      try { this.send({ ...m, ref }); } catch (e) { this.#pending.delete(ref); if (p.timer) clearTimeout(p.timer); reject(e as Error); }
    });
  }

  /** Hears every message, answers to requests included, before they settle. Returns a function that stops it. */
  observe(observer: (m: Message) => void): () => void {
    this.#observers.add(observer);
    return () => this.#observers.delete(observer);
  }

  /** Hears every message that isn't an answer to a request. Returns a function that stops it. */
  listen(listener: (m: Message) => void): () => void {
    this.#listeners.add(listener);
    return () => this.#listeners.delete(listener);
  }

  onClose(listener: () => void): void { this.#closeListeners.add(listener); }

  close(): void { this.#closed = true; this.#ws.close(); }

  #receive(text: string): void {
    let m: Message;
    try { m = JSON.parse(text); } catch { return; }
    if (!m || typeof m.type !== 'string') return;
    for (const o of [...this.#observers]) {
      try { o(m); } catch (e) { queueMicrotask(() => { throw e; }); }
    }
    if (this.#settle(m)) return;
    for (const l of [...this.#listeners]) {
      try { l(m); } catch (e) { queueMicrotask(() => { throw e; }); }
    }
  }

  /** Settles the request a message answers: by its `ref`, else the oldest request waiting for its type. */
  #settle(m: Message): boolean {
    let key: string | undefined;
    if (m.ref !== undefined && this.#pending.has(String(m.ref))) key = String(m.ref);
    else {
      for (const [k, p] of this.#pending) {
        const r = p.reply;
        if (r && (typeof r === 'string' ? m.type === r : r(m))) { key = k; break; }
      }
      // An error without a ref answers the oldest request that waits by type.
      if (!key && m.type === 'error' && m.ref === undefined) {
        for (const [k, p] of this.#pending) if (p.reply) { key = k; break; }
      }
    }
    if (!key) return false;
    const p = this.#pending.get(key)!;
    this.#pending.delete(key);
    if (p.timer) clearTimeout(p.timer);
    if (m.type === 'error') p.reject(new ForgeError(m.message ?? 'The Forge adapter refused it.', m.code));
    else p.resolve(m);
    return true;
  }
}
