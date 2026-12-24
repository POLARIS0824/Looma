function createMemoryStorage(): Storage {
  const store = new Map<string, string>();
  return {
    get length(): number {
      return store.size;
    },
    clear(): void {
      store.clear();
    },
    getItem(key: string): string | null {
      return store.has(key) ? (store.get(key) ?? null) : null;
    },
    key(index: number): string | null {
      return [...store.keys()][index] ?? null;
    },
    removeItem(key: string): void {
      store.delete(key);
    },
    setItem(key: string, value: string): void {
      store.set(key, String(value));
    },
  };
}

// Node 26 exposes an experimental global localStorage getter that returns undefined without --localstorage-file.
if (typeof window !== 'undefined') {
  let hasWorkingStorage = false;
  try {
    hasWorkingStorage =
      typeof window.localStorage !== 'undefined' && typeof window.localStorage.getItem === 'function';
  } catch {
    hasWorkingStorage = false;
  }
  if (!hasWorkingStorage) {
    const mem = createMemoryStorage();
    Object.defineProperty(window, 'localStorage', {
      value: mem,
      configurable: true,
      writable: true,
    });
    Object.defineProperty(globalThis, 'localStorage', {
      value: mem,
      configurable: true,
      writable: true,
    });
  }

  if (typeof HTMLMediaElement !== 'undefined') {
    HTMLMediaElement.prototype.load = () => undefined;
    HTMLMediaElement.prototype.play = () => Promise.resolve();
    HTMLMediaElement.prototype.pause = () => undefined;
  }
}
