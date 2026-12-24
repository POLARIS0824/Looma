import { clamp, LifecycleRegistry, $$ } from '../core/runtime';
import { watchReducedMotion } from './motion';

const RE_OPEN_PUNCT = /^[《「『【（“‘]+/;
const RE_CLOSE_PUNCT = /^[，。、：；！？）》」』】”’…]+/;
const RE_CJK_RUN = /^[\u4e00-\u9fff]+/;
const RE_OTHER_RUN = /^[^\s\u4e00-\u9fff《「『【（“‘，。、：；！？）》」』】”’…]+/;

function pushCjkChunks(out: string[], run: string, initialPrefix: string): string {
  let prefix = initialPrefix;
  let i = 0;
  const n = run.length;
  while (i < n) {
    const rem = n - i;
    const step = rem <= 3 ? rem : 2;
    out.push(prefix + run.slice(i, i + step));
    prefix = '';
    i += step;
  }
  return prefix;
}

/**
 * Segments a string into reveal units while keeping ASCII words intact across
 * adjacent CJK punctuation and attaching closing CJK punctuation to the preceding token.
 */
function tokenizeRevealUnits(text: string, trimEdges = true): string[] {
  const source = trimEdges ? text.trim() : text;
  if (!source) return [];

  const parts: string[] = [];
  const rawTokens = source.split(/(\s+)/);

  for (const part of rawTokens) {
    if (!part) continue;
    if (/^\s+$/.test(part)) {
      parts.push(' ');
      continue;
    }

    let rest = part;
    let prefix = '';

    while (rest.length > 0) {
      const openMatch = RE_OPEN_PUNCT.exec(rest);
      if (openMatch) {
        prefix += openMatch[0];
        rest = rest.slice(openMatch[0].length);
        continue;
      }

      const closeMatch = RE_CLOSE_PUNCT.exec(rest);
      if (closeMatch) {
        const punct = closeMatch[0];
        rest = rest.slice(punct.length);
        // Attach closing punctuation to last non-whitespace token so it never strands at line start.
        let attached = false;
        for (let k = parts.length - 1; k >= 0; k--) {
          if (parts[k] !== ' ') {
            parts[k] += punct;
            attached = true;
            break;
          }
        }
        if (!attached) {
          parts.push(prefix + punct);
          prefix = '';
        }
        continue;
      }

      const cjkMatch = RE_CJK_RUN.exec(rest);
      if (cjkMatch) {
        const run = cjkMatch[0];
        rest = rest.slice(run.length);
        prefix = pushCjkChunks(parts, run, prefix);
        continue;
      }

      const otherMatch = RE_OTHER_RUN.exec(rest);
      if (otherMatch) {
        const token = otherMatch[0];
        rest = rest.slice(token.length);
        parts.push(prefix + token);
        prefix = '';
        continue;
      }

      // Defensive single-char fallback so loop always terminates.
      parts.push(prefix + rest[0]);
      prefix = '';
      rest = rest.slice(1);
    }

    if (prefix) {
      parts.push(prefix);
    }
  }

  return parts;
}

export function splitHero(): void {
  let ci = 0;
  $$('.hero__line').forEach((line) => {
    const text = line.textContent?.trim() ?? '';
    line.textContent = '';
    line.setAttribute('aria-hidden', 'true');
    const tokens = tokenizeRevealUnits(text);
    tokens.forEach((tok) => {
      if (tok === ' ') {
        line.appendChild(document.createTextNode(' '));
        return;
      }
      const ws = document.createElement('span');
      ws.className = 'w';
      for (const ch of tok) {
        const span = document.createElement('span');
        span.className = 'ch';
        span.textContent = ch;
        span.style.setProperty('--ci', String(ci++));
        ws.appendChild(span);
      }
      line.appendChild(ws);
    });
  });
}

export function splitWords(el: Element): void {
  const nodes = [...el.childNodes];
  const accessibleText = nodes
    .map((n) => (n instanceof Element && n.tagName === 'BR' ? ' ' : (n.textContent ?? '')))
    .join('')
    .replace(/\s+/g, ' ')
    .trim();
  if (accessibleText && !el.hasAttribute('aria-label')) {
    el.setAttribute('aria-label', accessibleText);
  }

  el.textContent = '';
  let wi = 0;
  nodes.forEach((node) => {
    if (node instanceof Element && node.tagName === 'BR') {
      el.appendChild(node);
      return;
    }
    if (node.nodeType !== 3) {
      el.appendChild(node);
      return;
    }
    const tokens = tokenizeRevealUnits(node.textContent ?? '');
    tokens.forEach((part) => {
      if (part === ' ') {
        el.appendChild(document.createTextNode(' '));
        return;
      }
      const outer = document.createElement('span');
      outer.className = 'sw';
      outer.setAttribute('aria-hidden', 'true');
      outer.style.setProperty('--wi', String(wi++));
      const inner = document.createElement('span');
      inner.textContent = part;
      outer.appendChild(inner);
      el.appendChild(outer);
    });
  });
}

