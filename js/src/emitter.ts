/** A small typed event emitter. `Events` maps each event's name to its listener's argument. */
export class Emitter<Events extends Record<string, unknown>> {
  #listeners = new Map<keyof Events, Set<(value: never) => void>>();

  /** Calls `listener` on every `event` from now on. Returns a function that removes the listener. */
  on<K extends keyof Events>(event: K, listener: (value: Events[K]) => void): () => void {
    let set = this.#listeners.get(event);
    if (!set) this.#listeners.set(event, (set = new Set()));
    set.add(listener as (value: never) => void);
    return () => this.off(event, listener);
  }

  /** Calls `listener` on the next `event` only, then removes it. Returns a function that removes it sooner. */
  once<K extends keyof Events>(event: K, listener: (value: Events[K]) => void): () => void {
    const stop = this.on(event, value => { stop(); listener(value); });
    return stop;
  }

  /** Removes a listener added with `on`. */
  off<K extends keyof Events>(event: K, listener: (value: Events[K]) => void): void {
    this.#listeners.get(event)?.delete(listener as (value: never) => void);
  }

  protected emit<K extends keyof Events>(event: K, value: Events[K]): void {
    for (const l of [...(this.#listeners.get(event) ?? [])]) {
      try { (l as (value: Events[K]) => void)(value); }
      catch (e) { queueMicrotask(() => { throw e; }); }
    }
  }
}
