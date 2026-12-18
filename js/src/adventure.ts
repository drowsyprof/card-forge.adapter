// Forge's Adventure mode. It needs a window and OpenGL, so the adapter runs it in a process of its own,
// with a second adapter inside it. That adapter's duels are ordinary games, played through its player
// seat; its window can stay hidden and stream its screen instead.
import { ForgeError, type Connection } from './connection.js';
import { Emitter } from './emitter.js';
import type { Forge } from './forge.js';
import type { Game } from './game.js';
import type { Seat } from './seat.js';

/** Input on Adventure's screen, in the DOM's terms. Positions are fractions of the picture, 0 to 1. */
export type AdventureInput =
  | {
    /** The pointer moved. */
    kind: 'move';
    /** Across the picture, 0 to 1. */
    x: number;
    /** Down the picture, 0 to 1. */
    y: number;
  }
  | {
    /** A mouse button went down or up. */
    kind: 'down' | 'up';
    /** Across the picture, 0 to 1. */
    x: number;
    /** Down the picture, 0 to 1. */
    y: number;
    /** The DOM's `MouseEvent.button`: 0 left, 1 middle, 2 right. */
    button: number;
    /** The modifier keys held. */
    mods?: Modifiers;
  }
  | {
    /** The wheel turned. */
    kind: 'wheel';
    /** Across the picture, 0 to 1. */
    x: number;
    /** Down the picture, 0 to 1. */
    y: number;
    /** The DOM's `WheelEvent.deltaX`, in pixels, 100 to a notch. */
    dx: number;
    /** The DOM's `WheelEvent.deltaY`, in pixels, 100 to a notch. */
    dy: number;
  }
  | {
    /** A key. */
    kind: 'key';
    /** The DOM's `KeyboardEvent.code`. Codes the adapter doesn't know are dropped. */
    code: string;
    /** Whether the key went down, up or repeated. */
    action: 'down' | 'up' | 'repeat';
    /** The modifier keys held. */
    mods?: Modifiers;
  }
  | {
    /** Text a key typed, for Forge's text fields. */
    kind: 'text';
    /** The text. Control characters are dropped. */
    text: string;
  }
  | {
    /** The app's window gained or lost focus. */
    kind: 'focus';
    /** Whether it has focus. */
    focused: boolean;
  };

/** The modifier keys held during a mouse button or key event. */
export interface Modifiers {
  /** Whether Shift is held. */
  shift: boolean;
  /** Whether Control is held. */
  ctrl: boolean;
  /** Whether Alt (Option) is held. */
  alt: boolean;
  /** Whether Meta (Command or Windows) is held. */
  meta: boolean;
}

/** The events of an `Adventure`, by name, with what each listener gets. */
export interface AdventureEvents extends Record<string, unknown> {
  /** A fight started: a game, played through `adventure.player`. */
  duel: Game;
  /** The connection to Adventure closed: it quit, or the adapter stopped. */
  closed: void;
}

/** Forge's Adventure, running. */
export class Adventure extends Emitter<AdventureEvents> {
  /** The adapter inside Adventure's process. */
  readonly forge: Forge;
  readonly #outer: Connection;

  /** @internal */
  constructor(inner: Forge, outer: Connection) {
    super();
    this.forge = inner;
    this.#outer = outer;
    inner.player.on('started', () => this.emit('duel', inner.game(0)));
    inner.on('closed', () => this.emit('closed', undefined));
  }

  /** The seat Adventure's duels are played from: the character's. */
  get player(): Seat { return this.forge.player; }

  /** Adventure's screen as an MJPEG stream, for an `<img>`. Only when the adapter streams it (`streamsScreen`). */
  get screenUrl(): string { return `${this.forge.url}/adventure/screen`; }

  /** Whether Adventure's window is hidden and its screen streamed. */
  get streamsScreen(): boolean { return this.forge.adventureScreen; }

  /** Sends mouse and keyboard input to Adventure's screen. */
  input(e: AdventureInput): void { this.forge.connection.send({ t: 'adventureInput', ...e }); }

  /**
   * Has Adventure save its game, as its own Save does, and quit. Refused during a duel, when Adventure
   * can't save.
   */
  async saveAndQuit(): Promise<void> {
    await this.#outer.request({ t: 'closeAdventure' }, { timeoutMs: 60_000 });
  }

  /** Closes the connection to Adventure. Adventure keeps running. */
  close(): void { this.forge.close(); }
}

/**
 * @internal Starts Adventure through the adapter (or uses one already running) and connects to it.
 * The first start builds Forge's Adventure modules, which takes minutes.
 */
export async function startAdventure(outer: Connection, url: string, connect: (url: string) => Promise<Forge>, onState: (state: string) => void): Promise<Adventure> {
  const port = await launchAdventure(outer, onState);
  const host = new URL(url);
  host.port = String(port);
  const inner = await connect(host.origin);
  return new Adventure(inner, outer);
}

/** @internal Starts Adventure through the adapter (or finds it running) and resolves with the port of its adapter. */
export function launchAdventure(outer: Connection, onState: (state: string) => void): Promise<number> {
  return new Promise<number>((resolve, reject) => {
    const stop = outer.listen(m => {
      if (m.type === 'adventure') {
        onState(m.state);
        if (m.state === 'ready') { stop(); resolve(m.port); }
        else if (m.state === 'failed') { stop(); reject(new ForgeError(m.message ?? 'Adventure did not start.', 'adventureFailed')); }
      } else if (m.type === 'error' && m.code === 'noAdventure') { stop(); reject(new ForgeError(m.message, m.code)); }
    });
    outer.send({ t: 'startAdventure' });
  });
}