export function initReveals(reg: LifecycleRegistry): void {
  const targets = $$('.split, .reveal, .e-title');
  if (!targets.length) return;

  const revealAll = () => {
    targets.forEach((el) => el.classList.add('in'));
  };

  const reduced = watchReducedMotion(reg, (next) => {
    if (next) revealAll();
  });

  if (reduced || typeof IntersectionObserver === 'undefined') {
    revealAll();
    return;
  }

  const io = new IntersectionObserver(
    (entries) => {
      entries.forEach((entry) => {
        if (entry.isIntersecting) {
          entry.target.classList.add('in');
          io.unobserve(entry.target);
        }
      });
    },
    { threshold: 0.05, rootMargin: '0px 0px -4% 0px' },
  );
  targets.forEach((el) => io.observe(el));
  reg.onCleanup(() => io.disconnect());
}

export function initScrollWords(el: Element | null, keys: string[], reg: LifecycleRegistry): void {
  if (!el) return;
  const text = el.textContent?.trim() ?? '';
  if (text && !el.hasAttribute('aria-label')) {
    el.setAttribute('aria-label', text);
  }
  const hasCjk = /[\u4e00-\u9fff]/.test(text);
  el.textContent = '';

  const spans: HTMLElement[] = [];
  const appendUnits = (units: string[]) => {
    for (const unit of units) {
      if (unit === ' ') {
        el.appendChild(document.createTextNode(' '));
        continue;
      }
      const span = document.createElement('span');
      span.className = 'mw';
      span.setAttribute('aria-hidden', 'true');
      span.textContent = unit;
      el.appendChild(span);
      spans.push(span);
    }
  };

  if (hasCjk && keys.length) {
    // Preserve exact key phrases intact in CJK while splitting remaining runs evenly.
    let cursor = 0;
    for (const key of keys) {
      const idx = text.indexOf(key, cursor);
      if (idx === -1) continue;
      if (idx > cursor) {
        appendUnits(tokenizeRevealUnits(text.slice(cursor, idx), false));
      }
      let keyText = key;
      cursor = idx + key.length;
      const trailingPunct = RE_CLOSE_PUNCT.exec(text.slice(cursor));
      if (trailingPunct) {
        keyText += trailingPunct[0];
        cursor += trailingPunct[0].length;
      }
      const keySpan = document.createElement('span');
      keySpan.className = 'mw key';
      keySpan.setAttribute('aria-hidden', 'true');
      keySpan.textContent = keyText;
      el.appendChild(keySpan);
      spans.push(keySpan);
    }
    if (cursor < text.length) {
      appendUnits(tokenizeRevealUnits(text.slice(cursor), false));
    }
  } else {
    let k = 0;
    const units = tokenizeRevealUnits(text);
    units.forEach((unit) => {
      if (unit === ' ') {
        el.appendChild(document.createTextNode(' '));
        return;
      }
      const isKey = k < keys.length && keys[k] === unit;
      if (isKey) k++;
      const span = document.createElement('span');
      span.className = isKey ? 'mw key' : 'mw';
      span.setAttribute('aria-hidden', 'true');
      span.textContent = unit;
      el.appendChild(span);
      spans.push(span);
    });
  }

  let lastLit = -1;
  let visible = typeof IntersectionObserver === 'undefined';
  let rafId = 0;
  let disposed = false;

  const lightAll = () => {
    lastLit = spans.length;
    spans.forEach((sp) => sp.classList.add('on'));
  };

  let reduced = watchReducedMotion(reg, (next) => {
    reduced = next;
    if (reduced) {
      lightAll();
    } else {
      lastLit = -1;
      update();
    }
  });

  const update = () => {
    if (disposed) return;
    if (reduced) {
      lightAll();
      return;
    }
    const r = el.getBoundingClientRect();
    const denom = r.height + window.innerHeight * 0.25;
    const progress = denom > 0 ? clamp((window.innerHeight * 0.84 - r.top) / denom, 0, 1) : 0;
    const n = progress <= 0 ? 0 : Math.min(spans.length, Math.round(progress * spans.length));
    if (n === lastLit) return;
    lastLit = n;
    spans.forEach((sp, idx) => sp.classList.toggle('on', idx < n));
  };

  if (reduced) {
    lightAll();
    return;
  }

  const scheduleUpdate = () => {
    if (disposed || reduced || rafId) return;
    if (typeof requestAnimationFrame === 'undefined') {
      update();
      return;
    }
    rafId = requestAnimationFrame(() => {
      rafId = 0;
      update();
    });
  };

  if (typeof IntersectionObserver !== 'undefined') {
    const io = new IntersectionObserver(
      ([entry]) => {
        visible = Boolean(entry?.isIntersecting);
        if (visible) update();
      },
      { rootMargin: '160px' },
    );
    io.observe(el);
    reg.onCleanup(() => io.disconnect());
  }

  reg.listen(
    window,
    'scroll',
    () => {
      if (visible) scheduleUpdate();
    },
    { passive: true },
  );
  reg.listen(window, 'resize', scheduleUpdate);
  reg.listen(document, 'app:loaded', scheduleUpdate);

  update();

  reg.onCleanup(() => {
    disposed = true;
    if (rafId && typeof cancelAnimationFrame === 'function') {
      cancelAnimationFrame(rafId);
      rafId = 0;
    }
  });
}
